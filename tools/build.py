#!/usr/bin/env python3
"""Build SafScreenFix APK using the standard Android SDK build-tools (portable / CI-friendly).

No Gradle required: aapt2 (compile/link) + javac + d8 + apksigner from the SDK.
Local Minis build used the same steps with an on-device aapt2 binary.
"""
import argparse
import os
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LIBS = ROOT / 'libs'
SRC = ROOT / 'src'


def run(cmd, **kwargs):
    print('+', ' '.join(str(c) for c in cmd), flush=True)
    subprocess.run([str(c) for c in cmd], check=True, **kwargs)


def find_sdk():
    for env in ('ANDROID_HOME', 'ANDROID_SDK_ROOT'):
        val = os.environ.get(env)
        if val and Path(val).is_dir():
            return Path(val)
    for candidate in ('/usr/local/lib/android/sdk', '/opt/android-sdk', str(Path.home() / 'Android/Sdk')):
        if Path(candidate).is_dir():
            return Path(candidate)
    raise SystemExit('Android SDK not found (set ANDROID_HOME)')


def pick_platform(sdk):
    jars = sorted(sdk.glob('platforms/*/android.jar'))
    if not jars:
        raise SystemExit('No platforms/*/android.jar found in SDK; install platform first')
    preferred = [p for p in jars if '37' in p.parent.name]
    return (preferred or jars)[-1]


def pick_build_tools(sdk):
    dirs = [d for d in sdk.glob('build-tools/*')
            if (d / 'aapt2').exists() and (d / 'd8').exists() and (d / 'apksigner').exists()]
    if not dirs:
        raise SystemExit('No usable build-tools found in SDK (need aapt2, d8, apksigner)')
    return sorted(dirs, key=lambda p: tuple(int(x) if x.isdigit() else 0 for x in p.name.split('.')))[-1]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--out', required=True, help='output APK path')
    parser.add_argument('--keystore', default=str(ROOT / 'keystore' / 'debug.keystore'))
    parser.add_argument('--alias', default=os.environ.get('KS_ALIAS', 'androiddebugkey'))
    parser.add_argument('--ks-pass', default=os.environ.get('KS_PASS', 'android'))
    parser.add_argument('--key-pass', default=os.environ.get('KEY_PASS', os.environ.get('KS_PASS', 'android')))
    parser.add_argument('--min-sdk', default='31')
    parser.add_argument('--clean', action='store_true', help='wipe build/ before compiling')
    args = parser.parse_args()

    sdk = find_sdk()
    android_jar = pick_platform(sdk)
    build_tools = pick_build_tools(sdk)
    aapt2 = build_tools / 'aapt2'
    d8 = build_tools / 'd8'
    apksigner = build_tools / 'apksigner'

    java_home = os.environ.get('JAVA_HOME')
    javac = Path(java_home) / 'bin' / 'javac' if java_home else Path(shutil.which('javac') or 'javac')
    if not javac.exists() and not shutil.which(str(javac)):
        raise SystemExit('javac not found (set JAVA_HOME)')

    work = ROOT / 'build'
    if args.clean and work.exists():
        shutil.rmtree(work)
    work.mkdir(parents=True, exist_ok=True)
    gen = work / 'gen'
    classes = work / 'classes'
    dex_dir = work / 'dex'
    for d in (gen, classes, dex_dir):
        if d.exists():
            shutil.rmtree(d)
        d.mkdir(parents=True)

    manifest = SRC / 'main' / 'AndroidManifest.xml'
    res_dir = SRC / 'main' / 'res'

    # 1. aapt2 compile resources
    compiled_zip = work / 'compiled.zip'
    if res_dir.is_dir():
        run([aapt2, 'compile', '--dir', res_dir, '-o', compiled_zip])
    else:
        compiled_zip = None

    # 2. aapt2 link -> resources.apk + R.java
    resources_apk = work / 'resources.apk'
    link = [aapt2, 'link', '-I', android_jar, '--manifest', manifest,
            '--java', gen, '--auto-add-overlay', '-o', resources_apk]
    if compiled_zip:
        link += ['-R', compiled_zip]
    run(link)

    # 3. javac
    sources = sorted((SRC / 'main' / 'java').rglob('*.java')) + sorted(gen.rglob('*.java'))
    compile_cp = [android_jar, LIBS / 'libxposed-api-102.0.0.jar',
                  LIBS / 'libxposed-service-102.0.0.jar', LIBS / 'libxposed-interface-102.0.0.jar',
                  LIBS / 'androidx-annotation-1.3.0.jar', LIBS / 'core-lambda-stubs.jar']
    args_file = work / 'javac.args'
    args_file.write_text('\n'.join('"' + str(p).replace('\\', '\\\\').replace('"', '\\"') + '"' for p in sources) + '\n')
    run([javac, '-J-Xmx512m', '-proc:none', '-source', '17', '-target', '17',
         '-XDstringConcat=inline', '-encoding', 'UTF-8',
         '-cp', os.pathsep.join(str(p) for p in compile_cp),
         '-d', classes, '@' + str(args_file)])

    # 4. d8 program.jar + libxposed runtime jars -> classes.dex
    program_jar = work / 'program.jar'
    with zipfile.ZipFile(program_jar, 'w', zipfile.ZIP_DEFLATED) as jar:
        for cls in classes.rglob('*.class'):
            jar.write(cls, cls.relative_to(classes).as_posix())
    run([d8, '--release', '--thread-count', '2', '--min-api', args.min_sdk,
         '--lib', android_jar,
         '--classpath', LIBS / 'libxposed-api-102.0.0.jar',
         '--classpath', LIBS / 'androidx-annotation-1.3.0.jar',
         '--output', dex_dir,
         program_jar,
         LIBS / 'libxposed-service-102.0.0.jar',
         LIBS / 'libxposed-interface-102.0.0.jar'])

    # 5. package unsigned APK
    unsigned = work / 'unsigned.apk'
    shutil.copyfile(resources_apk, unsigned)
    with zipfile.ZipFile(unsigned, 'a') as apk:
        for dex in sorted(dex_dir.glob('classes*.dex')):
            apk.write(dex, dex.name, compress_type=zipfile.ZIP_STORED)
        metadata = SRC / 'main' / 'resources'
        for f in sorted(metadata.rglob('*')):
            if f.is_file():
                apk.write(f, f.relative_to(metadata).as_posix(), compress_type=zipfile.ZIP_STORED)

    # 6. sign + verify
    out = Path(args.out).resolve()
    out.parent.mkdir(parents=True, exist_ok=True)
    if out.exists():
        out.unlink()
    run([apksigner, 'sign', '--ks', args.keystore, '--ks-key-alias', args.alias,
         '--ks-pass', 'pass:' + args.ks_pass, '--key-pass', 'pass:' + args.key_pass,
         '--min-sdk-version', args.min_sdk,
         '--v1-signing-enabled', 'false', '--v2-signing-enabled', 'true',
         '--v3-signing-enabled', 'true', '--v4-signing-enabled', 'false',
         '--out', out, unsigned])
    run([apksigner, 'verify', '--verbose', '--print-certs', out])
    print('APK:', out)
    print('Platform jar:', android_jar)
    print('Build tools:', build_tools)


if __name__ == '__main__':
    main()

# SafScreenFix

LSPosed / libxposed API 102 模块：修复 Android 17 / HyperOS 4 的 SAF 文件夹选择器限制，并自动同意系统屏幕录制确认弹窗。

- **无桌面图标**：LSPosed 管理器长按模块 → 「模块设置」进入配置页（`de.robv.android.xposed.category.MODULE_SETTINGS`）。
- 作用域（静态声明在 `src/main/resources/META-INF/xposed/scope.list`）：
  - `com.android.externalstorage` — SAF 文件夹修复
  - `com.android.systemui` — 录屏自动同意

## 功能

1. **修复 SAF 文件夹选择**
   - 替换 `com.android.externalstorage.ExternalStorageProvider.isRestrictedPath(String, String)`，不再沿父目录 `Files.isSameFile(/storage/emulated)`（Android 17 / HyperOS 4 上 MediaProvider FUSE 对 app uid 返回 ENOENT，被 catch 成"全部目录受限"，导致系统选文件夹器所有目录显示不可用、列表空白）。
   - 仅 `Android/data`、`Android/obb`、`Android/sandbox` 及其子树保持隐藏/禁选，其余目录放行。
2. **免确认屏幕录制**
   - Hook `com.android.systemui.mediaprojection.permission.MediaProjectionPermissionActivity.onCreate(Bundle)`，复刻"开始录制（整个屏幕）"路径：`MediaProjectionServiceHelper.createOrReuseProjection` → `setResult(RESULT_OK)` → `finish(1, projection)`，弹窗不落屏。
   - 设备锁屏时保留原系统弹窗。
   - 支持按应用排除（名单内应用仍弹出系统确认框）。

## 使用

- 在 LSPosed 中启用模块并确认作用域，然后重启 `com.android.systemui` / `com.android.externalstorage`（或重启手机）。
- 设置页：LSPosed 管理器 → 模块 → 长按「SAF 与录屏修复」→「模块设置」；或命令行：
  ```sh
  am start -n com.keweiya.safscreenfix/.SettingsActivity
  ```
- 修改开关或排除名单会即时写入 LSPosed remote prefs（group `settings`：`saf_fix`、`capture_auto`、`capture_excluded`），Hook 进程通过回调即时更新。

## 目录结构

```
src/main/AndroidManifest.xml
src/main/java/com/keweiya/safscreenfix/   # ModuleMain / SafFix / CaptureAuto / SettingsActivity / SettingsStore / UiKit / ExcludedAppsSheet
src/main/res/                              # 矢量模块图标 + 字符串
src/main/resources/META-INF/xposed/       # libxposed 102 module.prop / scope.list / java_init.list
libs/                                      # libxposed API 102 jars (Apache-2.0)
tools/build.py                             # 标准 Android SDK 构建脚本（aapt2 + javac + d8 + apksigner）
keystore/debug.keystore                    # CI/release 签名用 debug keystore（密码 android，alias androiddebugkey）
.github/workflows/release.yml              # GitHub Actions 构建 + tag 自动发布 Release
```

## 构建

需要 JDK 17 与 Android SDK（platform android-37.x + build-tools）。

```sh
python3 tools/build.py --out dist/SafScreenFix-v1.1.0.apk --clean
```

本地 Minis 环境构建使用设备端 aapt2；CI 使用 SDK 自带 aapt2，等价步骤：`aapt2 compile` → `aapt2 link` → `javac` → `d8` → 打包 `classes.dex` 与 `META-INF/xposed` → `apksigner`（v2/v3）。

## Release

推 tag 触发 GitHub Actions 构建并自动发布 Release（含 APK、SHA-256、源码 zip）：

```sh
git tag v1.1.0
git push origin v1.1.0
```

分支 / PR 推送只上传构建 artifact（`SafScreenFix-apk`），不会创建 Release。

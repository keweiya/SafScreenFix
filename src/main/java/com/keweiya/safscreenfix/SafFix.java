package com.keweiya.safscreenfix;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import io.github.libxposed.api.XposedInterface;

/**
 * Replaces ExternalStorageProvider.isRestrictedPath(String rootId, String canonicalPath),
 * which on Android 17 throws NoSuchFileException while walking parents up to
 * /storage/emulated (MediaProvider FUSE returns ENOENT to app uids). The provider's
 * catch block then marks every directory as restricted, so the SAF tree picker blocks
 * every folder and shows empty listings for all apps.
 *
 * The replacement keeps the original privacy intent: Android/data, Android/obb and
 * Android/sandbox (and their subtrees) stay hidden/blocked; everything else is allowed.
 */
final class SafFix {
    private static final AtomicBoolean FIRST_CALL = new AtomicBoolean();

    static void install(ModuleMain module, ClassLoader loader) {
        Class<?> provider;
        try {
            provider = Class.forName("com.android.externalstorage.ExternalStorageProvider", false, loader);
        } catch (Throwable error) {
            module.info("ExternalStorageProvider class missing: " + error);
            return;
        }
        Method target = null;
        for (Method method : provider.getDeclaredMethods()) {
            if (!"isRestrictedPath".equals(method.getName()) || method.getParameterCount() != 2) continue;
            Class<?>[] types = method.getParameterTypes();
            if (types[0] == String.class && types[1] == String.class) {
                target = method;
                break;
            }
        }
        if (target == null) {
            module.info("isRestrictedPath(String,String) not found; no hook registered");
            return;
        }
        module.hook(target).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (!module.safFixEnabled()) return chain.proceed();
            boolean restricted = isRestricted(chain.getArg(0), chain.getArg(1));
            if (FIRST_CALL.compareAndSet(false, true)) {
                module.info("isRestrictedPath replaced; first call rootId=" + chain.getArg(0)
                        + " path=" + chain.getArg(1) + " -> " + restricted);
            }
            return restricted;
        });
        module.info("SAF hook registered: " + target.toGenericString());
    }

    static boolean isRestricted(Object rootIdObject, Object pathObject) {
        if (!(rootIdObject instanceof String) || !(pathObject instanceof String)) return true;
        String rootId = (String) rootIdObject;
        String path = (String) pathObject;
        if (rootId.isEmpty()) return true;
        String normalized = path.replace('\\', '/');
        String first = null;
        String second = null;
        int count = 0;
        for (String part : normalized.split("/")) {
            if (part.isEmpty() || ".".equals(part)) continue;
            if ("..".equals(part)) return true;
            if (first == null) {
                first = part;
            } else if (second == null) {
                second = part;
            }
            if (++count >= 2) break;
        }
        if (first != null && "Android".equalsIgnoreCase(first) && second != null) {
            return "data".equalsIgnoreCase(second)
                    || "obb".equalsIgnoreCase(second)
                    || "sandbox".equalsIgnoreCase(second);
        }
        return false;
    }

    private SafFix() {}
}

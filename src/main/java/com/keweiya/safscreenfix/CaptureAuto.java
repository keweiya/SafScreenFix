package com.keweiya.safscreenfix;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import io.github.libxposed.api.XposedInterface;

/**
 * Hooks SystemUI's MediaProjectionPermissionActivity (HyperOS 4 / Android 17) and
 * auto-approves the system screen-capture consent dialog for non-excluded apps by
 * replaying the same steps as the dialog's "start recording" path.
 */
final class CaptureAuto {
    private static final String ACTIVITY_CLASS =
            "com.android.systemui.mediaprojection.permission.MediaProjectionPermissionActivity";
    private static final String HELPER_COMPANION =
            "com.android.systemui.mediaprojection.MediaProjectionServiceHelper$Companion";
    private static final String EXTRA_MEDIA_PROJECTION =
            "android.media.projection.extra.EXTRA_MEDIA_PROJECTION";
    private static final String EXTRA_SCREEN_SHARE_TYPE = "screen_share_type";
    private static final String SCREEN_SHARE_TYPE_SHARE_TO_APP = "ShareToApp";
    /** @ReviewGrantedConsentResult RECORD_CONTENT_DISPLAY */
    private static final int CONSENT_RESULT_CONTENT_DISPLAY = 1;
    private static final AtomicBoolean FIRST_CALL = new AtomicBoolean();

    static void install(ModuleMain module, ClassLoader loader) {
        Class<?> activityClass;
        try {
            activityClass = Class.forName(ACTIVITY_CLASS, false, loader);
        } catch (Throwable error) {
            module.info("MediaProjectionPermissionActivity missing: " + error);
            return;
        }
        Method onCreate = null;
        for (Method method : activityClass.getDeclaredMethods()) {
            if ("onCreate".equals(method.getName()) && method.getParameterCount() == 1
                    && method.getParameterTypes()[0] == Bundle.class) {
                onCreate = method;
                break;
            }
        }
        if (onCreate == null) {
            module.info("MediaProjectionPermissionActivity.onCreate(Bundle) not found");
            return;
        }
        module.hook(onCreate).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            if (!module.captureAutoEnabled()) return result;
            try {
                autoGrant(module, chain.getThisObject(), loader);
            } catch (Throwable error) {
                module.warn("auto-grant failed; consent dialog left as-is", error);
            }
            return result;
        });
        module.info("MediaProjection consent hook registered: " + onCreate.toGenericString());
    }

    private static void autoGrant(ModuleMain module, Object activityObject, ClassLoader loader)
            throws Throwable {
        if (!(activityObject instanceof Activity)) return;
        Activity activity = (Activity) activityObject;
        if (activity.isFinishing()) return;
        Class<?> activityClass = activity.getClass();
        Object pkgObject = getField(activityClass, activity, "mPackageName");
        if (!(pkgObject instanceof String) || ((String) pkgObject).isEmpty()) return;
        String packageName = (String) pkgObject;
        if (module.isCaptureExcluded(packageName)) {
            if (FIRST_CALL.compareAndSet(false, true)) {
                module.info("Consent dialog kept for excluded package: " + packageName);
            }
            return;
        }
        KeyguardManager keyguard = (KeyguardManager) activity.getSystemService(Context.KEYGUARD_SERVICE);
        if (keyguard != null && keyguard.isDeviceLocked()) {
            if (FIRST_CALL.compareAndSet(false, true)) {
                module.info("Device locked; consent dialog kept for " + packageName);
            }
            return;
        }
        Object uidObject = getField(activityClass, activity, "mUid");
        int uid = uidObject instanceof Integer ? (Integer) uidObject : 0;

        Class<?> companionClass = Class.forName(HELPER_COMPANION, false, loader);
        Method createProjection = companionClass.getDeclaredMethod("createOrReuseProjection",
                String.class, int.class, boolean.class, int.class);
        createProjection.setAccessible(true);
        Object projection = createProjection.invoke(null, packageName, uid, false, 0);
        if (projection == null) {
            module.warn("createOrReuseProjection returned null for " + packageName, null);
            return;
        }

        Class<?> iMediaProjection = Class.forName("android.media.projection.IMediaProjection", false, loader);
        Method asBinder = iMediaProjection.getMethod("asBinder");
        Object binder = asBinder.invoke(projection);

        Intent data = new Intent();
        Bundle extras = new Bundle();
        extras.putBinder(EXTRA_MEDIA_PROJECTION, (IBinder) binder);
        data.putExtras(extras);
        data.putExtra(EXTRA_SCREEN_SHARE_TYPE, SCREEN_SHARE_TYPE_SHARE_TO_APP);
        activity.setResult(Activity.RESULT_OK, data);

        Method finish = activityClass.getDeclaredMethod("finish", int.class, iMediaProjection);
        finish.setAccessible(true);
        finish.invoke(activity, CONSENT_RESULT_CONTENT_DISPLAY, projection);

        Object dialog = getField(activityClass, activity, "mDialog");
        if (dialog instanceof android.app.Dialog) {
            try {
                ((android.app.Dialog) dialog).dismiss();
            } catch (Throwable ignored) {
                // Dialog was already dismissed by finish().
            }
        }
        module.info("Auto-granted screen capture for " + packageName + " (uid=" + uid
                + ", display=0, mode=ENTIRE_SCREEN)");
    }

    private static Object getField(Class<?> start, Object target, String name) throws Exception {
        for (Class<?> type = start; type != null && type != Object.class; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                // Continue up the hierarchy.
            }
        }
        throw new NoSuchFieldException(name);
    }

    private CaptureAuto() {}
}

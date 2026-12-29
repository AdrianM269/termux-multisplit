package com.termux.multisplit;

import android.content.AttributionSource;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Process;
import android.provider.Settings;
import android.util.Log;

import org.lsposed.hiddenapibypass.LSPass;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;

/**
 * Rewires the framework PackageManager and PackageInstaller binders through Shizuku so that
 * package installation runs with the Shizuku server's privileges.
 *
 * Adapted from vvb2060/PackageInstaller (Apache License 2.0).
 */
final class ShizukuBinder {
    private static final String TAG = "ShizukuBinder";

    private static final int INSTALL_REPLACE_EXISTING = 0x00000002;
    private static final int INSTALL_ALLOW_TEST = 0x00000004;
    private static final int INSTALL_REQUEST_DOWNGRADE = 0x00000080;
    private static final int INSTALL_DONT_KILL_APP = 0x00001000;
    private static final int INSTALL_FULL_APP = 0x00004000;
    private static final int INSTALL_ALLOW_DOWNGRADE = 0x00100000;
    private static final int INSTALL_BYPASS_LOW_TARGET_SDK_BLOCK = 0x01000000;
    private static final int INSTALL_REQUEST_UPDATE_OWNERSHIP = 1 << 25;

    private static final Object LOCK = new Object();

    private static boolean initialized;
    private static PackageManager wrappedPackageManager;
    private static PackageInstaller wrappedInstaller;
    private static Field wrappedPmField;
    private static Field wrappedInstallerField;
    private static Object originalPmValue;
    private static Object originalInstallerValue;
    private static Object installerProxy;
    private static boolean deadListenerRegistered;
    private static boolean adbVerifyDisabled;

    static {
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                LSPass.setHiddenApiExemptions("");
            } catch (Throwable throwable) {
                Log.w(TAG, "Unable to disable hidden API restrictions", throwable);
            }
        }
    }

    private ShizukuBinder() {
    }

    static boolean isInitialized() {
        synchronized (LOCK) {
            if (initialized && !Shizuku.pingBinder()) {
                resetLocked();
            }
            return initialized;
        }
    }

    static boolean init(Context context) {
        synchronized (LOCK) {
            if (initialized) {
                if (Shizuku.pingBinder()) return true;
                resetLocked();
            }
            if (!Shizuku.pingBinder()) return false;

            Context appContext = context.getApplicationContext();
            if (appContext == null) appContext = context;
            try {
                deletePmRef(appContext);
                PackageManager pm = appContext.getPackageManager();
                deletePmRef(appContext);

                deleteInstallerRef(pm);
                PackageInstaller installer = pm.getPackageInstaller();
                deleteInstallerRef(pm);

                Field pmField = pm.getClass().getDeclaredField("mPM");
                pmField.setAccessible(true);
                Object mPM = pmField.get(pm);
                if (mPM == null) throw new IllegalStateException("PackageManager.mPM is null");
                IBinder pmWrapper = new ShizukuBinderWrapper(((IInterface) mPM).asBinder());
                Object wrappedPm = asInterface("android.content.pm.IPackageManager", pmWrapper);
                pmField.set(pm, wrappedPm);

                Field installerField = installer.getClass().getDeclaredField("mInstaller");
                installerField.setAccessible(true);
                Object mInstaller = installerField.get(installer);
                if (mInstaller == null) {
                    throw new IllegalStateException("PackageInstaller.mInstaller is null");
                }
                IBinder installerWrapper =
                    new ShizukuBinderWrapper(((IInterface) mInstaller).asBinder());
                Object pi = asInterface("android.content.pm.IPackageInstaller", installerWrapper);
                installerField.set(installer, pi);

                wrappedPackageManager = pm;
                wrappedInstaller = installer;
                wrappedPmField = pmField;
                wrappedInstallerField = installerField;
                originalPmValue = mPM;
                originalInstallerValue = mInstaller;
                installerProxy = pi;
                initialized = true;
                registerDeadListenerLocked();
                Log.i(TAG, "Initialized Shizuku binder wrappers");
                return true;
            } catch (Throwable throwable) {
                Log.e(TAG, "Failed to initialize Shizuku binder wrappers", throwable);
                resetLocked();
                return false;
            }
        }
    }

    static PackageInstaller getInstaller(Context context) {
        synchronized (LOCK) {
            if (initialized && Shizuku.pingBinder() && wrappedInstaller != null) {
                return wrappedInstaller;
            }
        }
        return context.getPackageManager().getPackageInstaller();
    }

    static void reset() {
        synchronized (LOCK) {
            resetLocked();
        }
    }

    private static void resetLocked() {
        if (wrappedPackageManager != null && wrappedPmField != null && originalPmValue != null) {
            try {
                wrappedPmField.set(wrappedPackageManager, originalPmValue);
            } catch (Throwable throwable) {
                Log.w(TAG, "Unable to restore PackageManager binder", throwable);
            }
        }
        if (wrappedInstaller != null && wrappedInstallerField != null
            && originalInstallerValue != null) {
            try {
                wrappedInstallerField.set(wrappedInstaller, originalInstallerValue);
            } catch (Throwable throwable) {
                Log.w(TAG, "Unable to restore PackageInstaller binder", throwable);
            }
        }
        initialized = false;
        wrappedPackageManager = null;
        wrappedInstaller = null;
        wrappedPmField = null;
        wrappedInstallerField = null;
        originalPmValue = null;
        originalInstallerValue = null;
        installerProxy = null;
    }

    private static void registerDeadListenerLocked() {
        if (deadListenerRegistered) return;
        deadListenerRegistered = true;
        try {
            Shizuku.addBinderDeadListener(new Shizuku.OnBinderDeadListener() {
                @Override
                public void onBinderDead() {
                    reset();
                }
            });
        } catch (Throwable throwable) {
            Log.w(TAG, "Unable to register Shizuku binder dead listener", throwable);
        }
    }

    private static Object asInterface(String interfaceName, IBinder binder) throws Exception {
        Class<?> stubClass = Class.forName(interfaceName + "$Stub");
        Method method = stubClass.getDeclaredMethod("asInterface", IBinder.class);
        method.setAccessible(true);
        return method.invoke(null, binder);
    }

    private static void deleteInstallerRef(PackageManager pm) throws Exception {
        Field field = pm.getClass().getDeclaredField("mInstaller");
        field.setAccessible(true);
        field.set(pm, null);
    }

    private static void deletePmRef(Context context) throws Exception {
        Context contextImpl = context;
        while (contextImpl instanceof ContextWrapper) {
            contextImpl = ((ContextWrapper) contextImpl).getBaseContext();
        }
        Field field = contextImpl.getClass().getDeclaredField("mPackageManager");
        field.setAccessible(true);
        field.set(contextImpl, null);
    }

    static void applyInstallFlags(PackageInstaller.SessionParams params, boolean allowDowngrade) {
        try {
            Field field = PackageInstaller.SessionParams.class.getDeclaredField("installFlags");
            field.setAccessible(true);
            int flags = field.getInt(params);
            flags |= INSTALL_ALLOW_TEST;
            flags |= INSTALL_REPLACE_EXISTING;
            flags |= INSTALL_FULL_APP;
            flags |= INSTALL_DONT_KILL_APP;
            if (allowDowngrade) {
                flags |= INSTALL_REQUEST_DOWNGRADE;
                flags |= INSTALL_ALLOW_DOWNGRADE;
            }
            if (Build.VERSION.SDK_INT >= 34) {
                flags |= INSTALL_BYPASS_LOW_TARGET_SDK_BLOCK;
                flags |= INSTALL_REQUEST_UPDATE_OWNERSHIP;
            }
            field.setInt(params, flags);
        } catch (Throwable throwable) {
            Log.w(TAG, "Unable to set privileged install flags", throwable);
        }
    }

    static void wrap(PackageInstaller.Session session) {
        synchronized (LOCK) {
            if (!initialized) return;
        }
        try {
            Field field = session.getClass().getDeclaredField("mSession");
            field.setAccessible(true);
            Object mSession = field.get(session);
            if (mSession == null) return;
            IBinder wrapper = new ShizukuBinderWrapper(((IInterface) mSession).asBinder());
            Object proxy = asInterface("android.content.pm.IPackageInstallerSession", wrapper);
            field.set(session, proxy);
        } catch (Throwable throwable) {
            Log.w(TAG, "Unable to wrap PackageInstaller session", throwable);
        }
    }

    static void disableVerificationForUid() {
        if (Build.VERSION.SDK_INT < 34) return;
        try {
            int uid = Shizuku.getUid();
            if (uid >= 0) {
                invokeInstallerMethod("disableVerificationForUid",
                    new Class<?>[]{int.class}, uid);
            }
        } catch (Throwable throwable) {
            Log.w(TAG, "Unable to read Shizuku uid", throwable);
        }
    }

    static void addDeveloperVerificationExperiment(String packageName) {
        if (Build.VERSION.SDK_INT < 36) return;
        invokeInstallerMethod("addDeveloperVerificationExperiment",
            new Class<?>[]{String.class, int.class, int[].class},
            packageName, 3, new int[]{1});
    }

    static boolean setPermissionsResult(int sessionId) {
        return invokeInstallerMethod("setPermissionsResult",
            new Class<?>[]{int.class, boolean.class}, sessionId, true);
    }

    private static boolean invokeInstallerMethod(String name, Class<?>[] types, Object... args) {
        Object proxy;
        synchronized (LOCK) {
            if (!initialized || !Shizuku.pingBinder()) return false;
            proxy = installerProxy;
        }
        if (proxy == null) return false;
        try {
            Class<?> iface = Class.forName("android.content.pm.IPackageInstaller");
            Method method = iface.getMethod(name, types);
            method.setAccessible(true);
            method.invoke(proxy, args);
            return true;
        } catch (Throwable throwable) {
            Log.w(TAG, "IPackageInstaller." + name + " failed", throwable);
            return false;
        }
    }

    static void disableAdbVerify(Context context) {
        synchronized (LOCK) {
            if (adbVerifyDisabled || !initialized) return;
        }
        try {
            String name = "verifier_verify_adb_installs";
            boolean included = Settings.Global.getInt(
                context.getContentResolver(), name, 1) != 0;
            if (included) {
                wrapGlobalSettings(new Runnable() {
                    @Override
                    public void run() {
                        ContextWrapper wrapper = createShellContext(context);
                        ContentResolver resolver = new ContentResolver(wrapper) {
                        };
                        Settings.Global.putInt(resolver, name, 0);
                    }
                });
            }
            synchronized (LOCK) {
                adbVerifyDisabled = true;
            }
        } catch (Throwable throwable) {
            Log.w(TAG, "Unable to disable ADB install verification", throwable);
        }
    }

    private static void wrapGlobalSettings(Runnable callback) throws Exception {
        Field field = Settings.Global.class.getDeclaredField("sProviderHolder");
        field.setAccessible(true);
        Object holder = field.get(null);
        if (holder == null) throw new IllegalStateException("Settings provider holder is null");

        Field providerField = holder.getClass().getDeclaredField("mContentProvider");
        providerField.setAccessible(true);
        Object provider = providerField.get(holder);
        if (provider == null) throw new IllegalStateException("Settings provider is null");

        Field remoteField = provider.getClass().getDeclaredField("mRemote");
        remoteField.setAccessible(true);
        IBinder binder = (IBinder) remoteField.get(provider);
        if (binder == null) throw new IllegalStateException("Settings provider binder is null");

        remoteField.set(provider, new ShizukuBinderWrapper(binder));
        try {
            callback.run();
        } finally {
            remoteField.set(provider, binder);
        }
    }

    private static ContextWrapper createShellContext(Context context) {
        if (Build.VERSION.SDK_INT >= 31) {
            return new ShellContextApi31(context);
        }
        return new ShellContextBase(context);
    }

    private static class ShellContextBase extends ContextWrapper {
        ShellContextBase(Context base) {
            super(base);
        }

        @Override
        public String getOpPackageName() {
            return "com.android.shell";
        }
    }

    private static final class ShellContextApi31 extends ShellContextBase {
        ShellContextApi31(Context base) {
            super(base);
        }

        @Override
        public AttributionSource getAttributionSource() {
            AttributionSource.Builder builder =
                new AttributionSource.Builder(Shizuku.getUid())
                    .setPackageName("com.android.shell");
            if (Build.VERSION.SDK_INT >= 34) {
                builder.setPid(Process.INVALID_PID);
            }
            return builder.build();
        }
    }
}

package com.termux.multisplit;

import android.content.BroadcastReceiver;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import moe.shizuku.api.BinderContainer;
import rikka.shizuku.Shizuku;
import rikka.sui.Sui;

/**
 * Receives the Shizuku binder for this app and initializes the privileged installer bridge.
 *
 * Adapted from vvb2060/PackageInstaller (Apache License 2.0).
 */
public final class ShizukuBinderProvider extends ContentProvider {
    private static final String TAG = "ShizukuBinderProvider";
    private static final String EXTRA_BINDER = "moe.shizuku.privileged.api.intent.extra.BINDER";
    private static final String ACTION_REQUEST_BINDER = "rikka.shizuku.intent.action.REQUEST_BINDER";
    private static final String PERMISSION_MANAGER = "moe.shizuku.manager.permission.MANAGER";

    @Override
    public boolean onCreate() {
        Shizuku.addBinderReceivedListener(new Shizuku.OnBinderReceivedListener() {
            @Override
            public void onBinderReceived() {
                initializeIfPermitted();
            }
        });
        if (!Sui.isSui()) {
            Sui.init(getContext().getPackageName());
        }
        if (Shizuku.pingBinder()) {
            initializeIfPermitted();
        } else {
            ShizukuBridge.warmUp(getContext());
        }
        return true;
    }

    private void initializeIfPermitted() {
        Context context = getContext();
        if (context == null) return;
        try {
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                ShizukuBinder.init(context);
            }
        } catch (Throwable throwable) {
            Log.w(TAG, "Unable to initialize Shizuku binder", throwable);
        }
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle reply = new Bundle();
        if (Sui.isSui()) return reply;
        if (extras == null) return reply;
        if (rikka.shizuku.ShizukuProvider.METHOD_SEND_BINDER.equals(method)) {
            handleSendBinder(extras);
        }
        return reply;
    }

    private void handleSendBinder(Bundle extras) {
        extras.setClassLoader(BinderContainer.class.getClassLoader());
        BinderContainer parcelable = extras.getParcelable(EXTRA_BINDER);
        if (parcelable == null) return;
        final IBinder binder = parcelable.binder;
        if (binder == null) return;
        final Context context = getContext();
        if (context == null) return;
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                Shizuku.onBinderReceived(binder, context.getPackageName());
            }
        });
    }

    /**
     * Asks a running Shizuku Manager for its binder if the app was started before the binder
     * arrived through the normal provider path.
     */
    public static void waitForBinder(Context context) {
        if (Shizuku.pingBinder()) return;

        final CountDownLatch latch = new CountDownLatch(1);
        final Context appContext = context.getApplicationContext() == null
            ? context : context.getApplicationContext();
        final Binder receiver = new Binder() {
            @Override
            protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
                if (code == 1) {
                    final IBinder binder = data.readStrongBinder();
                    if (binder != null) {
                        new Handler(Looper.getMainLooper()).post(new Runnable() {
                            @Override
                            public void run() {
                                Shizuku.onBinderReceived(binder, appContext.getPackageName());
                                latch.countDown();
                            }
                        });
                    } else {
                        Log.w(TAG, "Shizuku is not running");
                        latch.countDown();
                    }
                    return true;
                }
                return super.onTransact(code, data, reply, flags);
            }
        };
        Bundle data = new Bundle();
        data.putBinder("binder", receiver);
        Intent intent = new Intent(ACTION_REQUEST_BINDER)
            .setPackage(rikka.shizuku.ShizukuProvider.MANAGER_APPLICATION_ID)
            .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            .putExtra("data", data);

        context.sendOrderedBroadcast(intent, PERMISSION_MANAGER,
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    latch.countDown();
                }
            }, null, 0, null, null);
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}

package com.example.lockscreen;

import android.app.WallpaperManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

final class LockOverlay {

    private static final String MOD_PKG = "com.example.lockscreen";

    private static View root;
    private static Object manager;
    private static boolean keyguardShowing;
    private static boolean torchOn;
    private static long lastBouncerRequest;

    private LockOverlay() {}

    // ---- called from hooks -------------------------------------------------

    static void onKeyguardShow(Object mgr) {
        keyguardShowing = true;
        manager = mgr;
        reveal();
    }

    static void onKeyguardHide() {
        keyguardShowing = false;
        detach();
    }

    static void onBouncerHidden(Object mgr) {
        if (!keyguardShowing) return;
        if (System.currentTimeMillis() - lastBouncerRequest < 700) return;
        manager = mgr;
        try {
            if ((boolean) XposedHelpers.callMethod(mgr, "isBouncerShowing")) return;
        } catch (Throwable ignored) { }
        reveal();
    }

    // ---- overlay -----------------------------------------------------------

    private static Context ctx() {
        try {
            return (Context) XposedHelpers.getObjectField(manager, "mContext");
        } catch (Throwable t) {
            XposedBridge.log("LockMod: ctx: " + t);
            return null;
        }
    }

    private static void reveal() {
        final Context c = ctx();
        if (c == null) return;
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
                if (root == null || root.getParent() == null) {
                    detach();
                    root = build(c);
                    WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            WindowManager.LayoutParams.TYPE_KEYGUARD_DIALOG,
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                                    | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                            PixelFormat.OPAQUE);
                    lp.setTitle("LockMod");
                    lp.layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
                    wm.addView(root, lp);
                }
                root.animate().cancel();
                root.setTranslationY(0f);
                root.setAlpha(1f);
                root.setVisibility(View.VISIBLE);
            } catch (Throwable t) {
                XposedBridge.log("LockMod: reveal: " + t);
            }
        });
    }

    private static void detach() {
        final View r = root;
        root = null;
        if (r == null) return;
        try {
            Context c = ctx();
            if (c != null && r.getParent() != null) {
                ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).removeViewImmediate(r);
            }
        } catch (Throwable t) {
            XposedBridge.log("LockMod: detach: " + t);
        }
    }

    private static int statusBarHeight(Context c) {
        int id = c.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? c.getResources().getDimensionPixelSize(id) : 0;
    }

    private static View build(Context sysCtx) throws Exception {
        Context modCtx = sysCtx.createPackageContext(MOD_PKG,
                Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
        final View v = LayoutInflater.from(modCtx).inflate(R.layout.lock_overlay, null);

        ((ImageView) v.findViewById(R.id.lock_wallpaper))
                .setImageDrawable(loadWallpaper(sysCtx));

        final View torch = v.findViewById(R.id.btn_torch);
        torch.setOnClickListener(x -> {
            toggleTorch(sysCtx);
            torch.setAlpha(torchOn ? 1f : 0.7f);
        });
        torch.setAlpha(torchOn ? 1f : 0.7f);

        v.findViewById(R.id.btn_camera).setOnClickListener(x -> openCamera(sysCtx));

        v.setOnTouchListener(new View.OnTouchListener() {
            float downY;
            VelocityTracker vt;

            @Override
            public boolean onTouch(View view, MotionEvent e) {
                int h = view.getHeight();
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downY = e.getRawY();
                        vt = VelocityTracker.obtain();
                        vt.addMovement(e);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        if (vt != null) vt.addMovement(e);
                        float dy = Math.max(0f, downY - e.getRawY());
                        view.setTranslationY(-dy * 0.6f);
                        view.setAlpha(Math.max(0f, 1f - dy / (h * 0.7f)));
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        float dy = downY - e.getRawY();
                        float vy = 0f;
                        if (vt != null) {
                            vt.addMovement(e);
                            vt.computeCurrentVelocity(1000);
                            vy = vt.getYVelocity();
                            vt.recycle();
                            vt = null;
                        }
                        if (e.getActionMasked() == MotionEvent.ACTION_UP
                                && (dy > h * 0.2f || vy < -1200f)) {
                            view.animate().translationY(-h * 0.25f).alpha(0f)
                                    .setDuration(160)
                                    .withEndAction(() -> {
                                        view.setVisibility(View.GONE);
                                        requestBouncer();
                                    }).start();
                        } else {
                            view.animate().translationY(0f).alpha(1f).setDuration(200).start();
                        }
                        return true;
                    }
                }
                return true;
            }
        });
        return v;
    }

    // ---- actions -----------------------------------------------------------

    private static void requestBouncer() {
        if (manager == null) return;
        lastBouncerRequest = System.currentTimeMillis();
        try {
            XposedHelpers.callMethod(manager, "showPrimaryBouncer", true);
        } catch (Throwable t1) {
            try {
                XposedHelpers.callMethod(manager, "showBouncer", true);
            } catch (Throwable t2) {
                XposedBridge.log("LockMod: bouncer: " + t2);
                reveal();
            }
        }
    }

    private static void toggleTorch(Context c) {
        try {
            CameraManager cm = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
            for (String id : cm.getCameraIdList()) {
                Boolean flash = cm.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (Boolean.TRUE.equals(flash)) {
                    torchOn = !torchOn;
                    cm.setTorchMode(id, torchOn);
                    return;
                }
            }
        } catch (Throwable t) {
            XposedBridge.log("LockMod: torch: " + t);
        }
    }

    private static void openCamera(Context c) {
        try {
            c.startActivity(new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            try {
                c.startActivity(new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable t2) {
                XposedBridge.log("LockMod: camera: " + t2);
            }
        }
    }

    private static Drawable loadWallpaper(Context c) {
        try {
            WallpaperManager wm = WallpaperManager.getInstance(c);
            ParcelFileDescriptor pfd = wm.getWallpaperFile(WallpaperManager.FLAG_LOCK);
            if (pfd != null) {
                Bitmap bmp = BitmapFactory.decodeFileDescriptor(pfd.getFileDescriptor());
                pfd.close();
                if (bmp != null) return new BitmapDrawable(c.getResources(), bmp);
            }
            return wm.getDrawable();
        } catch (Throwable t) {
            XposedBridge.log("LockMod: wallpaper: " + t);
            return null;
        }
    }
}

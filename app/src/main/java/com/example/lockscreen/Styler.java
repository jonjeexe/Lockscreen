package com.example.lockscreen;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.TextView;

import de.robv.android.xposed.XposedBridge;

/** Restyles the stock keyguard and runs the long-press "edit clock" mode. */
final class Styler {

    private static final int KEY_BASE = 0x7f0e1a01;   // tag: original clock text size
    private static final int KEY_GLASS = 0x7f0e1a02;  // tag: glass already applied
    private static final String PREFS = "lockmod";
    private static final String PREF_SCALE = "clock_scale";
    static final float MIN_SCALE = 0.7f, MAX_SCALE = 1.8f;

    private static final Handler H = new Handler(Looper.getMainLooper());

    static float scale = 1f;
    private static float snapshot = 1f;

    private static boolean editing, synthetic, pressing;
    private static float downRawX, downRawY;
    private static long downTime;
    private static Runnable pressRunnable;

    private static ViewGroup root;
    private static View clockCache;
    private static EditLayer layer;
    private static ViewTreeObserver obs;
    private static ViewTreeObserver.OnPreDrawListener pre;
    private static BroadcastReceiver offReceiver;
    private static int frame, nextSearch;

    private Styler() {}

    // ---- install -----------------------------------------------------------

    static void install(ViewGroup r, boolean force) {
        if (!force && root == r && pre != null) return;
        if (obs != null && obs.isAlive() && pre != null) obs.removeOnPreDrawListener(pre);
        root = r;
        clockCache = null;
        scale = prefs(r.getContext()).getFloat(PREF_SCALE, 1f);
        obs = r.getViewTreeObserver();
        pre = () -> {
            try { tick(); } catch (Throwable t) { XposedBridge.log("LockMod: tick: " + t); }
            return true;
        };
        obs.addOnPreDrawListener(pre);
    }

    private static SharedPreferences prefs(Context c) {
        return c.createDeviceProtectedStorageContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // Runs before every draw of the shade window; keeps our styling applied
    // even if SystemUI resets it.
    private static void tick() {
        ViewGroup r = root;
        if (r == null) return;
        View sv = clock(r);
        if (editing && (sv == null || !sv.isShown())) {
            H.post(() -> exitEdit(false));
            return;
        }
        if (sv != null) applyClock(sv);
        if ((frame++ & 31) == 0) styleShortcuts(r);
    }

    // ---- glass drawables ---------------------------------------------------

    static Drawable glassCard(Context c) {
        boolean night = (c.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                night ? new int[]{0xA6323840, 0x8C1E232B} : new int[]{0xC7FFFFFF, 0x8CFFFFFF});
        g.setStroke(dp(c, 1), night ? 0x40FFFFFF : 0x99FFFFFF);
        // LayerDrawable wrapper: NotificationBackgroundView sets corner radii on layer 0.
        return new LayerDrawable(new Drawable[]{g});
    }

    static Drawable glassPill(Context c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x55FFFFFF, 0x26FFFFFF});
        g.setCornerRadius(dp(c, 100));
        g.setStroke(dp(c, 1), 0x66FFFFFF);
        return g;
    }

    private static Drawable glassOval(Context c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x59FFFFFF, 0x26FFFFFF});
        g.setShape(GradientDrawable.OVAL);
        g.setStroke(dp(c, 1), 0x77FFFFFF);
        return g;
    }

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    // Flashlight / camera shortcuts -> glass circles.
    private static void styleShortcuts(ViewGroup r) {
        Context c = r.getContext();
        for (String name : new String[]{"start_button", "end_button"}) {
            int id = c.getResources().getIdentifier(name, "id", "com.android.systemui");
            if (id == 0) continue;
            View v = r.findViewById(id);
            if (v != null && v.getTag(KEY_GLASS) == null) {
                v.setBackground(glassOval(c));
                v.setTag(KEY_GLASS, Boolean.TRUE);
            }
        }
    }

    // ---- clock -------------------------------------------------------------

    private static View clock(ViewGroup r) {
        if (clockCache != null && clockCache.isAttachedToWindow()) return clockCache;
        if (frame < nextSearch) return null;
        View v = find(r, "KeyguardStatusView");
        if (v == null) v = find(r, "KeyguardClockSwitch");
        clockCache = v;
        if (v == null) nextSearch = frame + 60;
        return v;
    }

    private static View find(View v, String simpleName) {
        for (Class<?> c = v.getClass(); c != null && c != View.class; c = c.getSuperclass()) {
            if (simpleName.equals(c.getSimpleName())) return v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View f = find(g.getChildAt(i), simpleName);
                if (f != null) return f;
            }
        }
        return null;
    }

    static void setScale(float s) {
        scale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, s));
        if (root != null && clockCache != null) applyClock(clockCache);
    }

    // Resizes by text size so layout reflows and everything below moves down.
    private static void applyClock(View v) {
        if (v instanceof TextView && v.getClass().getName().contains("Clock")) {
            TextView t = (TextView) v;
            if (t.getShadowRadius() == 0f) {
                t.setShadowLayer(dp(t.getContext(), 10), 0f, dp(t.getContext(), 2), 0x55000000);
            }
            Object tag = t.getTag(KEY_BASE);
            float base;
            if (tag == null) {
                base = t.getTextSize();
                t.setTag(KEY_BASE, base);
            } else {
                base = (Float) tag;
            }
            if (scale != 1f) {
                float want = base * scale;
                if (Math.abs(t.getTextSize() - want) > 0.5f) {
                    t.setTextSize(TypedValue.COMPLEX_UNIT_PX, want);
                }
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) applyClock(g.getChildAt(i));
        }
    }

    // ---- touch: long press on empty space -> edit mode ---------------------

    /** @return true to consume the event. */
    static boolean onTouch(ViewGroup r, MotionEvent e) {
        if (synthetic) return false;

        if (editing && layer != null) {
            layer.dispatchTouchEvent(e);
            return true;
        }

        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                cancelPress();
                if (isEmptySpot(r, e.getRawX(), e.getRawY())) {
                    downRawX = e.getRawX();
                    downRawY = e.getRawY();
                    downTime = e.getDownTime();
                    pressing = true;
                    pressRunnable = () -> {
                        if (pressing) enterEdit(r);
                    };
                    H.postDelayed(pressRunnable, ViewConfiguration.getLongPressTimeout() + 100L);
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (pressing) {
                    float slop = ViewConfiguration.get(r.getContext()).getScaledTouchSlop();
                    if (e.getPointerCount() > 1
                            || Math.hypot(e.getRawX() - downRawX, e.getRawY() - downRawY) > slop) {
                        cancelPress();
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_DOWN:
                cancelPress();
                break;
            default:
                break;
        }
        return false;
    }

    private static void cancelPress() {
        pressing = false;
        if (pressRunnable != null) H.removeCallbacks(pressRunnable);
        pressRunnable = null;
    }

    private static boolean isEmptySpot(ViewGroup r, float rx, float ry) {
        View sv = clock(r);
        if (sv == null || !sv.isShown() || sv.getAlpha() < 0.95f) return false;
        if (inside(sv, rx, ry)) return false;

        View stack = find(r, "NotificationStackScrollLayout");
        if (stack instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) stack;
            for (int i = 0; i < g.getChildCount(); i++) {
                if (inside(g.getChildAt(i), rx, ry)) return false;
            }
        }
        Context c = r.getContext();
        for (String name : new String[]{"start_button", "end_button"}) {
            int id = c.getResources().getIdentifier(name, "id", "com.android.systemui");
            if (id != 0 && inside(r.findViewById(id), rx, ry)) return false;
        }
        int h = r.getHeight();
        return ry > h * 0.06f && ry < h * 0.88f;
    }

    private static boolean inside(View v, float rx, float ry) {
        if (v == null || v.getVisibility() != View.VISIBLE) return false;
        int[] l = new int[2];
        v.getLocationOnScreen(l);
        return rx >= l[0] && rx <= l[0] + v.getWidth() && ry >= l[1] && ry <= l[1] + v.getHeight();
    }

    // ---- edit mode ---------------------------------------------------------

    private static void enterEdit(ViewGroup r) {
        View sv = clock(r);
        if (sv == null || editing) return;
        cancelPress();
        editing = true;
        snapshot = scale;

        // Tell stock gesture handlers the finger-down gesture is over.
        long now = android.os.SystemClock.uptimeMillis();
        MotionEvent cancel = MotionEvent.obtain(downTime, now, MotionEvent.ACTION_CANCEL,
                downRawX, downRawY, 0);
        synthetic = true;
        try {
            r.dispatchTouchEvent(cancel);
        } finally {
            synthetic = false;
            cancel.recycle();
        }

        layer = new EditLayer(r.getContext(), sv,
                () -> exitEdit(false), () -> exitEdit(true));
        layer.setTranslationZ(dp(r.getContext(), 50));
        r.addView(layer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        r.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);

        offReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                exitEdit(false);
            }
        };
        r.getContext().registerReceiver(offReceiver, new IntentFilter(Intent.ACTION_SCREEN_OFF));
    }

    static void exitEdit(boolean save) {
        if (!editing) return;
        editing = false;
        ViewGroup r = root;
        if (save) {
            if (r != null) prefs(r.getContext()).edit().putFloat(PREF_SCALE, scale).apply();
        } else {
            setScale(snapshot);
            if (snapshot == 1f && clockCache != null) restoreClock(clockCache);
        }
        if (r != null) {
            if (layer != null) r.removeView(layer);
            if (offReceiver != null) {
                try { r.getContext().unregisterReceiver(offReceiver); } catch (Throwable ignored) { }
            }
        }
        layer = null;
        offReceiver = null;
    }

    private static void restoreClock(View v) {
        if (v instanceof TextView && v.getTag(KEY_BASE) instanceof Float) {
            ((TextView) v).setTextSize(TypedValue.COMPLEX_UNIT_PX, (Float) v.getTag(KEY_BASE));
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) restoreClock(g.getChildAt(i));
        }
    }
}

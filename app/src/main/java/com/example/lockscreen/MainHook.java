package com.example.lockscreen;

import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

public class MainHook implements IXposedHookLoadPackage {

    private static final String[] SHADE_WINDOW = {
            "com.android.systemui.shade.NotificationShadeWindowView",
            "com.android.systemui.statusbar.phone.NotificationShadeWindowView"
    };
    private static final String NOTIF_BG =
            "com.android.systemui.statusbar.notification.row.NotificationBackgroundView";

    @Override
    public void handleLoadPackage(LoadPackageParam lp) {
        if (!"com.android.systemui".equals(lp.packageName)) return;
        hookShadeWindow(lp.classLoader);
        hookNotificationBackground(lp.classLoader);
    }

    // Root view of keyguard/shade: install styling + long-press edit mode.
    private static void hookShadeWindow(ClassLoader cl) {
        Class<?> w = null;
        for (String n : SHADE_WINDOW) {
            w = XposedHelpers.findClassIfExists(n, cl);
            if (w != null) break;
        }
        if (w == null) {
            XposedBridge.log("LockMod: NotificationShadeWindowView not found");
            return;
        }

        XC_MethodHook attach = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    Styler.install((ViewGroup) p.thisObject, true);
                } catch (Throwable t) {
                    XposedBridge.log("LockMod: install: " + t);
                }
            }
        };
        log("onAttachedToWindow", XposedBridge.hookAllMethods(w, "onAttachedToWindow", attach).size());
        log("onFinishInflate", XposedBridge.hookAllMethods(w, "onFinishInflate", attach).size());

        log("dispatchTouchEvent", XposedBridge.hookAllMethods(w, "dispatchTouchEvent",
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            ViewGroup root = (ViewGroup) p.thisObject;
                            Styler.install(root, false);
                            if (Styler.onTouch(root, (MotionEvent) p.args[0])) {
                                p.setResult(true);
                            }
                        } catch (Throwable t) {
                            XposedBridge.log("LockMod: touch: " + t);
                        }
                    }
                }).size());
    }

    // Notification cards -> frosted glass cards.
    private static void hookNotificationBackground(ClassLoader cl) {
        Class<?> bg = XposedHelpers.findClassIfExists(NOTIF_BG, cl);
        if (bg == null) {
            XposedBridge.log("LockMod: NotificationBackgroundView not found");
            return;
        }

        // Stock tint uses SRC_ATOP, which would make the glass opaque again.
        log("setTint", XposedBridge.hookAllMethods(bg, "setTint", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                p.args[0] = 0;
            }
        }).size());

        log("setCustomBackground", XposedBridge.hookAllMethods(bg, "setCustomBackground",
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            View v = (View) p.thisObject;
                            Object a = p.args[0];
                            if (a instanceof Drawable) {
                                p.args[0] = Styler.glassCard(v.getContext());
                            } else if (a instanceof Integer) {
                                // resource-id overload: reroute to the Drawable overload
                                p.setResult(null);
                                XposedHelpers.callMethod(v, "setCustomBackground",
                                        Styler.glassCard(v.getContext()));
                            }
                        } catch (Throwable t) {
                            XposedBridge.log("LockMod: bg: " + t);
                        }
                    }
                }).size());
    }

    private static void log(String name, int n) {
        XposedBridge.log("LockMod: hook " + name + " -> " + n + " method(s)");
    }
}

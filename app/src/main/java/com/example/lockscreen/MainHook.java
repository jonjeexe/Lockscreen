package com.example.lockscreen;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

public class MainHook implements IXposedHookLoadPackage {

    private static final String SYSUI = "com.android.systemui";
    private static final String SBKVM =
            "com.android.systemui.statusbar.phone.StatusBarKeyguardViewManager";

    @Override
    public void handleLoadPackage(LoadPackageParam lp) {
        if (!SYSUI.equals(lp.packageName)) return;

        Class<?> mgr = XposedHelpers.findClassIfExists(SBKVM, lp.classLoader);
        if (mgr == null) {
            XposedBridge.log("LockMod: " + SBKVM + " not found");
            return;
        }

        // show() matched 0 methods on this ROM, so use reset()/wake as show triggers.
        XC_MethodHook showTrigger = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (isKeyguardShowing(p.thisObject)) {
                    XposedBridge.log("LockMod: keyguard showing via " + p.method.getName());
                    LockOverlay.onKeyguardShow(p.thisObject);
                }
            }
        };
        hook(mgr, "show", showTrigger);
        hook(mgr, "reset", showTrigger);
        hook(mgr, "onStartedWakingUp", showTrigger);
        hook(mgr, "onFinishedGoingToSleep", showTrigger);

        hook(mgr, "hide", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                XposedBridge.log("LockMod: hide() fired");
                LockOverlay.onKeyguardHide();
            }
        });
        hook(mgr, "hideBouncer", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                LockOverlay.onBouncerHidden(p.thisObject);
            }
        });
        hook(mgr, "onStartedGoingToSleep", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                LockOverlay.onBouncerHidden(p.thisObject);
            }
        });
    }

    private static boolean isKeyguardShowing(Object mgr) {
        try {
            Object ksc = XposedHelpers.getObjectField(mgr, "mKeyguardStateController");
            return (boolean) XposedHelpers.callMethod(ksc, "isShowing");
        } catch (Throwable t) {
            XposedBridge.log("LockMod: isShowing failed: " + t);
            return false;
        }
    }

    private static void hook(Class<?> c, String name, XC_MethodHook cb) {
        try {
            int n = XposedBridge.hookAllMethods(c, name, cb).size();
            XposedBridge.log("LockMod: hook " + name + " -> " + n + " method(s)");
        } catch (Throwable t) {
            XposedBridge.log("LockMod: hook " + name + " failed: " + t);
        }
    }
}

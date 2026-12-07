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

        hook(mgr, "show", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                LockOverlay.onKeyguardShow(p.thisObject);
            }
        });
        hook(mgr, "hide", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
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

    private static void hook(Class<?> c, String name, XC_MethodHook cb) {
        try {
            XposedBridge.hookAllMethods(c, name, cb);
        } catch (Throwable t) {
            XposedBridge.log("LockMod: hook " + name + " failed: " + t);
        }
    }
}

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
        XposedBridge.log("LockMod: loaded in " + lp.packageName);
        if (!SYSUI.equals(lp.packageName)) return;

        Class<?> mgr = XposedHelpers.findClassIfExists(SBKVM, lp.classLoader);
        if (mgr == null) {
            XposedBridge.log("LockMod: " + SBKVM + " not found");
            return;
        }
        XposedBridge.log("LockMod: class found, hooking");

        hook(mgr, "show", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                XposedBridge.log("LockMod: show() fired");
                LockOverlay.onKeyguardShow(p.thisObject);
            }
        });
        hook(mgr, "hide", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                XposedBridge.log("LockMod: hide() fired");
                LockOverlay.onKeyguardHide();
            }
        });
        hook(mgr, "hideBouncer", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                XposedBridge.log("LockMod: hideBouncer() fired");
                LockOverlay.onBouncerHidden(p.thisObject);
            }
        });
        hook(mgr, "onStartedGoingToSleep", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                XposedBridge.log("LockMod: onStartedGoingToSleep() fired");
                LockOverlay.onBouncerHidden(p.thisObject);
            }
        });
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

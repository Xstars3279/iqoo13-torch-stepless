package com.iqoo.torchstepless.xposed;

import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.lang.reflect.Method;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * LSPosed hook for Vivo OriginOS SystemUIPlugin flashlight panel & QS tile.
 * - Self-hooks SetupActivity.isModuleActive() -> true.
 * - Fixed boost curve: 1..100% ALWAYS maps to CODES_MAIN (7..53); >100..147% extends to 53..78.
 * - vivo private View.setNightMode(0) + SRC_IN rounded mask + ~92% white fill (0xECFFFFFF).
 * - Smooth enter/exit animations hooked onto showWithAnim / showWithAnimSimple / hideWithAnim.
 * - Keeps stock header text synced across refreshFlashlightState / updateFlashLightState.
 * - Bidirectional state & config sync with TorchStepless app via torch_cfg + ACTION_SYNC.
 */
public class TorchHook implements IXposedHookLoadPackage {

    private static final String TAG = "TorchSteplessHook: ";
    private static final String PKG_APP = "com.iqoo.torchstepless";
    private static final String ACT_SET = "com.iqoo.torchstepless.ACTION_SET";
    private static final String ACT_OFF = "com.iqoo.torchstepless.ACTION_OFF";
    private static final String ACT_SYNC = "com.iqoo.torchstepless.ACTION_SYNC";
    private static final String CFG_FILE = "/data/local/tmp/torch_cfg";
    private static final int UDP_PORT = 47321;

    private static final String CLS_DETAIL =
            "com.vivo.systemuiplugin.systemui.qs.flashlight.FlashlightDetailLayout";
    private static final String CLS_CTRL =
            "com.vivo.systemuiplugin.systemui.statusbar.policy.VivoFlashlightControllerImpl";
    private static final String CLS_TILE =
            "com.vivo.systemuiplugin.systemui.qs.tiles.VivoFlashlightTile";

    private static final int[] CODES_MAIN  = {7, 8, 13, 18, 23, 28, 33, 38, 43, 48, 53};
    private static final int[] CODES_BOOST_TAIL = {53, 58, 63, 68, 73, 78};
    private static final int[][] HALF_MAIN = buildHalfSteps(CODES_MAIN);
    private static final int[][] HALF_BOOST_TAIL = buildHalfSteps(CODES_BOOST_TAIL);
    private static final int[] FREQS = {100, 150, 200};

    private static volatile boolean hookedDetail = false;
    private static volatile boolean hookedCtrl = false;
    private static volatile boolean hookedTile = false;

    private static volatile float lastPercent = 0.0f;
    private static volatile float savedOnPercent = 35.0f;
    private static volatile boolean moonActive = false;
    private static volatile boolean unlockLow = false;
    private static volatile boolean unlockBoost = false;
    private static volatile boolean useGamma = true;
    private static volatile boolean usePwm = true;
    private static volatile boolean powerBtnOff = true;
    private static volatile boolean takeoverEnabled = true;
    private static volatile int moonLedMode = 4;
    private static volatile int moonLedIdx = 0;
    private static volatile int freqIdx = 1;
    private static volatile long lastWakeMs = 0L;
    private static volatile long lastLocalWriteMs = 0L;
    private static volatile Object lastTileObj = null;

    private static volatile float lastTileScreenX = -1f;
    private static volatile float lastTileScreenY = -1f;
    private static volatile float lastTileW = 0f;
    private static volatile float lastTileH = 0f;
    private static volatile long lastSentTs = 0L;

    // Active panel refs for show/hide/refresh hooks
    private static volatile View activeOverlay = null;
    private static volatile View activeBar = null;
    private static volatile View activeRow = null;
    private static volatile ImageView activeIcon = null;
    private static volatile TextView activeTv = null;
    private static volatile OriginPillView activePill = null;
    private static volatile Runnable activeRefresh = null;

    private static Method mSetNightMode;
    private static boolean mSetNightModeLookedUp = false;

    private static final ExecutorService UDP_IO = Executors.newSingleThreadExecutor();
    private static final ExecutorService QUERY_IO = Executors.newSingleThreadExecutor();
    private static DatagramSocket udpSock;
    private static DatagramSocket querySock;
    private static InetAddress loopback;

    private static int[][] buildHalfSteps(int[] codes) {
        int n = codes.length * 2 - 1;
        int[][] out = new int[n][4];
        int k = 0;
        for (int i = 0; i < codes.length; i++) {
            int c = codes[i];
            out[k++] = new int[]{c, c, c, c};
            if (i + 1 < codes.length) {
                int next = codes[i + 1];
                out[k++] = new int[]{next, next, next, c};
            }
        }
        return out;
    }

    private static void disableNightInvert(View v) {
        if (v == null) return;
        if (Build.VERSION.SDK_INT >= 29) {
            try { v.setForceDarkAllowed(false); } catch (Throwable ignored) {}
        }
        if (!mSetNightModeLookedUp) {
            mSetNightModeLookedUp = true;
            try { mSetNightMode = View.class.getMethod("setNightMode", int.class); } catch (Throwable ignored) {}
        }
        if (mSetNightMode != null) {
            try { mSetNightMode.invoke(v, 0); } catch (Throwable ignored) {}
        }
    }

    private static boolean isNightMode(Context ctx) {
        if (ctx == null) return true;
        return (ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private static boolean queryDaemonState() {
        try {
            Future<String> fut = QUERY_IO.submit(new Callable<String>() {
                @Override
                public String call() {
                    try {
                        if (querySock == null) {
                            querySock = new DatagramSocket();
                            querySock.setSoTimeout(25);
                        }
                        if (loopback == null) loopback = InetAddress.getByName("127.0.0.1");
                        byte[] data = "GET\n".getBytes(StandardCharsets.UTF_8);
                        querySock.send(new DatagramPacket(data, data.length, loopback, UDP_PORT));
                        byte[] buf = new byte[160];
                        DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                        querySock.receive(pkt);
                        return new String(pkt.getData(), 0, pkt.getLength(), StandardCharsets.UTF_8).trim();
                    } catch (Throwable ignored) {
                        return null;
                    }
                }
            });
            String resp = fut.get(35, TimeUnit.MILLISECONDS);
            if (resp != null && resp.startsWith("STATE ")) {
                String[] parts = resp.substring(6).trim().split("\\s+");
                if (parts.length >= 10) {
                    boolean on = Integer.parseInt(parts[0]) != 0;
                    float p = Float.parseFloat(parts[1]);
                    boolean m = Integer.parseInt(parts[2]) != 0;
                    unlockLow = Integer.parseInt(parts[3]) != 0;
                    unlockBoost = Integer.parseInt(parts[4]) != 0;
                    useGamma = Integer.parseInt(parts[5]) != 0;
                    usePwm = Integer.parseInt(parts[6]) != 0;
                    int freq = Integer.parseInt(parts[7]);
                    for (int i = 0; i < FREQS.length; i++) if (FREQS[i] == freq) freqIdx = i;
                    powerBtnOff = Integer.parseInt(parts[8]) != 0;
                    float sp = Float.parseFloat(parts[9]);
                    if (sp >= 1.0f && sp <= 147.0f) savedOnPercent = sp;
                    if (parts.length >= 11) takeoverEnabled = Integer.parseInt(parts[10]) != 0;
                    if (parts.length >= 12) {
                        int mm = Integer.parseInt(parts[11]);
                        if (mm >= 0 && mm <= 4) moonLedMode = mm;
                    }
                    if (parts.length >= 13) {
                        int mi = Integer.parseInt(parts[12]);
                        if (mi >= 0 && mi <= 3) moonLedIdx = mi;
                    }
                    if (!on) { lastPercent = 0f; moonActive = false; }
                    else if (m) { moonActive = true; lastPercent = 0f; }
                    else { moonActive = false; lastPercent = p; }
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static void loadConfigFromApp() {
        try {
            long now = System.currentTimeMillis();
            if (now - lastLocalWriteMs < 250L) return;
            if (queryDaemonState()) return;
            File f = new File(CFG_FILE);
            if (!f.exists()) return;
            BufferedReader br = new BufferedReader(new FileReader(f));
            String line = br.readLine();
            br.close();
            if (line == null) return;
            String[] parts = line.trim().split("\\s+");
            if (parts.length >= 1) {
                int freq = Integer.parseInt(parts[0]);
                for (int i = 0; i < FREQS.length; i++) if (FREQS[i] == freq) freqIdx = i;
            }
            if (parts.length >= 2) useGamma = Integer.parseInt(parts[1]) != 0;
            if (parts.length >= 3) unlockBoost = Integer.parseInt(parts[2]) != 0;
            if (parts.length >= 6) {
                boolean on = Integer.parseInt(parts[3]) != 0;
                float p = Float.parseFloat(parts[4]);
                boolean m = Integer.parseInt(parts[5]) != 0;
                if (!on) {
                    lastPercent = 0f;
                    moonActive = false;
                } else if (m) {
                    moonActive = true;
                    lastPercent = 0f;
                } else {
                    moonActive = false;
                    lastPercent = p;
                    if (p > 0.5f) savedOnPercent = p;
                }
            }
            if (parts.length >= 7) unlockLow = Integer.parseInt(parts[6]) != 0;
            if (parts.length >= 8) usePwm = Integer.parseInt(parts[7]) != 0;
            if (parts.length >= 9) powerBtnOff = Integer.parseInt(parts[8]) != 0;
            if (parts.length >= 10) {
                float sp = Float.parseFloat(parts[9]);
                if (sp >= 1.0f && sp <= 147.0f) savedOnPercent = sp;
            }
            if (parts.length >= 11) takeoverEnabled = Integer.parseInt(parts[10]) != 0;
            if (parts.length >= 12) {
                int mm = Integer.parseInt(parts[11]);
                if (mm >= 0 && mm <= 4) moonLedMode = mm;
            }
            if (parts.length >= 13) {
                int mi = Integer.parseInt(parts[12]);
                if (mi >= 0 && mi <= 3) moonLedIdx = mi;
            }
        } catch (Throwable ignored) {}
    }

    private static void syncStateToApp(Context ctx, boolean force) {
        // State is persisted directly in torchd / torch_cfg; no noisy broadcast needed.
    }

    private static float maxPercent() { return unlockBoost ? 147.0f : 100.0f; }
    private static boolean isSteplessOn() { return moonActive || lastPercent > 0.5f; }
    private static int curFreq() { return FREQS[freqIdx]; }

    /** Fixed curve: 1..100% ALWAYS maps to CODES_MAIN (7..53) so toggling boost NEVER shifts brightness! */
    private static String buildCommand(float percent, boolean moon) {
        int freq = curFreq();
        if (moon) {
            int led = (moonLedMode == 4) ? moonLedIdx : moonLedMode;
            if (led < 0 || led > 3) led = 0;
            int[] v = {0, 0, 0, 0};
            v[led] = 15;
            return String.format(Locale.US, "SET4 1 %d %d %d %d %d %d %d %d 0 %d",
                    v[0], v[1], v[2], v[3], v[0], v[1], v[2], v[3], freq);
        }
        if (percent <= 0.5f) return "OFF";

        int[][] steps;
        double norm;
        if (unlockBoost && percent > 100.0f) {
            steps = HALF_BOOST_TAIL;
            norm = Math.max(0.0, Math.min(1.0, (percent - 100.0) / 47.0));
        } else {
            steps = HALF_MAIN;
            norm = Math.max(0.0, Math.min(1.0, (percent - 1.0) / 99.0));
        }

        double mapped = useGamma ? Math.pow(norm, 2.2) : norm;
        double pos = mapped * (steps.length - 1);
        int i0 = (int) Math.floor(pos);
        if (i0 < 0) i0 = 0;
        if (i0 >= steps.length - 1) i0 = steps.length - 1;
        int i1 = Math.min(i0 + 1, steps.length - 1);
        double frac = pos - i0;

        int[] lo = steps[i0];
        int[] hi = steps[i1];
        int duty;
        if (!usePwm || i0 == i1) {
            int[] snap = (frac >= 0.5) ? hi : lo;
            lo = snap;
            hi = snap;
            duty = 0;
        } else {
            duty = (int) (Math.round((frac * 100.0) / 5.0) * 5);
            if (duty <= 5) { hi = lo; duty = 0; }
            else if (duty >= 95) { lo = hi; duty = 0; }
        }

        return String.format(Locale.US, "SET4 1 %d %d %d %d %d %d %d %d %d %d",
                lo[0], lo[1], lo[2], lo[3], hi[0], hi[1], hi[2], hi[3], duty, freq);
    }

    private static String buildSyncCmd() {
        return String.format(Locale.US, "SYNC %d %.2f %d %d %d %d %d %d %d %.2f %d %d %d",
                isSteplessOn() ? 1 : 0,
                moonActive ? 0.5f : lastPercent,
                moonActive ? 1 : 0,
                (unlockLow || moonActive) ? 1 : 0,
                unlockBoost ? 1 : 0,
                useGamma ? 1 : 0,
                usePwm ? 1 : 0,
                curFreq(),
                powerBtnOff ? 1 : 0,
                savedOnPercent >= 1.0f ? savedOnPercent : 35.0f,
                takeoverEnabled ? 1 : 0,
                moonLedMode,
                moonLedIdx);
    }

    private static void sendDirect(final Context ctx, final float percent, final boolean moon, final boolean isOff) {
        lastLocalWriteMs = System.currentTimeMillis();
        final String cmd = isOff ? "OFF" : buildCommand(percent, moon);
        final String syncCmd = buildSyncCmd();
        UDP_IO.execute(new Runnable() {
            @Override
            public void run() {
                boolean acked = false;
                try {
                    if (udpSock == null) {
                        udpSock = new DatagramSocket();
                        udpSock.setSoTimeout(35);
                    }
                    if (loopback == null) loopback = InetAddress.getByName("127.0.0.1");
                    byte[] data = (cmd + "\n").getBytes(StandardCharsets.UTF_8);
                    udpSock.send(new DatagramPacket(data, data.length, loopback, UDP_PORT));
                    byte[] ackBuf = new byte[64];
                    udpSock.receive(new DatagramPacket(ackBuf, ackBuf.length));
                    byte[] sdata = (syncCmd + "\n").getBytes(StandardCharsets.UTF_8);
                    udpSock.send(new DatagramPacket(sdata, sdata.length, loopback, UDP_PORT));
                    udpSock.receive(new DatagramPacket(ackBuf, ackBuf.length));
                    acked = true;
                } catch (Throwable ignored) {}
                if (!acked && ctx != null) {
                    long now = System.currentTimeMillis();
                    if (now - lastWakeMs > 800) {
                        lastWakeMs = now;
                        try {
                            Intent i = new Intent(isOff ? ACT_OFF : ACT_SET);
                            i.setPackage(PKG_APP);
                            i.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES | Intent.FLAG_RECEIVER_FOREGROUND);
                            i.putExtra("percent", percent);
                            i.putExtra("moon", moon);
                            i.putExtra("on", !isOff);
                            ctx.sendBroadcast(i);
                        } catch (Throwable ignored) {}
                    }
                }
            }
        });
        refreshQsTile();
    }

    private static void refreshQsTile() {
        Object tile = lastTileObj;
        if (tile == null) return;
        try { tile.getClass().getMethod("refreshState").invoke(tile); } catch (Throwable ignored) {}
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        // Self-hook so SetupActivity can verify LSPosed activation accurately
        if (PKG_APP.equals(lpparam.packageName)) {
            try {
                XposedHelpers.findAndHookMethod(
                        "com.iqoo.torchstepless.SetupActivity", lpparam.classLoader,
                        "isModuleActive", new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                param.setResult(true);
                            }
                        });
            } catch (Throwable ignored) {}
            return;
        }

        if ("android".equals(lpparam.packageName)) {
            hookSystemServer(lpparam.classLoader);
            return;
        }
        if ("com.vivo.SmartKey".equals(lpparam.packageName)) {
            hookSmartKey(lpparam.classLoader);
            return;
        }
        if (!"com.android.systemui".equals(lpparam.packageName)
                && !"com.vivo.systemuiplugin".equals(lpparam.packageName)) {
            return;
        }
        tryHook(lpparam.classLoader);
        try {
            XposedHelpers.findAndHookMethod(
                    ClassLoader.class, "loadClass", String.class, boolean.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (hookedDetail && hookedCtrl && hookedTile) return;
                            String name = (String) param.args[0];
                            if (CLS_DETAIL.equals(name) || CLS_CTRL.equals(name) || CLS_TILE.equals(name)) {
                                Object res = param.getResult();
                                if (res instanceof Class<?>) {
                                    ClassLoader cl = ((Class<?>) res).getClassLoader();
                                    if (cl != null) tryHook(cl);
                                }
                            }
                        }
                    });
        } catch (Throwable ignored) {}
    }

    private static void hookSystemServer(ClassLoader cl) {
        try {
            Class<?> cls = XposedHelpers.findClassIfExists(
                    "com.android.server.policy.key.VivoFlashlightController", cl);
            if (cls == null) {
                XposedBridge.log(TAG + "hookSystemServer: class not found");
                return;
            }
            XposedBridge.log(TAG + "hookSystemServer: hooked VivoFlashlightController");
            XposedHelpers.findAndHookMethod(cls, "isFlashLightOn", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    loadConfigFromApp();
                    if (takeoverEnabled && powerBtnOff && isSteplessOn()) {
                        param.setResult(true);
                    }
                }
            });
            XposedHelpers.findAndHookMethod(cls, "setFlashLight", boolean.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    boolean enabled = (Boolean) param.args[0];
                    Context ctx = null;
                    try { ctx = (Context) XposedHelpers.getObjectField(param.thisObject, "mContext"); } catch (Throwable ignored) {}
                    loadConfigFromApp();
                    if (!takeoverEnabled) return;
                    if (!enabled) {
                        if (isSteplessOn() && powerBtnOff) {
                            moonActive = false;
                            lastPercent = 0f;
                            sendDirect(ctx, 0f, false, true);
                            syncStateToApp(ctx, true);
                            param.setResult(null);
                        }
                    } else {
                        moonActive = false;
                        lastPercent = savedOnPercent > 0.5f ? savedOnPercent : 35f;
                        sendDirect(ctx, lastPercent, false, false);
                        syncStateToApp(ctx, true);
                        param.setResult(null);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hookSystemServer err: " + t.getMessage());
        }
    }

    private static void hookSmartKey(ClassLoader cl) {
        try {
            Class<?> cm = XposedHelpers.findClassIfExists("android.hardware.camera2.CameraManager", cl);
            if (cm == null) return;
            XposedHelpers.findAndHookMethod(cm, "setTorchMode", String.class, boolean.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    boolean enabled = (Boolean) param.args[1];
                    Context ctx = null;
                    try { ctx = (Context) XposedHelpers.getObjectField(param.thisObject, "mContext"); } catch (Throwable ignored) {}
                    loadConfigFromApp();
                    if (!takeoverEnabled) return;
                    if (enabled && !isSteplessOn()) {
                        moonActive = false;
                        lastPercent = savedOnPercent > 0.5f ? savedOnPercent : 35f;
                        sendDirect(ctx, lastPercent, false, false);
                    } else {
                        moonActive = false;
                        lastPercent = 0f;
                        sendDirect(ctx, 0f, false, true);
                    }
                    syncStateToApp(ctx, true);
                    param.setResult(null);
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hookSmartKey err: " + t.getMessage());
        }
    }

    private static synchronized void tryHook(ClassLoader cl) {
        if (!hookedDetail) {
            Class<?> c = XposedHelpers.findClassIfExists(CLS_DETAIL, cl);
            if (c != null) { hookedDetail = true; hookDetailLayout(c); }
        }
        if (!hookedCtrl) {
            Class<?> c = XposedHelpers.findClassIfExists(CLS_CTRL, cl);
            if (c != null) { hookedCtrl = true; hookController(c); }
        }
        if (!hookedTile) {
            Class<?> c = XposedHelpers.findClassIfExists(CLS_TILE, cl);
            if (c != null) { hookedTile = true; hookTile(c); }
        }
    }

    private static void hookTile(Class<?> tileCls) {
        try {
            XposedHelpers.findAndHookMethod(tileCls, "getLongClickIntent", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    loadConfigFromApp();
                    if (takeoverEnabled) {
                        try { param.thisObject.getClass().getField("mForbid").setBoolean(param.thisObject, false); } catch (Throwable ignored) {}
                    }
                }
            });
        } catch (Throwable ignored) {}

        try {
            XposedHelpers.findAndHookMethod(tileCls, "handleClick", View.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        lastTileObj = param.thisObject;
                        Context ctx = (Context) XposedHelpers.getObjectField(param.thisObject, "mContext");
                        if (ctx == null) return;
                        loadConfigFromApp();
                        if (!takeoverEnabled) return;
                        if (isSteplessOn()) {
                            moonActive = false; lastPercent = 0f;
                            sendDirect(ctx, 0f, false, true);
                        } else {
                            moonActive = false;
                            lastPercent = savedOnPercent > 0.5f ? savedOnPercent : 35f;
                            sendDirect(ctx, lastPercent, false, false);
                        }
                        syncStateToApp(ctx, true);
                        param.setResult(null);
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}

        try {
            Class<?> stateCls = XposedHelpers.findClassIfExists(
                    "com.android.systemui.plugins.qs.QSTile$BooleanState", tileCls.getClassLoader());
            if (stateCls != null) {
                XposedHelpers.findAndHookMethod(tileCls, "handleUpdateState",
                        stateCls, Object.class, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                loadConfigFromApp();
                            }

                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                try {
                                    lastTileObj = param.thisObject;
                                    if (!takeoverEnabled) return;
                                    Object state = param.args[0];
                                    if (state == null) return;
                                    boolean on = isSteplessOn();
                                    state.getClass().getField("value").setBoolean(state, on);
                                    state.getClass().getField("state").setInt(state, on ? 2 : 1);
                                } catch (Throwable ignored) {}
                            }
                        });
            }
        } catch (Throwable ignored) {}
    }

    private static void hookController(Class<?> ctrlCls) {
        try {
            XposedHelpers.findAndHookMethod(ctrlCls, "supportFlashlightLevelAdjust", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    loadConfigFromApp();
                    if (takeoverEnabled) param.setResult(true);
                }
            });
        } catch (Throwable ignored) {}

        try {
            XposedHelpers.findAndHookMethod(ctrlCls, "isEnabled", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    loadConfigFromApp();
                    if (takeoverEnabled) param.setResult(isSteplessOn());
                }
            });
        } catch (Throwable ignored) {}

        try {
            XposedHelpers.findAndHookMethod(ctrlCls, "setFlashlight", boolean.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        boolean enabled = (Boolean) param.args[0];
                        Context ctx = (Context) XposedHelpers.getObjectField(param.thisObject, "mContext");
                        loadConfigFromApp();
                        if (!takeoverEnabled) return;
                        if (!enabled) {
                            moonActive = false;
                            lastPercent = 0f;
                            sendDirect(ctx, 0f, false, true);
                        } else {
                            moonActive = false;
                            lastPercent = savedOnPercent > 0.5f ? savedOnPercent : 35f;
                            sendDirect(ctx, lastPercent, false, false);
                        }
                        syncStateToApp(ctx, true);
                        param.setResult(null);
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
    }

    private static int dp(Context ctx, float v) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics());
    }

    private static float readSystemCornerRatio(Object detailRoot) {
        try {
            Object r = XposedHelpers.getObjectField(detailRoot, "mDetailRadius");
            if (r instanceof Integer) {
                int px = (Integer) r;
                if (px > 0) {
                    Context ctx = ((View) detailRoot).getContext();
                    float dpVal = px / ctx.getResources().getDisplayMetrics().density;
                    return Math.max(0.16f, Math.min(0.46f, dpVal / 85f));
                }
            }
        } catch (Throwable ignored) {}
        return 0.34f;
    }

    private static void captureTileOrigin(Object detailRoot) {
        try {
            Object fake = XposedHelpers.getObjectField(detailRoot, "mIvFakeIcon");
            if (fake instanceof View) {
                View fv = (View) fake;
                int[] loc = new int[2];
                fv.getLocationOnScreen(loc);
                if (fv.getWidth() > 0 && fv.getHeight() > 0 && (loc[0] != 0 || loc[1] != 0)) {
                    lastTileScreenX = loc[0] + fv.getWidth() * 0.5f;
                    lastTileScreenY = loc[1] + fv.getHeight() * 0.5f;
                    lastTileW = fv.getWidth();
                    lastTileH = fv.getHeight();
                    return;
                }
            }
        } catch (Throwable ignored) {}
        try {
            // Also try origin bounds stored on VivoQsTransitionLayout
            Object sx = XposedHelpers.getObjectField(detailRoot, "sOriginWidth");
            Object sy = XposedHelpers.getObjectField(detailRoot, "sOriginHeight");
            if (sx instanceof Integer && (Integer) sx > 0) lastTileW = (Integer) sx;
            if (sy instanceof Integer && (Integer) sy > 0) lastTileH = (Integer) sy;
        } catch (Throwable ignored) {}
    }

    private static float[] computeMorphDelta(Context ctx, View bar) {
        float bw = Math.max(1f, bar.getWidth() > 0 ? bar.getWidth() : dp(ctx, 114));
        float bh = Math.max(1f, bar.getHeight() > 0 ? bar.getHeight() : dp(ctx, 276));
        int[] bLoc = new int[2];
        bar.getLocationOnScreen(bLoc);
        float bcx = bLoc[0] + bw * 0.5f;
        float bcy = bLoc[1] + bh * 0.5f;

        float sw = ctx.getResources().getDisplayMetrics().widthPixels;
        float sh = ctx.getResources().getDisplayMetrics().heightPixels;
        float tcx = lastTileScreenX > 0f ? lastTileScreenX : sw * 0.5f;
        float tcy = lastTileScreenY > 0f ? lastTileScreenY : sh * 0.24f;
        float tw = lastTileW > 10f ? lastTileW : dp(ctx, 64);
        float th = lastTileH > 10f ? lastTileH : dp(ctx, 64);
        // Clamp scale ratios to look crisp and physical
        float sx = Math.max(0.32f, Math.min(0.85f, tw / bw));
        float sy = Math.max(0.18f, Math.min(0.65f, th / bh));
        return new float[]{tcx - bcx, tcy - bcy, sx, sy};
    }

    private static void playEnterAnim(final Context ctx) {
        final View ov = activeOverlay;
        final View bar = activeBar;
        final View row = activeRow;
        if (ov == null) return;
        final PathInterpolator easeOut = new PathInterpolator(0.20f, 0.90f, 0.25f, 1.0f);
        ov.animate().cancel();
        ov.setAlpha(0f);
        ov.animate().alpha(1f).setDuration(220).setInterpolator(easeOut).start();
        if (bar != null) {
            bar.animate().cancel();
            bar.setTranslationX(0f);
            bar.setTranslationY(dp(ctx, 18));
            bar.setScaleX(0.88f);
            bar.setScaleY(0.88f);
            bar.setAlpha(0f);
            bar.animate()
                    .translationY(0f).scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(280)
                    .setInterpolator(easeOut)
                    .start();
        }
        if (row != null) {
            row.animate().cancel();
            row.setTranslationY(dp(ctx, 32));
            row.setAlpha(0f);
            row.animate().setStartDelay(35).translationY(0f).alpha(1f).setDuration(260)
                    .setInterpolator(easeOut).start();
        }
    }

    private static void playExitAnim(Context ctx) {
        View ov = activeOverlay;
        View bar = activeBar;
        View row = activeRow;
        if (ov == null) return;
        PathInterpolator easeIn = new PathInterpolator(0.35f, 0.0f, 0.70f, 1.0f);
        ov.animate().cancel();
        ov.animate().alpha(0f).setDuration(180).setInterpolator(easeIn).start();
        if (bar != null) {
            bar.animate().cancel();
            bar.animate()
                    .translationY(dp(ctx, 14)).scaleX(0.90f).scaleY(0.90f).alpha(0f)
                    .setDuration(190)
                    .setInterpolator(easeIn)
                    .start();
        }
        if (row != null) {
            row.animate().cancel();
            row.animate().setStartDelay(0).translationY(dp(ctx, 20)).alpha(0f).setDuration(140)
                    .setInterpolator(easeIn).start();
        }
    }

    private static class OriginPillView extends View {
        interface OnChange { void onChanged(float percent, boolean finished); }

        private final Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final PorterDuffXfermode srcIn = new PorterDuffXfermode(PorterDuff.Mode.SRC_IN);
        private final RectF rect = new RectF();
        private float pct;
        private final float cornerRatio;
        private OnChange listener;
        private boolean hitMax = false;
        private boolean hitMin = false;

        OriginPillView(Context ctx, float initialPct, float cornerRatio) {
            super(ctx);
            disableNightInvert(this);
            setHapticFeedbackEnabled(true);
            this.pct = initialPct;
            this.cornerRatio = cornerRatio;
        }

        void setListener(OnChange l) { this.listener = l; }

        void setPercent(float p) {
            this.pct = Math.max(0f, Math.min(maxPercent(), p));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            float r = w * cornerRatio;
            rect.set(0, 0, w, h);

            int layer = c.saveLayer(rect, null);
            maskPaint.setColor(0xFF000000);
            c.drawRoundRect(rect, r, r, maskPaint);

            fillPaint.setXfermode(srcIn);
            float maxP = maxPercent();
            float fillH = (pct > 0.5f) ? h * Math.max(0f, Math.min(1f, pct / maxP)) : 0f;
            float splitY = h - fillH;

            // Draw non-overlapping top track and bottom white fill directly against the 100% alpha mask
            // (avoids SRC_IN double-multiplying white alpha by the track's alpha!)
            boolean night = isNightMode(getContext());
            if (splitY > 0f) {
                fillPaint.setColor(night ? 0x8C0E1B2B : 0x4DFFFFFF); // Dark vs Light frosted track
                c.drawRect(0, 0, w, splitY, fillPaint);
            }
            if (fillH > 0f) {
                fillPaint.setColor(0xF2FFFFFF); // TRUE 95% crisp white matching bottom active buttons!
                c.drawRect(0, splitY, w, h, fillPaint);
            }
            fillPaint.setXfermode(null);
            c.restoreToCount(layer);
        }

        private float yToPercent(float y) {
            float h = Math.max(1f, getHeight());
            float t = 1f - Math.max(0f, Math.min(1f, y / h));
            if (t < 0.04f) return 0f;
            return 1f + ((t - 0.04f) / 0.96f) * (maxPercent() - 1f);
        }

        private void applyRubberStretch(float y) {
            float h = Math.max(1f, getHeight());
            if (y < 0f) {
                float over = -y;
                float sy = 1f + Math.min(0.085f, over / (h * 6.5f));
                float sx = (float) (1.0 / Math.sqrt(sy));
                setPivotX(getWidth() * 0.5f);
                setPivotY(h);
                setScaleY(sy);
                setScaleX(sx);
            } else if (y > h) {
                float over = y - h;
                float sy = 1f + Math.min(0.085f, over / (h * 6.5f));
                float sx = (float) (1.0 / Math.sqrt(sy));
                setPivotX(getWidth() * 0.5f);
                setPivotY(0f);
                setScaleY(sy);
                setScaleX(sx);
            } else if (getScaleY() != 1f || getScaleX() != 1f) {
                setScaleY(1f);
                setScaleX(1f);
            }
        }

        private void springBack() {
            if (getScaleY() != 1f || getScaleX() != 1f) {
                animate().scaleX(1f).scaleY(1f).setDuration(260)
                        .setInterpolator(new OvershootInterpolator(1.6f)).start();
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int act = e.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                animate().cancel();
                hitMax = pct >= maxPercent() - 0.5f;
                hitMin = pct <= 0.5f;
            }
            if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_MOVE) {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                float y = e.getY();
                float p = yToPercent(y);
                float maxP = maxPercent();
                if (p >= maxP - 0.5f && !hitMax) {
                    hitMax = true;
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                } else if (p < maxP - 2f) {
                    hitMax = false;
                }
                if (p <= 0.5f && !hitMin) {
                    hitMin = true;
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                } else if (p > 2f) {
                    hitMin = false;
                }
                applyRubberStretch(y);
                pct = p;
                invalidate();
                if (listener != null) listener.onChanged(p, false);
                return true;
            }
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                springBack();
                if (listener != null) listener.onChanged(pct, true);
                return true;
            }
            return super.onTouchEvent(e);
        }
    }

    private static View makeSquareBtn(Context ctx, String iconText, String labelText,
                                      float cornerRatio, boolean active, final Runnable onClick) {
        LinearLayout col = new LinearLayout(ctx);
        disableNightInvert(col);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setClickable(true);
        col.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { onClick.run(); }
        });

        int size = dp(ctx, 56);
        boolean night = isNightMode(ctx);
        TextView icon = new TextView(ctx);
        disableNightInvert(icon);
        icon.setText(iconText);
        icon.setTextSize(13);
        icon.setGravity(Gravity.CENTER);
        icon.setTextColor(active ? 0xFF111318 : 0xFFFFFFFF);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(active ? 0xF2FFFFFF : (night ? 0x8C0E1B2B : 0x4DFFFFFF));
        bg.setCornerRadius(size * cornerRatio);
        icon.setBackground(bg);
        col.addView(icon, new LinearLayout.LayoutParams(size, size));

        TextView tv = new TextView(ctx);
        disableNightInvert(tv);
        tv.setText(labelText);
        tv.setTextSize(12);
        tv.setTextColor(0xE8FFFFFF);
        tv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = dp(ctx, 8);
        col.addView(tv, tLp);
        return col;
    }

    private static void syncStockHeader(final ImageView icon, TextView tvStatus) {
        final boolean on = isSteplessOn();
        if (tvStatus != null) {
            disableNightInvert(tvStatus);
            if (!on) tvStatus.setText("手电筒关");
            else if (moonActive) tvStatus.setText("手电筒 · 月光");
            else tvStatus.setText(String.format(Locale.US, "手电筒 %.0f%%", lastPercent));
        }
        if (icon != null) {
            disableNightInvert(icon);
            icon.clearColorFilter();
            icon.setImageAlpha(on ? 255 : 110);
            icon.setAlpha(on ? 1.0f : 0.43f);
            icon.post(new Runnable() {
                @Override public void run() {
                    boolean curOn = isSteplessOn();
                    icon.clearColorFilter();
                    icon.setImageAlpha(curOn ? 255 : 110);
                    icon.setAlpha(curOn ? 1.0f : 0.43f);
                }
            });
        }
    }

    private static void applyTakeoverVisibility(Object detailRoot) {
        try {
            Object flgcObj = XposedHelpers.getObjectField(detailRoot, "mFlgc");
            Object realObj = XposedHelpers.getObjectField(detailRoot, "mRealDetailView");
            Object coverObj = XposedHelpers.getObjectField(detailRoot, "mCoverContainer");
            int stockVis = takeoverEnabled ? View.INVISIBLE : View.VISIBLE;
            if (flgcObj instanceof View) ((View) flgcObj).setVisibility(stockVis);
            if (realObj instanceof View) ((View) realObj).setVisibility(stockVis);
            if (coverObj instanceof View) ((View) coverObj).setVisibility(stockVis);
            if (activeOverlay != null) activeOverlay.setVisibility(takeoverEnabled ? View.VISIBLE : View.GONE);
        } catch (Throwable ignored) {}
    }

    private static void hookDetailLayout(Class<?> detailCls) {
        // Keep header text accurate whenever stock tries to overwrite it!
        for (String mName : new String[]{"refreshFlashlightState", "updateFlashLightState"}) {
            try {
                XposedHelpers.findAndHookMethod(detailCls, mName, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        loadConfigFromApp();
                        applyTakeoverVisibility(param.thisObject);
                        if (takeoverEnabled) syncStockHeader(activeIcon, activeTv);
                    }
                });
            } catch (Throwable ignored) {}
        }

        // Smooth enter animation synced with stock panel show
        for (String mName : new String[]{"showWithAnim", "showWithAnimSimple"}) {
            try {
                XposedHelpers.findAndHookMethod(detailCls, mName, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            loadConfigFromApp();
                            applyTakeoverVisibility(param.thisObject);
                            if (!takeoverEnabled) return;
                            captureTileOrigin(param.thisObject);
                            if (activePill != null) {
                                activePill.setPercent(moonActive ? 3f : lastPercent);
                            }
                            if (activeRefresh != null) activeRefresh.run();
                            syncStockHeader(activeIcon, activeTv);
                            playEnterAnim(((View) param.thisObject).getContext());
                        } catch (Throwable ignored) {}
                    }
                });
            } catch (Throwable ignored) {}
        }

        // Smooth exit animation synced with stock panel hide
        try {
            XposedHelpers.findAndHookMethod(detailCls, "hideWithAnim", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (!takeoverEnabled) return;
                        captureTileOrigin(param.thisObject);
                        playExitAnim(((View) param.thisObject).getContext());
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}

        try {
            XposedHelpers.findAndHookMethod(detailCls, "onFinishInflate", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        final ViewGroup root = (ViewGroup) param.thisObject;
                        final Context ctx = root.getContext();
                        loadConfigFromApp();

                        Object flgcObj = XposedHelpers.getObjectField(root, "mFlgc");
                        if (!(flgcObj instanceof View)) return;
                        final View flgc = (View) flgcObj;
                        Object realObj = XposedHelpers.getObjectField(root, "mRealDetailView");
                        Object coverObj = XposedHelpers.getObjectField(root, "mCoverContainer");

                        Object icObj = XposedHelpers.getObjectField(root, "mIvFlashlightIcon");
                        final ImageView stockIcon = (icObj instanceof ImageView) ? (ImageView) icObj : null;
                        Object tvObj = XposedHelpers.getObjectField(root, "mTvFlashlightSattus");
                        final TextView stockTv = (tvObj instanceof TextView) ? (TextView) tvObj : null;

                        activeIcon = stockIcon;
                        activeTv = stockTv;

                        final float cornerRatio = readSystemCornerRatio(root);

                        final RelativeLayout overlay = new RelativeLayout(ctx);
                        overlay.setTag("torch_stepless_full");
                        overlay.setClipChildren(false);
                        overlay.setClipToPadding(false);
                        overlay.setVisibility(takeoverEnabled ? View.VISIBLE : View.GONE);
                        disableNightInvert(overlay);

                        final OriginPillView bar = new OriginPillView(ctx, moonActive ? 3f : lastPercent, cornerRatio);
                        RelativeLayout.LayoutParams barLp = new RelativeLayout.LayoutParams(dp(ctx, 114), dp(ctx, 276));
                        barLp.addRule(RelativeLayout.CENTER_IN_PARENT);
                        overlay.addView(bar, barLp);

                        final LinearLayout bottomRow = new LinearLayout(ctx);
                        disableNightInvert(bottomRow);
                        bottomRow.setOrientation(LinearLayout.HORIZONTAL);
                        bottomRow.setGravity(Gravity.CENTER);
                        bottomRow.setPadding(dp(ctx, 18), 0, dp(ctx, 18), 0);
                        RelativeLayout.LayoutParams rowLp = new RelativeLayout.LayoutParams(
                                RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.WRAP_CONTENT);
                        rowLp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
                        rowLp.bottomMargin = dp(ctx, 56);
                        overlay.addView(bottomRow, rowLp);

                        activeOverlay = overlay;
                        activeBar = bar;
                        activePill = bar;
                        activeRow = bottomRow;

                        final Runnable[] refresh = new Runnable[1];
                        refresh[0] = new Runnable() {
                            @Override
                            public void run() {
                                syncStockHeader(stockIcon, stockTv);
                                bottomRow.removeAllViews();
                                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);

                                bottomRow.addView(makeSquareBtn(ctx, "月", "月光档", cornerRatio, moonActive, new Runnable() {
                                    @Override public void run() {
                                        moonActive = !moonActive;
                                        if (moonActive) {
                                            if (moonLedMode == 4) moonLedIdx = (moonLedIdx + 1) % 4;
                                            lastPercent = 0f;
                                            bar.setPercent(3f);
                                            sendDirect(ctx, 0f, true, false);
                                        } else {
                                            bar.setPercent(0f);
                                            sendDirect(ctx, 0f, false, true);
                                        }
                                        syncStateToApp(ctx, true);
                                        refresh[0].run();
                                    }
                                }), lp);

                                bottomRow.addView(makeSquareBtn(ctx, unlockBoost ? "147%" : "100%", "解锁高亮", cornerRatio, unlockBoost, new Runnable() {
                                    @Override public void run() {
                                        unlockBoost = !unlockBoost;
                                        if (!unlockBoost && lastPercent > 100f) lastPercent = 100f;
                                        bar.setPercent(moonActive ? 3f : lastPercent);
                                        syncStateToApp(ctx, true);
                                        // Only re-send if we actually clamped >100% down to 100%; 1..100% stays rock solid!
                                        if (isSteplessOn()) sendDirect(ctx, lastPercent, moonActive, false);
                                        refresh[0].run();
                                    }
                                }), lp);

                                bottomRow.addView(makeSquareBtn(ctx, useGamma ? "γ2.2" : "线性", "体感曲线", cornerRatio, useGamma, new Runnable() {
                                    @Override public void run() {
                                        useGamma = !useGamma;
                                        syncStateToApp(ctx, true);
                                        if (isSteplessOn()) sendDirect(ctx, lastPercent, moonActive, false);
                                        refresh[0].run();
                                    }
                                }), lp);

                                bottomRow.addView(makeSquareBtn(ctx, curFreq() + "Hz", "PWM频率", cornerRatio, true, new Runnable() {
                                    @Override public void run() {
                                        freqIdx = (freqIdx + 1) % FREQS.length;
                                        syncStateToApp(ctx, true);
                                        if (isSteplessOn()) sendDirect(ctx, lastPercent, moonActive, false);
                                        refresh[0].run();
                                    }
                                }), lp);
                            }
                        };
                        activeRefresh = refresh[0];
                        applyTakeoverVisibility(root);
                        refresh[0].run();

                        if (stockIcon != null) {
                            stockIcon.setClickable(true);
                            stockIcon.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    if (!takeoverEnabled) return;
                                    if (isSteplessOn()) {
                                        moonActive = false; lastPercent = 0f;
                                        bar.setPercent(0f);
                                        sendDirect(ctx, 0f, false, true);
                                    } else {
                                        moonActive = false;
                                        lastPercent = savedOnPercent > 0.5f ? savedOnPercent : 35f;
                                        bar.setPercent(lastPercent);
                                        sendDirect(ctx, lastPercent, false, false);
                                    }
                                    syncStateToApp(ctx, true);
                                    refresh[0].run();
                                }
                            });
                        }

                        bar.setListener(new OriginPillView.OnChange() {
                            @Override
                            public void onChanged(float p, boolean finished) {
                                moonActive = false;
                                lastPercent = p;
                                if (p <= 0f) {
                                    sendDirect(ctx, 0f, false, true);
                                } else {
                                    savedOnPercent = p;
                                    sendDirect(ctx, p, false, false);
                                }
                                if (finished) syncStateToApp(ctx, true);
                                refresh[0].run();
                            }
                        });

                        flgc.post(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    if (overlay.getParent() != null) return;
                                    ViewGroup target = null;
                                    View cur = root;
                                    int sw = ctx.getResources().getDisplayMetrics().widthPixels;
                                    while (cur.getParent() instanceof ViewGroup) {
                                        ViewGroup p = (ViewGroup) cur.getParent();
                                        if ((p instanceof FrameLayout || p instanceof RelativeLayout)
                                                && p.getWidth() >= sw - 20) {
                                            target = p;
                                            break;
                                        }
                                        cur = p;
                                    }
                                    if (target == null) return;
                                    View old = target.findViewWithTag("torch_stepless_full");
                                    if (old != null) target.removeView(old);

                                    target.addView(overlay, new ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                                    overlay.bringToFront();
                                    syncStockHeader(stockIcon, stockTv);

                                    final ViewGroup finalTarget = target;
                                    flgc.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                                        @Override public void onViewAttachedToWindow(View v) {}
                                        @Override public void onViewDetachedFromWindow(View v) {
                                            finalTarget.removeView(overlay);
                                        }
                                    });
                                } catch (Throwable t) {
                                    XposedBridge.log(TAG + "overlay mount err: " + t.getMessage());
                                }
                            }
                        });
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "inject err: " + t.getMessage());
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hookDetailLayout err: " + t.getMessage());
        }
    }
}

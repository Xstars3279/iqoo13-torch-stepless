package com.iqoo.torchstepless;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class TorchController {

    public interface Listener {
        void onStateChanged();
    }

    private static final String PREFS = "torch_prefs";
    private static final String DAEMON_PATH = "/data/local/tmp/torchd";
    public static final String CFG_FILE = "/data/local/tmp/torch_cfg";

    // Verified static base codes for 4-ch symmetric mode (switch_2 symmetry-en)
    private static final int[] CODES_MAIN  = {7, 8, 13, 18, 23, 28, 33, 38, 43, 48, 53};
    private static final int[] CODES_BOOST = {53, 58, 63, 68, 73, 78};

    // Normalized value (in percentage-like units):
    //   Moonlight segment: [0, 1)      (single LED [10,0,0,0] <-> [7,7,7,7], only when unlockLow = true)
    //   Main segment:      [1, 100]    ([7,7,7,7] <-> [53,53,53,53])
    //   Boost segment:     (100, 147]  ([53,53,53,53] <-> [78,78,78,78], only when unlockBoost = true)
    public static final float PCT_MOON_MIN = 0.0f;
    public static final float PCT_MAIN_MIN = 1.0f;
    public static final float PCT_MAIN_MAX = 100.0f;
    public static final float PCT_BOOST_MAX = 147.0f;

    private static TorchController instance;

    public static synchronized TorchController get(Context ctx) {
        if (instance == null) {
            instance = new TorchController(ctx.getApplicationContext());
        }
        return instance;
    }

    private final Context appCtx;
    private final SharedPreferences prefs;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<>();

    private Process proc;
    private BufferedWriter stdin;
    private volatile boolean daemonReady = false;
    private volatile boolean starting = false;
    private volatile boolean yieldedToSystem = false;
    private String lastSentCmd = "";

    public boolean isOn = false;
    public float percent = 35.0f;      // 0..147
    public boolean usePwm = true;
    public boolean useGamma = true;
    public boolean unlockLow = false;
    public boolean unlockBoost = false;
    public int pwmFreq = 150;          // 100 | 150 | 200
    public String statusText = "连接中...";
    public String detailText = "已关闭";
    public boolean isPwmActive = false;

    private String torchCameraId = null;

    private TorchController(Context ctx) {
        this.appCtx = ctx;
        this.prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        percent = prefs.getFloat("percent", 35.0f);
        usePwm = prefs.getBoolean("usePwm", true);
        useGamma = prefs.getBoolean("useGamma", true);
        unlockLow = prefs.getBoolean("unlockLow", false);
        unlockBoost = prefs.getBoolean("unlockBoost", false);
        pwmFreq = prefs.getInt("pwmFreq", 150);
        if (pwmFreq != 100 && pwmFreq != 150 && pwmFreq != 200) pwmFreq = 150;
        clampPercent();

        registerTorchCallback();
        ensureDaemon();
    }

    private void clampPercent() {
        float min = unlockLow ? PCT_MOON_MIN : PCT_MAIN_MIN;
        float max = unlockBoost ? PCT_BOOST_MAX : PCT_MAIN_MAX;
        if (percent < min) percent = min;
        if (percent > max) percent = max;
    }

    public void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void notifyListeners() {
        ui.post(new Runnable() {
            @Override
            public void run() {
                for (Listener l : new ArrayList<>(listeners)) {
                    l.onStateChanged();
                }
            }
        });
    }

    private void savePrefs() {
        prefs.edit()
                .putFloat("percent", percent)
                .putBoolean("usePwm", usePwm)
                .putBoolean("useGamma", useGamma)
                .putBoolean("unlockLow", unlockLow)
                .putBoolean("unlockBoost", unlockBoost)
                .putInt("pwmFreq", pwmFreq)
                .apply();
        writeSharedCfg();
    }

    public void writeSharedCfg() {
        final int f = pwmFreq;
        final int g = useGamma ? 1 : 0;
        final int b = unlockBoost ? 1 : 0;
        final int on = isOn ? 1 : 0;
        final float p = percent;
        final int m = (unlockLow && percent < PCT_MAIN_MIN && isOn) ? 1 : 0;
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    FileOutputStream fos = new FileOutputStream(CFG_FILE);
                    fos.write(String.format(Locale.US, "%d %d %d %d %.2f %d\n", f, g, b, on, p, m).getBytes());
                    fos.close();
                    new File(CFG_FILE).setReadable(true, false);
                } catch (Throwable ignored) {}
            }
        });
    }

    private void registerTorchCallback() {
        try {
            CameraManager cm = (CameraManager) appCtx.getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) return;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics cc = cm.getCameraCharacteristics(id);
                Boolean flash = cc.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                Integer lens = cc.get(CameraCharacteristics.LENS_FACING);
                if (Boolean.TRUE.equals(flash) && lens != null && lens == CameraCharacteristics.LENS_FACING_BACK) {
                    torchCameraId = id;
                    break;
                }
            }
            cm.registerTorchCallback(new CameraManager.TorchCallback() {
                @Override
                public void onTorchModeChanged(String cameraId, boolean enabled) {
                    if (torchCameraId != null && !torchCameraId.equals(cameraId)) return;
                    if (enabled && isOn) {
                        yieldedToSystem = true;
                        isOn = false;
                        isPwmActive = false;
                        statusText = "已让出给系统";
                        detailText = "检测到外部手电筒开启，已停止 PWM 控制";
                        sendCmd("OFF");
                        notifyListeners();
                    }
                }

                @Override
                public void onTorchModeUnavailable(String cameraId) {
                    if (torchCameraId != null && !torchCameraId.equals(cameraId)) return;
                    if (isOn) {
                        yieldedToSystem = true;
                        isOn = false;
                        isPwmActive = false;
                        statusText = "已让出给相机";
                        detailText = "检测到相机占用闪光灯，已停止控制";
                        sendCmd("OFF");
                        notifyListeners();
                    }
                }
            }, ui);
        } catch (Exception ignored) {
        }
    }

    public boolean isDaemonReady() { return daemonReady; }
    public boolean isYielded() { return yieldedToSystem; }

    public synchronized void ensureDaemon() {
        if (daemonReady || starting) return;
        starting = true;
        statusText = "连接中...";
        notifyListeners();

        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    File bin = new File(appCtx.getFilesDir(), "torchd");
                    InputStream in = appCtx.getAssets().open("torchd");
                    FileOutputStream out = new FileOutputStream(bin);
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    in.close();
                    out.close();

                    String cmd = "cp '" + bin.getAbsolutePath() + "' " + DAEMON_PATH
                            + " && chmod 755 " + DAEMON_PATH
                            + " && exec " + DAEMON_PATH;
                    ProcessBuilder pb = new ProcessBuilder("su", "-c", cmd);
                    pb.redirectErrorStream(true);
                    proc = pb.start();
                    stdin = new BufferedWriter(new OutputStreamWriter(proc.getOutputStream()));
                    BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream()));
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.contains("READY")) {
                            daemonReady = true;
                            starting = false;
                            statusText = isOn ? "已开启" : "已就绪 · 关灯";
                            lastSentCmd = "";
                            applyCurrent();
                            notifyListeners();
                            return;
                        }
                    }
                    starting = false;
                    statusText = "Root 未授权";
                    notifyListeners();
                } catch (Exception e) {
                    starting = false;
                    statusText = "启动失败";
                    detailText = String.valueOf(e.getMessage());
                    notifyListeners();
                }
            }
        });
    }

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

    public void setPower(boolean on) {
        yieldedToSystem = false;
        isOn = on;
        savePrefs();
        if (on && !daemonReady) ensureDaemon();
        applyCurrent();
        writeSharedCfg();
        notifyListeners();
    }

    public void togglePower() { setPower(!isOn); }

    public void setPwmFreqSilent(int f) {
        if (f == 100 || f == 150 || f == 200) pwmFreq = f;
        savePrefs();
        notifyListeners();
    }

    public void setUseGammaSilent(boolean v) {
        useGamma = v;
        savePrefs();
        notifyListeners();
    }

    public void setUnlockBoostSilent(boolean v) {
        unlockBoost = v;
        if (!v && percent > PCT_MAIN_MAX) percent = PCT_MAIN_MAX;
        savePrefs();
        notifyListeners();
    }

    public void syncFromHook(boolean on, float p, boolean moon) {
        yieldedToSystem = false;
        isOn = on;
        if (moon) {
            unlockLow = true;
            percent = 0.5f;
        } else if (p > 0f) {
            if (p > PCT_MAIN_MAX) unlockBoost = true;
            percent = Math.max(PCT_MAIN_MIN, Math.min(PCT_BOOST_MAX, p));
        }
        prefs.edit()
                .putFloat("percent", percent)
                .putBoolean("useGamma", useGamma)
                .putBoolean("unlockLow", unlockLow)
                .putBoolean("unlockBoost", unlockBoost)
                .putInt("pwmFreq", pwmFreq)
                .apply();
        writeSharedCfg();
        // Update status strings without interrupting torchd UDP stream needlessly
        if (!isOn) {
            isPwmActive = false;
            statusText = daemonReady ? "已就绪 · 关灯" : statusText;
            detailText = "已关闭 · 点击按钮或拖动滑块点亮";
        } else if (moon) {
            isPwmActive = false;
            statusText = "月光 · DC";
            detailText = "月光档纯直流 DC · [15,0,0,0]（单灯最低 · 约 90 lux）";
        } else {
            statusText = daemonReady ? String.format(Locale.US, "同步 · %.0f%%", percent) : statusText;
            detailText = String.format(Locale.US, "控制中心同步 · %.0f%% · %dHz", percent, pwmFreq);
        }
        notifyListeners();
    }

    public void setPercent(float p, boolean autoTurnOn) {
        percent = p;
        clampPercent();
        if (autoTurnOn && !isOn) {
            yieldedToSystem = false;
            isOn = true;
        }
        savePrefs();
        if (isOn && !daemonReady) ensureDaemon();
        applyCurrent();
        notifyListeners();
    }

    public void setPresetPercent(float p) {
        yieldedToSystem = false;
        isOn = true;
        percent = p;
        clampPercent();
        savePrefs();
        if (!daemonReady) ensureDaemon();
        applyCurrent();
        notifyListeners();
    }

    public void setPresetCode(int code) {
        if (code == 7) { setPresetPercent(1.0f); return; }
        if (code == 17) { setPresetPercent(22.0f); return; }
        if (code == 32) { setPresetPercent(54.0f); return; }
        if (code == 45) { setPresetPercent(82.0f); return; }
        if (code == 55) { setPresetPercent(100.0f); return; }
    }

    public void setUsePwm(boolean v) {
        usePwm = v; savePrefs(); applyCurrent(); notifyListeners();
    }

    public void setUseGamma(boolean v) {
        useGamma = v; savePrefs(); applyCurrent(); notifyListeners();
    }

    public void setPwmFreq(int f) {
        pwmFreq = f; savePrefs(); applyCurrent(); notifyListeners();
    }

    public void setUnlockLow(boolean v) {
        unlockLow = v;
        if (!v && percent < PCT_MAIN_MIN) percent = PCT_MAIN_MIN;
        savePrefs();
        applyCurrent();
        notifyListeners();
    }

    public void setUnlockBoost(boolean v) {
        unlockBoost = v;
        if (!v && percent > PCT_MAIN_MAX) percent = PCT_MAIN_MAX;
        savePrefs();
        applyCurrent();
        notifyListeners();
    }

    /** Direct pure-DC experimental control of individual torch_0..3 LEDs. */
    public void applyDirectDc(int c0, int c1, int c2, int c3) {
        yieldedToSystem = false;
        boolean anyOn = (c0 > 0 || c1 > 0 || c2 > 0 || c3 > 0);
        isOn = anyOn;
        isPwmActive = false;
        if (!daemonReady) ensureDaemon();
        if (!anyOn) {
            statusText = daemonReady ? "实验 · 全灭" : statusText;
            detailText = "纯直流 DC · [0,0,0,0]";
            sendCmd("OFF");
        } else {
            statusText = "实验 · DC";
            detailText = String.format(Locale.US, "纯直流 DC · [%d,%d,%d,%d]", c0, c1, c2, c3);
            sendCmd(String.format(Locale.US, "SET4 1 %d %d %d %d %d %d %d %d 0 %d",
                    c0, c1, c2, c3, c0, c1, c2, c3, pwmFreq));
        }
        notifyListeners();
    }

    private static int diffCount(int[] a, int[] b) {
        int c = 0;
        for (int i = 0; i < 4; i++) if (a[i] != b[i]) c++;
        return c;
    }

    private void applyStepArray(int[][] steps, double norm, String segName) {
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

        int nd = diffCount(lo, hi);
        if (nd == 0) {
            isPwmActive = false;
            detailText = String.format(Locale.US, "%s纯直流 DC · [%d,%d,%d,%d]（零频闪）",
                    segName, lo[0], lo[1], lo[2], lo[3]);
            if (daemonReady) statusText = "DC · " + lo[0] + "/" + lo[3];
        } else {
            isPwmActive = true;
            detailText = String.format(Locale.US, "%sPWM %dHz · 仅切%d路 · 占空比 %d%%",
                    segName, pwmFreq, nd, duty);
            if (daemonReady) statusText = "PWM · " + pwmFreq + "Hz";
        }

        sendCmd(String.format(Locale.US, "SET4 1 %d %d %d %d %d %d %d %d %d %d",
                lo[0], lo[1], lo[2], lo[3], hi[0], hi[1], hi[2], hi[3], duty, pwmFreq));
    }

    private void applyCurrent() {
        if (!isOn) {
            isPwmActive = false;
            if (daemonReady && !yieldedToSystem) statusText = "已就绪 · 关灯";
            if (!yieldedToSystem) detailText = "已关闭 · 点击按钮或拖动滑块点亮";
            sendCmd("OFF");
            return;
        }

        if (percent < PCT_MAIN_MIN && unlockLow) {
            // Ultra-low moonlight segment: verified latched single LED [15,0,0,0] (~90 lux)
            isPwmActive = false;
            detailText = "月光档纯直流 DC · [15,0,0,0]（单灯最低 · 约 90 lux）";
            if (daemonReady) statusText = "月光 · DC";
            sendCmd(String.format(Locale.US, "SET4 1 15 0 0 0 15 0 0 0 0 %d", pwmFreq));
            return;
        }

        if (percent > PCT_MAIN_MAX && unlockBoost) {
            double norm = (percent - PCT_MAIN_MAX) / (PCT_BOOST_MAX - PCT_MAIN_MAX);
            norm = Math.max(0.0, Math.min(1.0, norm));
            applyStepArray(buildHalfSteps(CODES_BOOST), norm, "高亮超频 ");
            return;
        }

        double norm = (percent - PCT_MAIN_MIN) / (PCT_MAIN_MAX - PCT_MAIN_MIN);
        norm = Math.max(0.0, Math.min(1.0, norm));
        applyStepArray(buildHalfSteps(CODES_NORMAL_SAFE), norm, "");
    }

    private static final int[] CODES_NORMAL_SAFE = CODES_MAIN;

    private void sendCmd(final String cmd) {
        if (cmd.equals(lastSentCmd)) return;
        lastSentCmd = cmd;
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (stdin != null && daemonReady) {
                        stdin.write(cmd);
                        stdin.write("\n");
                        stdin.flush();
                    }
                } catch (Exception ignored) {
                    daemonReady = false;
                }
            }
        });
    }
}

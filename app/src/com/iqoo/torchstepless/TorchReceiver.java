package com.iqoo.torchstepless;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

/**
 * Receives final-state & config-sync broadcasts from the SystemUI LSPosed hook.
 * Uses strictly increasing timestamps to discard stale queued broadcasts (prevents UI jumping).
 */
public class TorchReceiver extends BroadcastReceiver {
    public static final String ACTION_SET = "com.iqoo.torchstepless.ACTION_SET";
    public static final String ACTION_OFF = "com.iqoo.torchstepless.ACTION_OFF";
    public static final String ACTION_SYNC = "com.iqoo.torchstepless.ACTION_SYNC";

    private static volatile long lastTs = 0L;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        long ts = intent.getLongExtra("ts", 0L);
        if (ts > 0L) {
            if (ts <= lastTs) return; // drop stale queued broadcast!
            lastTs = ts;
        }
        final PendingResult pr = goAsync();
        TorchController ctrl = TorchController.get(context);
        ctrl.ensureDaemon();
        String act = intent.getAction();
        if (ACTION_SYNC.equals(act)) {
            if (intent.hasExtra("freq")) ctrl.setPwmFreqSilent(intent.getIntExtra("freq", ctrl.pwmFreq));
            if (intent.hasExtra("gamma")) ctrl.setUseGammaSilent(intent.getBooleanExtra("gamma", ctrl.useGamma));
            if (intent.hasExtra("boost")) ctrl.setUnlockBoostSilent(intent.getBooleanExtra("boost", ctrl.unlockBoost));
            if (intent.hasExtra("on")) {
                boolean on = intent.getBooleanExtra("on", ctrl.isOn);
                float p = intent.getFloatExtra("percent", ctrl.percent);
                boolean moon = intent.getBooleanExtra("moon", false);
                ctrl.syncFromHook(on, p, moon);
            }
        } else if (ACTION_OFF.equals(act)) {
            ctrl.setPower(false);
        } else if (ACTION_SET.equals(act)) {
            float p = intent.getFloatExtra("percent", ctrl.percent);
            boolean on = intent.getBooleanExtra("on", true);
            boolean moon = intent.getBooleanExtra("moon", false);
            if (!on) {
                ctrl.setPower(false);
            } else if (moon) {
                ctrl.unlockLow = true;
                ctrl.setPercent(0.5f, true);
            } else {
                if (p > TorchController.PCT_MAIN_MAX) ctrl.unlockBoost = true;
                ctrl.setPercent(p, true);
            }
        }
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() {
                try { pr.finish(); } catch (Throwable ignored) {}
            }
        }, 250);
    }
}

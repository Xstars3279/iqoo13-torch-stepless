package com.iqoo.torchstepless;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Material 3 Expressive welcome & environment check screen:
 *   - Crisp torch vector emblem + concise onboarding copy
 *   - Grouped rounded status cards for Root & LSPosed activation (self-hooked)
 *   - One-tap "重启系统界面" tonal pill + "进入无级手电" filled pill
 */
public class SetupActivity extends Activity {

    private M3Theme theme;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private TextView tvRootStatus, tvRootSub, tvXposedStatus, tvXposedSub;
    private ImageView ivRoot, ivXposed;
    private FrameLayout badgeRoot, badgeXposed;

    /** Self-hooked by TorchHook when LSPosed module is active in this app. */
    public static boolean isModuleActive() {
        return false;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = M3Theme.of(this);
        Window w = getWindow();
        w.setStatusBarColor(theme.bg);
        w.setNavigationBarColor(theme.bg);
        if (!theme.isDark) {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }

        boolean forceShow = getIntent().getBooleanExtra("force", false);
        if (!forceShow && isModuleActive()
                && getSharedPreferences("torch_prefs", MODE_PRIVATE).getBoolean("setupDone", false)) {
            startActivity(new Intent(this, MainActivity.class));
            finish();
            return;
        }

        setContentView(buildUi());
        runChecks();
    }

    private float dpf(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private int dp(float v) { return Math.round(dpf(v)); }

    private GradientDrawable rRect(int color, float topR, float botR) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        float t = dpf(topR), b = dpf(botR);
        d.setCornerRadii(new float[]{t, t, t, t, b, b, b, b});
        return d;
    }

    private GradientDrawable pill(int color) { return rRect(color, 999f, 999f); }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(theme.bg);
        scroll.setFillViewport(true);

        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(48), dp(20), dp(30));
        scroll.addView(root);
        scroll.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                root.setPadding(dp(20), dp(28) + insets.getSystemWindowInsetTop(),
                        dp(20), dp(24) + insets.getSystemWindowInsetBottom());
                return insets;
            }
        });

        // Hero vector emblem
        FrameLayout emblem = new FrameLayout(this);
        emblem.setBackground(rRect(theme.primaryContainer, 24, 24));
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(Icons.make(Icons.TORCH, theme.onPrimaryContainer));
        emblem.addView(iv, new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER));
        root.addView(emblem, new LinearLayout.LayoutParams(dp(68), dp(68)));

        TextView title = new TextView(this);
        title.setText("无级手电");
        title.setTextColor(theme.onSurface);
        title.setTextSize(32);
        title.setTypeface(null, Typeface.BOLD);
        title.setLetterSpacing(-0.02f);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = dp(20);
        root.addView(title, tLp);

        TextView sub = new TextView(this);
        sub.setText("iQOO 13 原生控制中心无级调光。\n纯用户态实现，随时可停用并恢复原样。");
        sub.setTextColor(theme.onSurfaceMuted);
        sub.setTextSize(14);
        sub.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(8);
        sLp.bottomMargin = dp(28);
        root.addView(sub, sLp);

        // Section label
        TextView sec = new TextView(this);
        sec.setText("环境检查");
        sec.setTextColor(theme.primary);
        sec.setTextSize(13);
        sec.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        scLp.leftMargin = dp(8);
        scLp.bottomMargin = dp(8);
        root.addView(sec, scLp);

        // Grouped card 1: Root
        View[] rOut = new View[4];
        root.addView(statusCard("Root 权限", "用于驱动 /data/local/tmp/torchd 底层引擎", 22, 6, rOut));
        badgeRoot = (FrameLayout) rOut[0];
        ivRoot = (ImageView) rOut[1];
        tvRootStatus = (TextView) rOut[2];
        tvRootSub = (TextView) rOut[3];

        View gap = new View(this);
        root.addView(gap, new LinearLayout.LayoutParams(1, dp(2.5f)));

        // Grouped card 2: LSPosed
        View[] xOut = new View[4];
        root.addView(statusCard("LSPosed 模块", "启用后勾选「系统界面」「系统框架」「快捷启动」「无级手电」", 6, 22, xOut));
        badgeXposed = (FrameLayout) xOut[0];
        ivXposed = (ImageView) xOut[1];
        tvXposedStatus = (TextView) xOut[2];
        tvXposedSub = (TextView) xOut[3];

        // Re-check link button
        Button btnRecheck = new Button(this);
        btnRecheck.setAllCaps(false);
        btnRecheck.setStateListAnimator(null);
        btnRecheck.setText("重新检测");
        btnRecheck.setTextColor(theme.primary);
        btnRecheck.setTextSize(14);
        btnRecheck.setBackground(pill(theme.surface));
        LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
        rcLp.topMargin = dp(14);
        btnRecheck.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { runChecks(); }
        });
        root.addView(btnRecheck, rcLp);

        View spacer = new View(this);
        root.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1f));

        // Bottom actions
        Button btnRestart = new Button(this);
        btnRestart.setAllCaps(false);
        btnRestart.setStateListAnimator(null);
        btnRestart.setText("重启系统界面 (SystemUI)");
        btnRestart.setTextColor(theme.onPrimaryContainer);
        btnRestart.setTextSize(15);
        btnRestart.setTypeface(null, Typeface.BOLD);
        btnRestart.setBackground(pill(theme.primaryContainer));
        LinearLayout.LayoutParams rsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        rsLp.topMargin = dp(24);
        btnRestart.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { restartSystemUi(); }
        });
        root.addView(btnRestart, rsLp);

        Button btnEnter = new Button(this);
        btnEnter.setAllCaps(false);
        btnEnter.setStateListAnimator(null);
        btnEnter.setText("进入无级手电");
        btnEnter.setTextColor(theme.onPrimary);
        btnEnter.setTextSize(16);
        btnEnter.setTypeface(null, Typeface.BOLD);
        btnEnter.setBackground(pill(theme.primary));
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(54));
        eLp.topMargin = dp(10);
        btnEnter.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                getSharedPreferences("torch_prefs", MODE_PRIVATE).edit().putBoolean("setupDone", true).apply();
                startActivity(new Intent(SetupActivity.this, MainActivity.class));
                finish();
            }
        });
        root.addView(btnEnter, eLp);

        return scroll;
    }

    private View statusCard(String title, String sub, float topR, float botR, View[] out) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(16), dp(16), dp(16));
        row.setBackground(rRect(theme.surface, topR, botR));

        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(pill(theme.surfaceHigh));
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(Icons.make(Icons.REFRESH, theme.onSurfaceMuted));
        badge.addView(icon, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        row.addView(badge, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(theme.onSurface);
        tvTitle.setTextSize(15);
        tvTitle.setTypeface(null, Typeface.BOLD);
        col.addView(tvTitle);
        TextView tvSub = new TextView(this);
        tvSub.setText(sub);
        tvSub.setTextColor(theme.onSurfaceMuted);
        tvSub.setTextSize(12);
        col.addView(tvSub);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cLp.leftMargin = dp(14);
        cLp.rightMargin = dp(8);
        row.addView(col, cLp);

        TextView status = new TextView(this);
        status.setText("检测中");
        status.setTextSize(12);
        status.setTextColor(theme.onSurfaceMuted);
        row.addView(status);

        out[0] = badge; out[1] = icon; out[2] = status; out[3] = tvSub;
        return row;
    }

    private void applyCheckUi(FrameLayout badge, ImageView iv, TextView status, TextView sub,
                              boolean ok, String label, String desc) {
        badge.setBackground(pill(ok ? theme.okContainer : theme.boostContainer));
        iv.setImageDrawable(Icons.make(ok ? Icons.CHECK : Icons.WARN, ok ? theme.ok : theme.boost));
        status.setText(label);
        status.setTextColor(ok ? theme.ok : theme.boost);
        status.setTypeface(null, Typeface.BOLD);
        sub.setText(desc);
    }

    private void runChecks() {
        boolean xp = isModuleActive();
        applyCheckUi(badgeXposed, ivXposed, tvXposedStatus, tvXposedSub, xp,
                xp ? "已激活" : "未激活",
                xp ? "已成功挂载，更新模块后请重启系统界面" : "请在 LSPosed 启用并勾选「系统界面」与「无级手电」");

        io.execute(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                try { ok = new ProcessBuilder("su", "-c", "id").start().waitFor() == 0; } catch (Throwable ignored) {}
                final boolean res = ok;
                ui.post(new Runnable() {
                    @Override public void run() {
                        applyCheckUi(badgeRoot, ivRoot, tvRootStatus, tvRootSub, res,
                                res ? "已授权" : "未授权",
                                res ? "Root 正常，torchd 引擎可随时启动" : "请在 Root 管理器中授予本应用权限");
                        if (res) TorchController.get(SetupActivity.this).ensureDaemon();
                    }
                });
            }
        });
    }

    private void restartSystemUi() {
        Toast.makeText(this, "正在重启系统界面...", Toast.LENGTH_SHORT).show();
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    int code = new ProcessBuilder("su", "-c", "killall com.android.systemui").start().waitFor();
                    if (code != 0) {
                        ui.post(new Runnable() {
                            @Override public void run() {
                                Toast.makeText(SetupActivity.this, "需要 Root 权限", Toast.LENGTH_SHORT).show();
                            }
                        });
                    }
                } catch (final Throwable t) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            Toast.makeText(SetupActivity.this, "失败: " + t.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        });
    }
}

package com.iqoo.torchstepless;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * Material 3 Expressive main screen (Seal / Obtainium / Android 15 aesthetic):
 * - Tonal surface hierarchy, crisp geometric vector icons, generous breathing room
 * - Grouped rounded settings cards (outer 22dp, inner 6dp, 2.5dp gap)
 * - Segmented pill selector for PWM frequency
 */
public class MainActivity extends Activity implements TorchController.Listener {

    private M3Theme theme;
    private TorchController ctrl;

    private LinearLayout heroCard;
    private TextView tvPercent, tvBadge, tvDetail, tvPowerLabel;
    private FrameLayout powerBtn;
    private ImageView powerIcon;
    private SegmentedSliderView slider;
    private Switch swLow, swBoost, swPwm, swGamma;
    private final Button[] freqBtns = new Button[3];
    private final int[] freqValues = {100, 150, 200};
    private boolean updatingUi = false;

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

        ctrl = TorchController.get(this);
        setContentView(buildUi());
        onStateChanged();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ctrl.addListener(this);
        ctrl.ensureDaemon();
        onStateChanged();
    }

    @Override
    protected void onPause() {
        ctrl.removeListener(this);
        super.onPause();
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

    private GradientDrawable pill(int color) {
        return rRect(color, 999f, 999f);
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(theme.bg);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(22), dp(18), dp(36));
        scroll.addView(root);

        // Top App Bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(4), dp(2), dp(0), dp(14));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView tvTitle = new TextView(this);
        tvTitle.setText("无级手电");
        tvTitle.setTextColor(theme.onSurface);
        tvTitle.setTextSize(28);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setLetterSpacing(-0.02f);
        titleCol.addView(tvTitle);

        tvBadge = new TextView(this);
        tvBadge.setTextSize(12);
        tvBadge.setTextColor(theme.onSurfaceMuted);
        LinearLayout.LayoutParams bdLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bdLp.topMargin = dp(2);
        titleCol.addView(tvBadge, bdLp);
        topBar.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Setup/settings icon button
        FrameLayout btnSettings = new FrameLayout(this);
        btnSettings.setBackground(pill(theme.surface));
        ImageView ivSet = new ImageView(this);
        ivSet.setImageDrawable(Icons.make(Icons.SETTINGS, theme.onSurface));
        btnSettings.addView(ivSet, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        btnSettings.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(MainActivity.this, SetupActivity.class);
                i.putExtra("force", true);
                startActivity(i);
            }
        });
        topBar.addView(btnSettings, new LinearLayout.LayoutParams(dp(46), dp(46)));
        root.addView(topBar);

        // Hero Control Card
        heroCard = new LinearLayout(this);
        heroCard.setOrientation(LinearLayout.VERTICAL);
        heroCard.setPadding(dp(20), dp(22), dp(20), dp(18));
        heroCard.setBackground(rRect(theme.surface, 28, 28));
        root.addView(heroCard, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Hero top row: big tabular percentage + circular expressive power button
        LinearLayout heroTop = new LinearLayout(this);
        heroTop.setOrientation(LinearLayout.HORIZONTAL);
        heroTop.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout numCol = new LinearLayout(this);
        numCol.setOrientation(LinearLayout.VERTICAL);

        tvPercent = new TextView(this);
        tvPercent.setTextSize(54);
        tvPercent.setFontFeatureSettings("tnum");
        tvPercent.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvPercent.setLetterSpacing(-0.03f);
        numCol.addView(tvPercent);

        tvDetail = new TextView(this);
        tvDetail.setTextSize(12);
        tvDetail.setTextColor(theme.onSurfaceMuted);
        numCol.addView(tvDetail);
        heroTop.addView(numCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Expressive Power Toggle Button
        LinearLayout pWrap = new LinearLayout(this);
        pWrap.setOrientation(LinearLayout.VERTICAL);
        pWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        powerBtn = new FrameLayout(this);
        powerIcon = new ImageView(this);
        powerBtn.addView(powerIcon, new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER));
        powerBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { ctrl.togglePower(); }
        });
        pWrap.addView(powerBtn, new LinearLayout.LayoutParams(dp(64), dp(64)));

        tvPowerLabel = new TextView(this);
        tvPowerLabel.setTextSize(11);
        tvPowerLabel.setTextColor(theme.onSurfaceMuted);
        LinearLayout.LayoutParams plLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        plLp.topMargin = dp(5);
        pWrap.addView(tvPowerLabel, plLp);
        heroTop.addView(pWrap);
        heroCard.addView(heroTop);

        // Thick M3 Capsule 3-Segment Slider
        slider = new SegmentedSliderView(this);
        slider.applyTheme(theme);
        LinearLayout.LayoutParams slLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(84));
        slLp.topMargin = dp(18);
        heroCard.addView(slider, slLp);
        slider.setListener(new SegmentedSliderView.OnChangeListener() {
            @Override public void onPercentChanged(float percent, boolean fromUser) {
                if (fromUser && !updatingUi) ctrl.setPercent(percent, true);
            }
        });

        // Quick preset tonal chips inside hero bottom
        LinearLayout presetRow = new LinearLayout(this);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(38));
        prLp.topMargin = dp(8);
        int[] presetCodes = {7, 17, 32, 45, 55};
        String[] presetLabels = {"1%", "一档", "二档", "三档", "100%"};
        for (int i = 0; i < presetCodes.length; i++) {
            final int code = presetCodes[i];
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setStateListAnimator(null);
            b.setText(presetLabels[i]);
            b.setTextSize(12);
            b.setTextColor(theme.onSurface);
            b.setBackground(pill(theme.surfaceHigh));
            b.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            if (i > 0) lp.leftMargin = dp(6);
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { ctrl.setPresetCode(code); }
            });
            presetRow.addView(b, lp);
        }
        heroCard.addView(presetRow, prLp);

        // Section: Tuning & Range (Grouped M3 Settings List) - placed ABOVE Tools
        root.addView(sectionHeader("范围与调光"));
        swLow = new Switch(this);
        root.addView(toggleRow(Icons.MOON, theme.moon, "解锁超低亮月光", "滑块左侧追加单灯纯 DC 月光段",
                swLow, 22, 6, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean c) {
                        if (!updatingUi) ctrl.setUnlockLow(c);
                    }
                }));
        root.addView(gap());

        swBoost = new Switch(this);
        root.addView(toggleRow(Icons.BOLT, theme.boost, "解锁高亮上限 147%", "右侧扩展 53→78，注意控制时长与发热",
                swBoost, 6, 6, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean c) {
                        if (!updatingUi) {
                            ctrl.setUnlockBoost(c);
                            if (c) Toast.makeText(MainActivity.this, "已解锁至 147%，注意发热", Toast.LENGTH_SHORT).show();
                        }
                    }
                }));
        root.addView(gap());

        swPwm = new Switch(this);
        root.addView(toggleRow(Icons.WAVE, theme.primary, "混合 PWM 无级插值", "关闭后退回纯直流原生档位",
                swPwm, 6, 6, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean c) {
                        if (!updatingUi) ctrl.setUsePwm(c);
                    }
                }));
        root.addView(gap());

        swGamma = new Switch(this);
        root.addView(toggleRow(Icons.CURVE, theme.primary, "γ = 2.2 体感曲线", "暗部变化更细腻，整体更均匀",
                swGamma, 6, 6, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean c) {
                        if (!updatingUi) ctrl.setUseGamma(c);
                    }
                }));
        root.addView(gap());

        // M3 Segmented Button Group for PWM frequency
        LinearLayout freqCard = new LinearLayout(this);
        freqCard.setOrientation(LinearLayout.VERTICAL);
        freqCard.setPadding(dp(16), dp(14), dp(16), dp(16));
        freqCard.setBackground(rRect(theme.surface, 6, 22));

        TextView fTitle = new TextView(this);
        fTitle.setText("PWM 切换频率");
        fTitle.setTextSize(15);
        fTitle.setTextColor(theme.onSurface);
        freqCard.addView(fTitle);

        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setPadding(dp(4), dp(4), dp(4), dp(4));
        seg.setBackground(pill(theme.surfaceHigh));
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42));
        segLp.topMargin = dp(10);
        for (int i = 0; i < 3; i++) {
            final int f = freqValues[i];
            Button fb = new Button(this);
            fb.setAllCaps(false);
            fb.setStateListAnimator(null);
            fb.setText(f + " Hz");
            fb.setTextSize(13);
            fb.setPadding(0, 0, 0, 0);
            freqBtns[i] = fb;
            fb.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { ctrl.setPwmFreq(f); }
            });
            seg.addView(fb, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        }
        freqCard.addView(seg, segLp);
        root.addView(freqCard);

        // Section: Tools (Android 15 Grouped Card) - placed BELOW Tuning & Range
        root.addView(sectionHeader("工具"));
        root.addView(navRow(Icons.LAB, theme.primary, "灯珠实验室", "单独控制四路 torch_0..3 纯直流输出",
                22, 6, new Runnable() {
                    @Override public void run() { startActivity(new Intent(MainActivity.this, LabActivity.class)); }
                }));
        root.addView(gap());
        root.addView(navRow(Icons.SLIDER, theme.moon, "浮窗调光条预览", "体验控制中心磁贴弹出的底部面板",
                6, 22, new Runnable() {
                    @Override public void run() { startActivity(new Intent(MainActivity.this, OverlaySliderActivity.class)); }
                }));

        // Minimal footnote
        TextView foot = new TextView(this);
        foot.setText("纯用户态可恢复方案 · 检测到相机或外部手电筒时自动释放控制权");
        foot.setTextSize(11);
        foot.setTextColor(theme.onSurfaceMuted);
        foot.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ftLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ftLp.topMargin = dp(20);
        root.addView(foot, ftLp);

        return scroll;
    }

    private TextView sectionHeader(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(theme.primary);
        t.setTextSize(13);
        t.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(22);
        lp.bottomMargin = dp(8);
        lp.leftMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    private View gap() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(2.5f)));
        return v;
    }

    private View iconBadge(int iconKind, int tint) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(pill((tint & 0x00FFFFFF) | 0x22000000));
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(Icons.make(iconKind, tint));
        f.addView(iv, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        return f;
    }

    private View navRow(int iconKind, int tint, String title, String sub, float topR, float botR, final Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(14), dp(14), dp(14));
        row.setBackground(rRect(theme.surface, topR, botR));
        row.setClickable(true);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClick.run(); }
        });

        row.addView(iconBadge(iconKind, tint), new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title); t.setTextSize(15); t.setTextColor(theme.onSurface);
        col.addView(t);
        TextView s = new TextView(this);
        s.setText(sub); s.setTextSize(12); s.setTextColor(theme.onSurfaceMuted);
        col.addView(s);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cLp.leftMargin = dp(14);
        row.addView(col, cLp);

        ImageView chev = new ImageView(this);
        chev.setImageDrawable(Icons.make(Icons.CHEVRON_RIGHT, theme.onSurfaceMuted));
        row.addView(chev, new LinearLayout.LayoutParams(dp(20), dp(20)));
        return row;
    }

    private View toggleRow(int iconKind, int tint, String title, String sub, Switch sw,
                           float topR, float botR, CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(12), dp(14), dp(12));
        row.setBackground(rRect(theme.surface, topR, botR));

        row.addView(iconBadge(iconKind, tint), new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title); t.setTextSize(15); t.setTextColor(theme.onSurface);
        col.addView(t);
        TextView s = new TextView(this);
        s.setText(sub); s.setTextSize(12); s.setTextColor(theme.onSurfaceMuted);
        col.addView(s);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cLp.leftMargin = dp(14);
        cLp.rightMargin = dp(8);
        row.addView(col, cLp);

        sw.setOnCheckedChangeListener(listener);
        row.addView(sw);
        return row;
    }

    @Override
    public void onStateChanged() {
        updatingUi = true;
        try {
            if (ctrl.unlockLow && ctrl.percent < TorchController.PCT_MAIN_MIN) {
                tvPercent.setText("月光");
                tvPercent.setTextColor(theme.moon);
            } else if (ctrl.unlockBoost && ctrl.percent > TorchController.PCT_MAIN_MAX) {
                tvPercent.setText(String.format(Locale.US, "%.0f%%", ctrl.percent));
                tvPercent.setTextColor(theme.boost);
            } else {
                tvPercent.setText(String.format(Locale.US, "%.1f%%", ctrl.percent));
                tvPercent.setTextColor(ctrl.isOn ? theme.onPrimaryContainer : theme.onSurface);
            }

            heroCard.setBackground(rRect(ctrl.isOn ? theme.primaryContainer : theme.surface, 28, 28));
            tvDetail.setText(ctrl.detailText);
            tvDetail.setTextColor(ctrl.isOn ? (theme.onPrimaryContainer & 0x00FFFFFF) | 0xCC000000 : theme.onSurfaceMuted);
            tvBadge.setText(ctrl.statusText);
            tvBadge.setTextColor(ctrl.isYielded() ? theme.boost : (ctrl.isDaemonReady() ? theme.ok : theme.onSurfaceMuted));

            slider.setState(ctrl.unlockLow, ctrl.unlockBoost, ctrl.percent);
            swLow.setChecked(ctrl.unlockLow);
            swBoost.setChecked(ctrl.unlockBoost);
            swPwm.setChecked(ctrl.usePwm);
            swGamma.setChecked(ctrl.useGamma);

            if (ctrl.isOn) {
                powerBtn.setBackground(pill(theme.primary));
                powerIcon.setImageDrawable(Icons.make(Icons.POWER, theme.onPrimary));
                tvPowerLabel.setText("点击关闭");
                tvPowerLabel.setTextColor(theme.onPrimaryContainer);
            } else {
                powerBtn.setBackground(pill(theme.surfaceHigh));
                powerIcon.setImageDrawable(Icons.make(Icons.POWER, theme.onSurface));
                tvPowerLabel.setText("点击开启");
                tvPowerLabel.setTextColor(theme.onSurfaceMuted);
            }

            for (int i = 0; i < 3; i++) {
                boolean active = (freqValues[i] == ctrl.pwmFreq);
                freqBtns[i].setTextColor(active ? theme.onPrimary : theme.onSurfaceMuted);
                freqBtns[i].setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
                freqBtns[i].setBackground(active ? pill(theme.primary) : null);
            }
        } finally {
            updatingUi = false;
        }
    }
}

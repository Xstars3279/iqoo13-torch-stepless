package com.iqoo.torchstepless;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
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

/** Material 3 Expressive experimental pure-DC console for torch_0..3. */
public class LabActivity extends Activity {

    private M3Theme theme;
    private static final int[] DC_CODES = {0, 15, 25, 35, 45, 55};
    private static final String[] DC_LABELS = {"关", "1档", "2档", "3档", "4档", "5档"};
    private static final String[] CH_NAMES = {
            "torch_0", "torch_1", "torch_2", "torch_3"
    };
    private static final String[] CH_SIDES = {
            "右侧", "左侧", "左侧", "右侧"
    };

    private TorchController ctrl;
    private final int[] vals = {0, 0, 0, 0};
    private final Button[][] chBtns = new Button[4][DC_CODES.length];
    private TextView tvVec;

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
        ctrl.ensureDaemon();
        setContentView(buildUi());
        refreshUi();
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
        root.setPadding(dp(18), dp(20), dp(18), dp(34));
        scroll.addView(root);
        scroll.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                root.setPadding(dp(18), dp(14) + insets.getSystemWindowInsetTop(),
                        dp(18), dp(24) + insets.getSystemWindowInsetBottom());
                return insets;
            }
        });

        // Top bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, 0, 0, dp(16));

        FrameLayout back = new FrameLayout(this);
        back.setBackground(pill(theme.surface));
        ImageView ivBack = new ImageView(this);
        ivBack.setImageDrawable(Icons.make(Icons.BACK, theme.onSurface));
        back.addView(ivBack, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        top.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));

        TextView title = new TextView(this);
        title.setText("灯珠实验室");
        title.setTextColor(theme.onSurface);
        title.setTextSize(24);
        title.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tLp.leftMargin = dp(14);
        top.addView(title, tLp);
        root.addView(top);

        // Vector readout hero
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER);
        hero.setPadding(dp(16), dp(20), dp(16), dp(20));
        hero.setBackground(rRect(theme.primaryContainer, 24, 24));
        tvVec = new TextView(this);
        tvVec.setTextColor(theme.onPrimaryContainer);
        tvVec.setTextSize(22);
        tvVec.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvVec.setFontFeatureSettings("tnum");
        hero.addView(tvVec);
        TextView hSub = new TextView(this);
        hSub.setText("纯直流 DC · 通道掩码变化自动 switch_2 重锁存");
        hSub.setTextSize(11);
        hSub.setTextColor((theme.onPrimaryContainer & 0x00FFFFFF) | 0xB8000000);
        LinearLayout.LayoutParams hsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hsLp.topMargin = dp(4);
        hero.addView(hSub, hsLp);
        root.addView(hero);

        // Presets
        LinearLayout pRow = new LinearLayout(this);
        pRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(40));
        prLp.topMargin = dp(12);
        prLp.bottomMargin = dp(14);
        addPreset(pRow, "全灭", new int[]{0, 0, 0, 0}, false);
        addPreset(pRow, "单灯", new int[]{15, 0, 0, 0}, true);
        addPreset(pRow, "左双", new int[]{0, 15, 15, 0}, true);
        addPreset(pRow, "右双", new int[]{15, 0, 0, 15}, true);
        addPreset(pRow, "四灯", new int[]{7, 7, 7, 7}, true);
        root.addView(pRow, prLp);

        // Grouped 4 channel cards
        for (int ch = 0; ch < 4; ch++) {
            final int channel = ch;
            float tr = (ch == 0) ? 22 : 6;
            float br = (ch == 3) ? 22 : 6;

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(16), dp(14), dp(16), dp(14));
            card.setBackground(rRect(theme.surface, tr, br));

            LinearLayout hd = new LinearLayout(this);
            hd.setOrientation(LinearLayout.HORIZONTAL);
            hd.setGravity(Gravity.CENTER_VERTICAL);
            TextView lbl = new TextView(this);
            lbl.setText(CH_NAMES[ch]);
            lbl.setTextSize(15);
            lbl.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            lbl.setTextColor(theme.onSurface);
            hd.addView(lbl, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView side = new TextView(this);
            side.setText(CH_SIDES[ch]);
            side.setTextSize(11);
            side.setTextColor(theme.onSurfaceMuted);
            side.setPadding(dp(8), dp(3), dp(8), dp(3));
            side.setBackground(pill(theme.surfaceHigh));
            hd.addView(side);
            card.addView(hd);

            LinearLayout seg = new LinearLayout(this);
            seg.setOrientation(LinearLayout.HORIZONTAL);
            seg.setPadding(dp(3), dp(3), dp(3), dp(3));
            seg.setBackground(pill(theme.surfaceHigh));
            LinearLayout.LayoutParams sgLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(40));
            sgLp.topMargin = dp(10);
            for (int i = 0; i < DC_CODES.length; i++) {
                final int code = DC_CODES[i];
                Button b = new Button(this);
                b.setAllCaps(false);
                b.setStateListAnimator(null);
                b.setText(DC_LABELS[i]);
                b.setTextSize(12);
                b.setPadding(0, 0, 0, 0);
                chBtns[ch][i] = b;
                b.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { vals[channel] = code; applyAndRefresh(); }
                });
                seg.addView(b, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
            }
            card.addView(seg, sgLp);
            root.addView(card);
            if (ch < 3) {
                View g = new View(this);
                root.addView(g, new LinearLayout.LayoutParams(1, dp(2.5f)));
            }
        }

        return scroll;
    }

    private void addPreset(LinearLayout row, String label, final int[] preset, boolean marginLeft) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setText(label);
        b.setTextColor(theme.onSurface);
        b.setTextSize(12);
        b.setPadding(0, 0, 0, 0);
        b.setBackground(pill(theme.surface));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        if (marginLeft) lp.leftMargin = dp(6);
        row.addView(b, lp);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                System.arraycopy(preset, 0, vals, 0, 4);
                applyAndRefresh();
            }
        });
    }

    private void applyAndRefresh() {
        ctrl.applyDirectDc(vals[0], vals[1], vals[2], vals[3]);
        refreshUi();
    }

    private void refreshUi() {
        tvVec.setText("[" + vals[0] + ", " + vals[1] + ", " + vals[2] + ", " + vals[3] + "]");
        for (int ch = 0; ch < 4; ch++) {
            for (int i = 0; i < DC_CODES.length; i++) {
                boolean active = (vals[ch] == DC_CODES[i]);
                chBtns[ch][i].setTextColor(active ? theme.onPrimary : theme.onSurfaceMuted);
                chBtns[ch][i].setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
                chBtns[ch][i].setBackground(active ? pill(theme.primary) : null);
            }
        }
    }
}

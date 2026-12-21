package com.iqoo.torchstepless;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;

/** Compact translucent bottom slider panel launched from QS Tile (no overlay permission needed). */
public class OverlaySliderActivity extends Activity implements TorchController.Listener {

    private M3Theme theme;
    private TorchController ctrl;
    private TextView tvPct, tvSub;
    private SegmentedSliderView slider;
    private Button btnToggle;
    private boolean updating = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        w.setBackgroundDrawableResource(android.R.color.transparent);
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        WindowManager.LayoutParams lp = w.getAttributes();
        lp.dimAmount = 0.35f;
        lp.gravity = Gravity.BOTTOM;
        lp.width = WindowManager.LayoutParams.MATCH_PARENT;
        lp.height = WindowManager.LayoutParams.MATCH_PARENT;
        w.setAttributes(lp);

        theme = M3Theme.of(this);
        ctrl = TorchController.get(this);
        ctrl.ensureDaemon();
        setContentView(buildUi());
        onStateChanged();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ctrl.addListener(this);
        onStateChanged();
    }

    @Override
    protected void onPause() {
        ctrl.removeListener(this);
        super.onPause();
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable roundRect(int color, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) d.setStroke(dp(strokeDp), strokeColor);
        return d;
    }

    private View buildUi() {
        FrameLayout scrim = new FrameLayout(this);
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(18), dp(20), dp(24));
        panel.setBackground(roundRect((theme.surface & 0x00FFFFFF) | 0xF0000000, 28, 0, 0));
        panel.setClickable(true);
        FrameLayout.LayoutParams pLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        pLp.leftMargin = dp(12);
        pLp.rightMargin = dp(12);
        pLp.bottomMargin = dp(20);
        scrim.addView(panel, pLp);

        // Header
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("无级手电");
        title.setTextColor(theme.onSurface);
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        tvPct = new TextView(this);
        tvPct.setTextColor(theme.primary);
        tvPct.setTextSize(22);
        tvPct.setTypeface(null, Typeface.BOLD);
        top.addView(tvPct);
        panel.addView(top);

        tvSub = new TextView(this);
        tvSub.setTextColor(theme.onSurfaceMuted);
        tvSub.setTextSize(12);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(2);
        panel.addView(tvSub, sLp);

        // Large 3-segment slider
        slider = new SegmentedSliderView(this);
        slider.applyTheme(theme);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(82));
        sbLp.topMargin = dp(8);
        panel.addView(slider, sbLp);

        slider.setListener(new SegmentedSliderView.OnChangeListener() {
            @Override
            public void onPercentChanged(float percent, boolean fromUser) {
                if (fromUser && !updating) ctrl.setPercent(percent, true);
            }
        });

        // Buttons row
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        bLp.topMargin = dp(6);
        panel.addView(btns, bLp);

        btnToggle = new Button(this);
        btnToggle.setAllCaps(false);
        btnToggle.setStateListAnimator(null);
        btnToggle.setTextSize(15);
        btnToggle.setTypeface(null, Typeface.BOLD);
        btnToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ctrl.togglePower();
            }
        });
        btns.addView(btnToggle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.4f));

        Button btnFull = new Button(this);
        btnFull.setAllCaps(false);
        btnFull.setStateListAnimator(null);
        btnFull.setText("完整设置");
        btnFull.setTextColor(theme.onSurface);
        btnFull.setTextSize(14);
        btnFull.setBackground(roundRect(theme.surfaceVariant, 99, 0, 0));
        btnFull.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(OverlaySliderActivity.this, MainActivity.class));
                finish();
            }
        });
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        fLp.leftMargin = dp(10);
        btns.addView(btnFull, fLp);

        return scrim;
    }

    @Override
    public void onStateChanged() {
        updating = true;
        try {
            if (ctrl.unlockLow && ctrl.percent < TorchController.PCT_MAIN_MIN) {
                tvPct.setText("月光");
                tvPct.setTextColor(theme.moon);
            } else if (ctrl.unlockBoost && ctrl.percent > TorchController.PCT_MAIN_MAX) {
                tvPct.setText(String.format(Locale.US, "%.0f%%", ctrl.percent));
                tvPct.setTextColor(theme.boost);
            } else {
                tvPct.setText(String.format(Locale.US, "%.1f%%", ctrl.percent));
                tvPct.setTextColor(theme.primary);
            }
            tvSub.setText(ctrl.detailText);
            slider.setState(ctrl.unlockLow, ctrl.unlockBoost, ctrl.percent);
            if (ctrl.isOn) {
                btnToggle.setText("关灯");
                btnToggle.setTextColor(theme.onPrimary);
                btnToggle.setBackground(roundRect(theme.primary, 99, 0, 0));
            } else {
                btnToggle.setText("开灯");
                btnToggle.setTextColor(theme.onSurface);
                btnToggle.setBackground(roundRect(theme.surfaceVariant, 99, 0, 0));
            }
        } finally {
            updating = false;
        }
    }
}

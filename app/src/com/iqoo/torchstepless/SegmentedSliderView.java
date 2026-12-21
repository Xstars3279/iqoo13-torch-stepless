package com.iqoo.torchstepless;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * Material 3 Expressive thick capsule track slider (26dp height + vertical pill handle).
 * Supports optional left Moonlight segment (<1%) and right Boost segment (100%..147%).
 */
public class SegmentedSliderView extends View {

    public interface OnChangeListener {
        void onPercentChanged(float percent, boolean fromUser);
    }

    private int trackBg = 0xFF282B33;
    private int colorMoon = 0xFF7CD8F5;
    private int colorMoonBg = 0x267CD8F5;
    private int colorMain = 0xFFAAC7FF;
    private int colorBoost = 0xFFFFB4AB;
    private int colorBoostBg = 0x28FFB4AB;
    private int colorGap = 0xFF1D2026;
    private int colorHandle = 0xFFAAC7FF;
    private int colorLabel = 0xFFB0B4C0;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private boolean showLow = false;
    private boolean showBoost = false;
    private float percent = 35.0f;
    private OnChangeListener listener;
    private boolean hitEnd = false;

    private static final float WEIGHT_LOW = 0.17f;
    private static final float WEIGHT_MAIN = 1.0f;
    private static final float WEIGHT_BOOST = 0.28f;

    public SegmentedSliderView(Context ctx) {
        super(ctx);
        setHapticFeedbackEnabled(true);
        textPaint.setTextSize(sp(11));
        textPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void applyTheme(M3Theme t) {
        trackBg = t.surfaceHigh;
        colorMain = t.primary;
        colorHandle = t.primary;
        colorMoon = t.moon;
        colorMoonBg = t.moonContainer;
        colorBoost = t.boost;
        colorBoostBg = t.boostContainer;
        colorGap = t.surface;
        colorLabel = t.onSurfaceMuted;
        textPaint.setColor(colorLabel);
        invalidate();
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private float sp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics());
    }

    public void setListener(OnChangeListener l) { this.listener = l; }

    public void setState(boolean showLow, boolean showBoost, float percent) {
        this.showLow = showLow;
        this.showBoost = showBoost;
        this.percent = percent;
        invalidate();
    }

    private float totalWeight() {
        return (showLow ? WEIGHT_LOW : 0f) + WEIGHT_MAIN + (showBoost ? WEIGHT_BOOST : 0f);
    }

    private float percentToX(float p, float left, float right) {
        float w = right - left;
        float tw = totalWeight();
        float xMainStart = left + (showLow ? (WEIGHT_LOW / tw) * w : 0f);
        float xMainEnd = xMainStart + (WEIGHT_MAIN / tw) * w;

        if (showLow && p < TorchController.PCT_MAIN_MIN) {
            return (left + xMainStart) * 0.5f;
        }
        if (showBoost && p > TorchController.PCT_MAIN_MAX) {
            float t = Math.max(0f, Math.min(1f,
                    (p - TorchController.PCT_MAIN_MAX) / (TorchController.PCT_BOOST_MAX - TorchController.PCT_MAIN_MAX)));
            return xMainEnd + t * (right - xMainEnd);
        }
        float t = Math.max(0f, Math.min(1f,
                (p - TorchController.PCT_MAIN_MIN) / (TorchController.PCT_MAIN_MAX - TorchController.PCT_MAIN_MIN)));
        return xMainStart + t * (xMainEnd - xMainStart);
    }

    private float xToPercent(float x, float left, float right) {
        float cx = Math.max(left, Math.min(right, x));
        float w = right - left;
        float tw = totalWeight();
        float xMainStart = left + (showLow ? (WEIGHT_LOW / tw) * w : 0f);
        float xMainEnd = xMainStart + (WEIGHT_MAIN / tw) * w;

        if (showLow && cx < xMainStart) return 0.5f;
        if (showBoost && cx > xMainEnd) {
            float t = (cx - xMainEnd) / Math.max(1f, right - xMainEnd);
            return TorchController.PCT_MAIN_MAX + t * (TorchController.PCT_BOOST_MAX - TorchController.PCT_MAIN_MAX);
        }
        float t = (cx - xMainStart) / Math.max(1f, xMainEnd - xMainStart);
        return TorchController.PCT_MAIN_MIN + t * (TorchController.PCT_MAIN_MAX - TorchController.PCT_MAIN_MIN);
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float pad = dp(6);
        float left = pad;
        float right = getWidth() - pad;
        float cy = getHeight() * 0.40f;
        float th = dp(24);
        float r = dp(12);
        float gap = dp(4);
        float w = right - left;
        float tw = totalWeight();

        float xMainStart = left + (showLow ? (WEIGHT_LOW / tw) * w : 0f);
        float xMainEnd = xMainStart + (WEIGHT_MAIN / tw) * w;
        float xHandle = percentToX(percent, left, right);

        int activeColor = colorMain;
        if (showLow && percent < TorchController.PCT_MAIN_MIN) activeColor = colorMoon;
        else if (showBoost && percent > TorchController.PCT_MAIN_MAX) activeColor = colorBoost;

        // Track background segments (M3 Expressive gapless-rounded style)
        paint.setStyle(Paint.Style.FILL);
        if (showLow) {
            paint.setColor(percent < TorchController.PCT_MAIN_MIN ? colorMoon : colorMoonBg);
            rect.set(left, cy - th / 2f, xMainStart - gap, cy + th / 2f);
            c.drawRoundRect(rect, r, r, paint);
        }

        // Main inactive track
        paint.setColor(trackBg);
        float mainL = showLow ? xMainStart + gap : left;
        float mainR = showBoost ? xMainEnd - gap : right;
        rect.set(mainL, cy - th / 2f, mainR, cy + th / 2f);
        c.drawRoundRect(rect, r, r, paint);

        // Main active fill up to handle
        if (xHandle > mainL) {
            float end = Math.min(xHandle - dp(5), mainR);
            if (end > mainL + dp(6)) {
                paint.setColor(colorMain);
                rect.set(mainL, cy - th / 2f, end, cy + th / 2f);
                c.drawRoundRect(rect, r, r, paint);
            }
        }

        // Boost segment
        if (showBoost) {
            float bL = xMainEnd + gap;
            paint.setColor(colorBoostBg);
            rect.set(bL, cy - th / 2f, right, cy + th / 2f);
            c.drawRoundRect(rect, r, r, paint);
            if (percent > TorchController.PCT_MAIN_MAX && xHandle > bL) {
                float end = Math.min(xHandle - dp(5), right);
                if (end > bL + dp(4)) {
                    paint.setColor(colorBoost);
                    rect.set(bL, cy - th / 2f, end, cy + th / 2f);
                    c.drawRoundRect(rect, r, r, paint);
                }
            }
        }

        // M3 Expressive vertical pill handle with breathing gap
        float hw = dp(5.5f);
        float hh = dp(38);
        paint.setColor(colorGap);
        rect.set(xHandle - hw / 2f - dp(4), cy - hh / 2f - dp(2), xHandle + hw / 2f + dp(4), cy + hh / 2f + dp(2));
        c.drawRoundRect(rect, hw, hw, paint);
        paint.setColor(activeColor);
        rect.set(xHandle - hw / 2f, cy - hh / 2f, xHandle + hw / 2f, cy + hh / 2f);
        c.drawRoundRect(rect, hw / 2f, hw / 2f, paint);

        // Clean tick labels
        float ly = cy + dp(34);
        if (showLow) {
            textPaint.setColor(colorMoon);
            textPaint.setTextAlign(Paint.Align.CENTER);
            c.drawText("月光", (left + xMainStart) / 2f, ly, textPaint);
        }
        textPaint.setColor(colorLabel);
        textPaint.setTextAlign(showLow ? Paint.Align.CENTER : Paint.Align.LEFT);
        c.drawText("1%", mainL + (showLow ? dp(6) : 0), ly, textPaint);

        textPaint.setTextAlign(showBoost ? Paint.Align.CENTER : Paint.Align.RIGHT);
        c.drawText("100%", mainR, ly, textPaint);

        if (showBoost) {
            textPaint.setColor(colorBoost);
            textPaint.setTextAlign(Paint.Align.RIGHT);
            c.drawText("147%", right, ly, textPaint);
        }
        textPaint.setTextAlign(Paint.Align.CENTER);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int act = e.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_MOVE) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            float pad = dp(6);
            float p = xToPercent(e.getX(), pad, getWidth() - pad);
            float maxP = showBoost ? TorchController.PCT_BOOST_MAX : TorchController.PCT_MAIN_MAX;
            boolean atEdge = (p >= maxP - 0.5f) || (p <= (showLow ? 0.6f : 1.05f));
            if (atEdge && !hitEnd) {
                hitEnd = true;
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            } else if (!atEdge) {
                hitEnd = false;
            }
            percent = p;
            invalidate();
            if (listener != null) listener.onPercentChanged(p, true);
            return true;
        }
        return super.onTouchEvent(e);
    }
}

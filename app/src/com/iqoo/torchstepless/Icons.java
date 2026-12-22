package com.iqoo.torchstepless;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Crisp 24x24-viewbox geometric vector icons (no external dependencies, M3 stroke weight). */
public final class Icons {
    public static final int POWER = 1;
    public static final int TORCH = 2;
    public static final int MOON = 3;
    public static final int BOLT = 4;
    public static final int WAVE = 5;
    public static final int CURVE = 6;
    public static final int LAB = 7;
    public static final int SLIDER = 8;
    public static final int CHECK = 9;
    public static final int WARN = 10;
    public static final int CHEVRON_RIGHT = 11;
    public static final int REFRESH = 12;
    public static final int BACK = 13;
    public static final int SETTINGS = 14;
    public static final int SHIELD = 15;
    public static final int INFO = 16;
    public static final int DOWNLOAD = 17;

    public static Drawable make(final int kind, final int color) {
        return new Drawable() {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            public void draw(Canvas c) {
                float w = getBounds().width();
                float h = getBounds().height();
                float s = Math.min(w, h) / 24f;
                c.save();
                c.translate((w - 24f * s) / 2f, (h - 24f * s) / 2f);
                c.scale(s, s);

                p.setColor(color);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2.1f);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);

                Path path = new Path();
                switch (kind) {
                    case POWER:
                        c.drawArc(new RectF(5.2f, 5.8f, 18.8f, 19.4f), -52f, 284f, false, p);
                        c.drawLine(12f, 3.5f, 12f, 11.2f, p);
                        break;
                    case TORCH:
                        path.moveTo(8f, 3.5f); path.lineTo(16f, 3.5f);
                        path.lineTo(16f, 7f); path.lineTo(14.3f, 9.5f);
                        path.lineTo(14.3f, 20f); path.lineTo(9.7f, 20f);
                        path.lineTo(9.7f, 9.5f); path.lineTo(8f, 7f); path.close();
                        c.drawPath(path, p);
                        p.setStyle(Paint.Style.FILL);
                        c.drawCircle(12f, 13.5f, 1.3f, p);
                        break;
                    case MOON:
                        path.addArc(new RectF(4.5f, 4.5f, 19.5f, 19.5f), 40f, 235f);
                        path.quadTo(11f, 13f, 17.5f, 16.5f);
                        path.close();
                        c.drawPath(path, p);
                        break;
                    case BOLT:
                        path.moveTo(13.2f, 2.8f); path.lineTo(5.8f, 13.2f);
                        path.lineTo(11.6f, 13.2f); path.lineTo(10.8f, 21.2f);
                        path.lineTo(18.2f, 10.8f); path.lineTo(12.4f, 10.8f); path.close();
                        c.drawPath(path, p);
                        break;
                    case WAVE:
                        path.moveTo(3f, 12f);
                        path.lineTo(6.5f, 12f); path.lineTo(8.5f, 6f);
                        path.lineTo(12f, 18f); path.lineTo(15.5f, 6f);
                        path.lineTo(17.5f, 12f); path.lineTo(21f, 12f);
                        c.drawPath(path, p);
                        break;
                    case CURVE:
                        path.moveTo(4f, 19f);
                        path.cubicTo(11f, 19f, 13f, 18f, 20f, 5f);
                        c.drawPath(path, p);
                        c.drawLine(4f, 19f, 20f, 19f, p);
                        break;
                    case LAB:
                        path.moveTo(9.5f, 4f); path.lineTo(14.5f, 4f);
                        path.moveTo(10.5f, 4f); path.lineTo(10.5f, 9.5f);
                        path.lineTo(5.5f, 18.5f); path.quadTo(5f, 20f, 6.8f, 20f);
                        path.lineTo(17.2f, 20f); path.quadTo(19f, 20f, 18.5f, 18.5f);
                        path.lineTo(13.5f, 9.5f); path.lineTo(13.5f, 4f);
                        c.drawPath(path, p);
                        c.drawLine(8f, 15.5f, 16f, 15.5f, p);
                        break;
                    case SLIDER:
                        c.drawLine(4f, 8f, 20f, 8f, p);
                        c.drawLine(4f, 16f, 20f, 16f, p);
                        p.setStyle(Paint.Style.FILL);
                        c.drawCircle(15f, 8f, 2.7f, p);
                        c.drawCircle(9f, 16f, 2.7f, p);
                        break;
                    case CHECK:
                        path.moveTo(5f, 12.5f); path.lineTo(9.8f, 17.2f); path.lineTo(19f, 7.2f);
                        c.drawPath(path, p);
                        break;
                    case WARN:
                        c.drawCircle(12f, 12f, 8.8f, p);
                        c.drawLine(12f, 7.8f, 12f, 13f, p);
                        p.setStyle(Paint.Style.FILL);
                        c.drawCircle(12f, 16.4f, 1.2f, p);
                        break;
                    case CHEVRON_RIGHT:
                        path.moveTo(9.5f, 6.5f); path.lineTo(15f, 12f); path.lineTo(9.5f, 17.5f);
                        c.drawPath(path, p);
                        break;
                    case REFRESH:
                        c.drawArc(new RectF(5f, 5f, 19f, 19f), -40f, 290f, false, p);
                        path.moveTo(15.5f, 3.8f); path.lineTo(19.2f, 6.8f); path.lineTo(15.2f, 9f);
                        c.drawPath(path, p);
                        break;
                    case SHIELD:
                        path.moveTo(12f, 3.2f);
                        path.lineTo(19f, 6.2f);
                        path.lineTo(19f, 11.5f);
                        path.cubicTo(19f, 16.2f, 15.8f, 19.6f, 12f, 21f);
                        path.cubicTo(8.2f, 19.6f, 5f, 16.2f, 5f, 11.5f);
                        path.lineTo(5f, 6.2f);
                        path.close();
                        c.drawPath(path, p);
                        break;
                    case INFO:
                        c.drawCircle(12f, 12f, 9f, p);
                        c.drawLine(12f, 11f, 12f, 16.2f, p);
                        p.setStyle(Paint.Style.FILL);
                        c.drawCircle(12f, 7.6f, 1.2f, p);
                        break;
                    case DOWNLOAD:
                        c.drawLine(12f, 4f, 12f, 15f, p);
                        path.moveTo(7.5f, 11f); path.lineTo(12f, 15.5f); path.lineTo(16.5f, 11f);
                        c.drawPath(path, p);
                        c.drawLine(5f, 19.5f, 19f, 19.5f, p);
                        break;
                    case BACK:
                        path.moveTo(19f, 12f); path.lineTo(5.5f, 12f);
                        path.moveTo(11f, 6.5f); path.lineTo(5.5f, 12f); path.lineTo(11f, 17.5f);
                        c.drawPath(path, p);
                        break;
                    case SETTINGS:
                        c.drawCircle(12f, 12f, 3.2f, p);
                        for (int i = 0; i < 6; i++) {
                            double a = Math.toRadians(i * 60);
                            c.drawLine(
                                    (float) (12 + Math.cos(a) * 6.2), (float) (12 + Math.sin(a) * 6.2),
                                    (float) (12 + Math.cos(a) * 9.0), (float) (12 + Math.sin(a) * 9.0), p);
                        }
                        break;
                }
                c.restore();
            }

            @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }
}

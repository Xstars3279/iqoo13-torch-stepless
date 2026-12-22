package com.iqoo.torchstepless;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;

/** Material 3 Expressive dynamic color token palette (follows system wallpaper & dark mode). */
public class M3Theme {
    public final boolean isDark;
    public final int bg;
    public final int surface;            // surfaceContainer
    public final int surfaceLow;         // surfaceContainerLow
    public final int surfaceHigh;        // surfaceContainerHigh
    public final int surfaceVariant;     // surfaceContainerHighest
    public final int onSurface;
    public final int onSurfaceMuted;
    public final int primary;
    public final int onPrimary;
    public final int primaryContainer;
    public final int onPrimaryContainer;
    public final int secondaryContainer;
    public final int onSecondaryContainer;
    public final int outline;
    public final int moon;
    public final int moonContainer;
    public final int boost;
    public final int boostContainer;
    public final int ok;
    public final int okContainer;

    public static M3Theme of(Context ctx) {
        boolean dark = (ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        if (Build.VERSION.SDK_INT >= 31) {
            if (dark) {
                int p = ctx.getColor(android.R.color.system_accent1_200);
                int onP = ctx.getColor(android.R.color.system_accent1_800);
                int pC = ctx.getColor(android.R.color.system_accent1_700);
                int onPC = ctx.getColor(android.R.color.system_accent1_100);
                return new M3Theme(true,
                        ctx.getColor(android.R.color.system_neutral1_900),
                        ctx.getColor(android.R.color.system_neutral1_800),
                        0xFF181B21,
                        ctx.getColor(android.R.color.system_neutral2_800),
                        ctx.getColor(android.R.color.system_neutral2_700),
                        ctx.getColor(android.R.color.system_neutral1_50),
                        ctx.getColor(android.R.color.system_neutral2_300),
                        p, onP, pC, onPC,
                        ctx.getColor(android.R.color.system_accent2_700),
                        ctx.getColor(android.R.color.system_accent2_100),
                        ctx.getColor(android.R.color.system_neutral2_700),
                        0xFF7CD8F5, 0x267CD8F5,
                        0xFFFFB4AB, 0x28FFB4AB,
                        0xFF7DDBA3, 0x247DDBA3);
            } else {
                int p = ctx.getColor(android.R.color.system_accent1_600);
                int onP = ctx.getColor(android.R.color.system_neutral1_0);
                int pC = ctx.getColor(android.R.color.system_accent1_100);
                int onPC = ctx.getColor(android.R.color.system_accent1_900);
                return new M3Theme(false,
                        ctx.getColor(android.R.color.system_neutral1_50),
                        ctx.getColor(android.R.color.system_neutral1_0),
                        ctx.getColor(android.R.color.system_neutral2_50),
                        ctx.getColor(android.R.color.system_neutral2_100),
                        ctx.getColor(android.R.color.system_neutral2_200),
                        ctx.getColor(android.R.color.system_neutral1_900),
                        ctx.getColor(android.R.color.system_neutral2_600),
                        p, onP, pC, onPC,
                        ctx.getColor(android.R.color.system_accent2_100),
                        ctx.getColor(android.R.color.system_accent2_900),
                        ctx.getColor(android.R.color.system_neutral2_200),
                        0xFF006780, 0x1F006780,
                        0xFFBA1A1A, 0x1ABA1A1A,
                        0xFF146C2E, 0x1A146C2E);
            }
        }
        return new M3Theme(true,
                0xFF111318, 0xFF1D2026, 0xFF171A20, 0xFF282B33, 0xFF333742,
                0xFFE2E2E9, 0xFFB0B4C0,
                0xFFAAC7FF, 0xFF0A305F, 0xFF284777, 0xFFD6E3FF,
                0xFF334968, 0xFFD6E3FF,
                0xFF44474E,
                0xFF7CD8F5, 0x267CD8F5,
                0xFFFFB4AB, 0x28FFB4AB,
                0xFF7DDBA3, 0x247DDBA3);
    }

    private M3Theme(boolean isDark, int bg, int surface, int surfaceLow, int surfaceHigh,
                    int surfaceVariant, int onSurface, int onSurfaceMuted,
                    int primary, int onPrimary, int primaryContainer, int onPrimaryContainer,
                    int secondaryContainer, int onSecondaryContainer,
                    int outline, int moon, int moonContainer, int boost, int boostContainer,
                    int ok, int okContainer) {
        this.isDark = isDark;
        this.bg = bg;
        this.surface = surface;
        this.surfaceLow = surfaceLow;
        this.surfaceHigh = surfaceHigh;
        this.surfaceVariant = surfaceVariant;
        this.onSurface = onSurface;
        this.onSurfaceMuted = onSurfaceMuted;
        this.primary = primary;
        this.onPrimary = onPrimary;
        this.primaryContainer = primaryContainer;
        this.onPrimaryContainer = onPrimaryContainer;
        this.secondaryContainer = secondaryContainer;
        this.onSecondaryContainer = onSecondaryContainer;
        this.outline = outline;
        this.moon = moon;
        this.moonContainer = moonContainer;
        this.boost = boost;
        this.boostContainer = boostContainer;
        this.ok = ok;
        this.okContainer = okContainer;
    }
}

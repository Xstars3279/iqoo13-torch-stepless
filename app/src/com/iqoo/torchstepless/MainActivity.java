package com.iqoo.torchstepless;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Material 3 Expressive main screen (Seal / Obtainium / Android 15 aesthetic):
 * - Tonal surface hierarchy, crisp geometric vector icons, generous breathing room
 * - Grouped rounded settings cards (outer 22dp, inner 6dp, 2.5dp gap)
 * - Segmented pill selector for PWM frequency
 */
public class MainActivity extends Activity implements TorchController.Listener {

    private static final String APP_VERSION = "v1.1.0";
    private static final String REPO_URL = "https://github.com/Xstars3279/iqoo13-torch-stepless";
    private static final String RELEASE_API = "https://api.github.com/repos/Xstars3279/iqoo13-torch-stepless/releases/latest";

    private M3Theme theme;
    private TorchController ctrl;
    private final ExecutorService netIo = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private ScrollView pageControl, pageMore;
    private LinearLayout controlRoot, moreRoot, navBar;
    private FrameLayout navPill0, navPill1;
    private ImageView navIcon0, navIcon1;
    private TextView navLabel0, navLabel1;
    private int currentTab = 0;

    private LinearLayout heroCard;
    private TextView tvPercent, tvBadge, tvDetail, tvPowerLabel;
    private FrameLayout powerBtn;
    private ImageView powerIcon;
    private SegmentedSliderView slider;
    private Switch swLow, swBoost, swPwm, swGamma, swPowerOff, swTakeover;
    private final Button[] moonLedBtns = new Button[5];
    private final Button[] freqBtns = new Button[3];
    private final int[] freqValues = {100, 150, 200};
    private TextView tvUpdateStatus, tvUpdateSub;
    private Button btnDownloadUpdate;
    private String latestDownloadUrl = REPO_URL + "/releases";
    private boolean updatingUi = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = M3Theme.of(this);
        Window w = getWindow();
        w.setStatusBarColor(theme.bg);
        w.setNavigationBarColor(theme.surfaceLow);
        if (!theme.isDark) {
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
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
        ctrl.syncFromDaemon();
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
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(theme.bg);

        FrameLayout contentHost = new FrameLayout(this);
        pageControl = buildControlPage();
        pageMore = buildMorePage();
        pageMore.setVisibility(View.GONE);
        contentHost.addView(pageControl, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        contentHost.addView(pageMore, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        outer.addView(contentHost, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // M3 Bottom Navigation Bar
        View divider = new View(this);
        divider.setBackgroundColor((theme.outline & 0x00FFFFFF) | 0x33000000);
        outer.addView(divider, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(0.7f)));

        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setBackgroundColor(theme.surfaceLow);
        navBar.setPadding(dp(12), dp(8), dp(12), dp(10));

        navBar.addView(buildNavItem(0, Icons.TORCH, "调光"),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        navBar.addView(buildNavItem(1, Icons.SETTINGS, "更多"),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        outer.addView(navBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        outer.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int top = insets.getSystemWindowInsetTop();
                int bot = insets.getSystemWindowInsetBottom();
                if (controlRoot != null) controlRoot.setPadding(dp(18), dp(14) + top, dp(18), dp(24));
                if (moreRoot != null) moreRoot.setPadding(dp(18), dp(14) + top, dp(18), dp(24));
                if (navBar != null) navBar.setPadding(dp(12), dp(8), dp(12), dp(10) + bot);
                return insets;
            }
        });
        selectTab(0);
        return outer;
    }

    private View buildNavItem(final int idx, int iconKind, String label) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setClickable(true);
        col.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { selectTab(idx); }
        });

        FrameLayout pillBox = new FrameLayout(this);
        ImageView iv = new ImageView(this);
        pillBox.addView(iv, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        col.addView(pillBox, new LinearLayout.LayoutParams(dp(64), dp(32)));

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(12);
        tv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = dp(4);
        col.addView(tv, tLp);

        if (idx == 0) {
            navPill0 = pillBox; navIcon0 = iv; navLabel0 = tv;
        } else {
            navPill1 = pillBox; navIcon1 = iv; navLabel1 = tv;
        }
        return col;
    }

    private void selectTab(int idx) {
        currentTab = idx;
        pageControl.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        pageMore.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);

        boolean c0 = (idx == 0);
        navPill0.setBackground(c0 ? pill(theme.secondaryContainer) : null);
        navIcon0.setImageDrawable(Icons.make(Icons.TORCH, c0 ? theme.onSecondaryContainer : theme.onSurfaceMuted));
        navLabel0.setTextColor(c0 ? theme.onSurface : theme.onSurfaceMuted);
        navLabel0.setTypeface(null, c0 ? Typeface.BOLD : Typeface.NORMAL);

        boolean c1 = (idx == 1);
        navPill1.setBackground(c1 ? pill(theme.secondaryContainer) : null);
        navIcon1.setImageDrawable(Icons.make(Icons.SETTINGS, c1 ? theme.onSecondaryContainer : theme.onSurfaceMuted));
        navLabel1.setTextColor(c1 ? theme.onSurface : theme.onSurfaceMuted);
        navLabel1.setTypeface(null, c1 ? Typeface.BOLD : Typeface.NORMAL);
    }

    private ScrollView buildControlPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(theme.bg);
        scroll.setFillViewport(true);

        controlRoot = new LinearLayout(this);
        LinearLayout root = controlRoot;
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(22), dp(18), dp(24));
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

        // Moonlight LED selection (Auto rotate vs fixed LED 0..3)
        LinearLayout moonLedCard = new LinearLayout(this);
        moonLedCard.setOrientation(LinearLayout.VERTICAL);
        moonLedCard.setPadding(dp(16), dp(12), dp(16), dp(14));
        moonLedCard.setBackground(rRect(theme.surface, 6, 6));

        TextView mTitle = new TextView(this);
        mTitle.setText("月光点亮灯珠");
        mTitle.setTextSize(15);
        mTitle.setTextColor(theme.onSurface);
        moonLedCard.addView(mTitle);

        TextView mSub = new TextView(this);
        mSub.setText("自动模式每次开启月光依次轮换四颗灯珠，均衡寿命");
        mSub.setTextSize(12);
        mSub.setTextColor(theme.onSurfaceMuted);
        moonLedCard.addView(mSub);

        LinearLayout mSeg = new LinearLayout(this);
        mSeg.setOrientation(LinearLayout.HORIZONTAL);
        mSeg.setPadding(dp(4), dp(4), dp(4), dp(4));
        mSeg.setBackground(pill(theme.surfaceHigh));
        LinearLayout.LayoutParams mSegLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(40));
        mSegLp.topMargin = dp(10);
        String[] ledLabels = {"自动", "#0", "#1", "#2", "#3"};
        final int[] ledModes = {4, 0, 1, 2, 3};
        for (int i = 0; i < 5; i++) {
            final int mode = ledModes[i];
            Button mb = new Button(this);
            mb.setAllCaps(false);
            mb.setStateListAnimator(null);
            mb.setText(ledLabels[i]);
            mb.setTextSize(12);
            mb.setPadding(0, 0, 0, 0);
            moonLedBtns[i] = mb;
            mb.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { ctrl.setMoonLedMode(mode); }
            });
            mSeg.addView(mb, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        }
        moonLedCard.addView(mSeg, mSegLp);
        root.addView(moonLedCard);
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
        return scroll;
    }

    private ScrollView buildMorePage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(theme.bg);
        scroll.setFillViewport(true);

        moreRoot = new LinearLayout(this);
        LinearLayout root = moreRoot;
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(22), dp(18), dp(24));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("系统与关于");
        title.setTextColor(theme.onSurface);
        title.setTextSize(28);
        title.setTypeface(null, Typeface.BOLD);
        title.setLetterSpacing(-0.02f);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tLp.leftMargin = dp(4);
        tLp.bottomMargin = dp(8);
        root.addView(title, tLp);

        // Section: System Takeover
        root.addView(sectionHeader("系统接管"));
        swTakeover = new Switch(this);
        root.addView(toggleRow(Icons.SHIELD, theme.primary, "接管系统手电筒",
                "关闭后立即恢复系统原生控制中心与快捷键，无需重启",
                swTakeover, 22, 6, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean c) {
                        if (!updatingUi) {
                            ctrl.setTakeoverEnabled(c);
                            Toast.makeText(MainActivity.this,
                                    c ? "已开启无级手电系统接管" : "已恢复原生系统手电筒",
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                }));
        root.addView(gap());

        swPowerOff = new Switch(this);
        root.addView(toggleRow(Icons.POWER, theme.primary, "息屏按电源键关闭",
                "黑屏状态下按电源键自动关闭手电筒",
                swPowerOff, 6, 22, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean c) {
                        if (!updatingUi) ctrl.setPowerBtnOff(c);
                    }
                }));

        // Section: Tools
        root.addView(sectionHeader("工具"));
        root.addView(navRow(Icons.LAB, theme.primary, "灯珠实验室", "单独控制四路 torch_0..3 纯直流输出",
                22, 6, new Runnable() {
                    @Override public void run() { startActivity(new Intent(MainActivity.this, LabActivity.class)); }
                }));
        root.addView(gap());
        root.addView(navRow(Icons.SLIDER, theme.moon, "浮窗调光条预览", "体验控制中心磁贴弹出的底部面板",
                6, 6, new Runnable() {
                    @Override public void run() { startActivity(new Intent(MainActivity.this, OverlaySliderActivity.class)); }
                }));
        root.addView(gap());
        root.addView(navRow(Icons.REFRESH, theme.ok, "环境与权限检查", "查看 Root / LSPosed 状态并重启系统界面",
                6, 22, new Runnable() {
                    @Override public void run() {
                        Intent i = new Intent(MainActivity.this, SetupActivity.class);
                        i.putExtra("force", true);
                        startActivity(i);
                    }
                }));

        // Section: Updates & About
        root.addView(sectionHeader("更新与关于"));
        LinearLayout updCard = new LinearLayout(this);
        updCard.setOrientation(LinearLayout.VERTICAL);
        updCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        updCard.setBackground(rRect(theme.surface, 22, 6));

        LinearLayout updTop = new LinearLayout(this);
        updTop.setOrientation(LinearLayout.HORIZONTAL);
        updTop.setGravity(Gravity.CENTER_VERTICAL);
        updTop.addView(iconBadge(Icons.DOWNLOAD, theme.primary), new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout uCol = new LinearLayout(this);
        uCol.setOrientation(LinearLayout.VERTICAL);
        tvUpdateStatus = new TextView(this);
        tvUpdateStatus.setText("当前版本 " + APP_VERSION);
        tvUpdateStatus.setTextSize(15);
        tvUpdateStatus.setTextColor(theme.onSurface);
        uCol.addView(tvUpdateStatus);
        tvUpdateSub = new TextView(this);
        tvUpdateSub.setText("点击右侧检查 GitHub Releases 最新版本");
        tvUpdateSub.setTextSize(12);
        tvUpdateSub.setTextColor(theme.onSurfaceMuted);
        uCol.addView(tvUpdateSub);
        LinearLayout.LayoutParams ucLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        ucLp.leftMargin = dp(14);
        ucLp.rightMargin = dp(8);
        updTop.addView(uCol, ucLp);

        Button btnCheck = new Button(this);
        btnCheck.setAllCaps(false);
        btnCheck.setStateListAnimator(null);
        btnCheck.setText("检查更新");
        btnCheck.setTextSize(12);
        btnCheck.setTextColor(theme.onPrimaryContainer);
        btnCheck.setBackground(pill(theme.primaryContainer));
        btnCheck.setPadding(dp(14), 0, dp(14), 0);
        btnCheck.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { checkUpdates(); }
        });
        updTop.addView(btnCheck, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)));
        updCard.addView(updTop);

        btnDownloadUpdate = new Button(this);
        btnDownloadUpdate.setAllCaps(false);
        btnDownloadUpdate.setStateListAnimator(null);
        btnDownloadUpdate.setText("前往 GitHub 下载新版 APK");
        btnDownloadUpdate.setTextSize(13);
        btnDownloadUpdate.setTextColor(theme.onPrimary);
        btnDownloadUpdate.setBackground(pill(theme.primary));
        btnDownloadUpdate.setVisibility(View.GONE);
        btnDownloadUpdate.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openUrl(latestDownloadUrl); }
        });
        LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(40));
        dlLp.topMargin = dp(12);
        updCard.addView(btnDownloadUpdate, dlLp);
        root.addView(updCard);
        root.addView(gap());

        root.addView(navRow(Icons.INFO, theme.primary, "GitHub 开源仓库",
                "Xstars3279/iqoo13-torch-stepless · MIT 协议", 6, 6, new Runnable() {
                    @Override public void run() { openUrl(REPO_URL); }
                }));
        root.addView(gap());

        LinearLayout devCard = new LinearLayout(this);
        devCard.setOrientation(LinearLayout.VERTICAL);
        devCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        devCard.setBackground(rRect(theme.surface, 6, 22));
        TextView devT = new TextView(this);
        devT.setText("设备与驱动");
        devT.setTextSize(15);
        devT.setTextColor(theme.onSurface);
        devCard.addView(devT);
        TextView devS = new TextView(this);
        devS.setText("iQOO 13 (PD2408 / V2408A) · 高通 PM8550 闪光灯驱动\n纯用户态实现，不修改任何系统分区；停用模块或关闭接管即可完全还原");
        devS.setTextSize(12);
        devS.setTextColor(theme.onSurfaceMuted);
        devS.setLineSpacing(dp(3), 1f);
        devCard.addView(devS);
        root.addView(devCard);

        return scroll;
    }

    private static int[] parseVer(String v) {
        int[] res = {0, 0, 0};
        if (v == null) return res;
        String clean = v.trim();
        if (clean.startsWith("v") || clean.startsWith("V")) clean = clean.substring(1);
        int dash = clean.indexOf('-');
        if (dash >= 0) clean = clean.substring(0, dash);
        String[] parts = clean.split("\\.");
        for (int i = 0; i < Math.min(3, parts.length); i++) {
            try { res[i] = Integer.parseInt(parts[i].replaceAll("[^0-9]", "")); } catch (Throwable ignored) {}
        }
        return res;
    }

    private static boolean isNewerVersion(String remote, String local) {
        int[] r = parseVer(remote);
        int[] l = parseVer(local);
        for (int i = 0; i < 3; i++) {
            if (r[i] != l[i]) return r[i] > l[i];
        }
        return false;
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable t) {
            Toast.makeText(this, "无法打开浏览器", Toast.LENGTH_SHORT).show();
        }
    }

    private void checkUpdates() {
        tvUpdateStatus.setText("正在检查更新...");
        tvUpdateSub.setText("正在连接 GitHub Releases API");
        btnDownloadUpdate.setVisibility(View.GONE);
        netIo.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    HttpURLConnection conn = (HttpURLConnection) new URL(RELEASE_API).openConnection();
                    conn.setConnectTimeout(6000);
                    conn.setReadTimeout(6000);
                    conn.setRequestProperty("Accept", "application/vnd.github+json");
                    conn.setRequestProperty("User-Agent", "TorchStepless-Android");
                    int code = conn.getResponseCode();
                    if (code != 200) throw new RuntimeException("HTTP " + code);
                    BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                    br.close();
                    JSONObject obj = new JSONObject(sb.toString());
                    final String tag = obj.optString("tag_name", APP_VERSION);
                    final String html = obj.optString("html_url", REPO_URL + "/releases");
                    final String body = obj.optString("body", "").replace("\r", "").trim();
                    final boolean hasNew = isNewerVersion(tag, APP_VERSION);
                    ui.post(new Runnable() {
                        @Override public void run() {
                            latestDownloadUrl = html;
                            if (hasNew) {
                                tvUpdateStatus.setText("发现新版本 " + tag);
                                tvUpdateSub.setText(body.isEmpty() ? "点击下方按钮前往下载更新" : body);
                                btnDownloadUpdate.setVisibility(View.VISIBLE);
                            } else {
                                tvUpdateStatus.setText("已是最新版本 (" + APP_VERSION + ")");
                                tvUpdateSub.setText("线上最新版本为 " + tag + "，无需更新");
                            }
                        }
                    });
                } catch (final Throwable e) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            tvUpdateStatus.setText("检查更新失败 (" + APP_VERSION + ")");
                            tvUpdateSub.setText("请检查网络连接或稍后重试：" + e.getMessage());
                        }
                    });
                }
            }
        });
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
            swPowerOff.setChecked(ctrl.powerBtnOff);
            swTakeover.setChecked(ctrl.takeoverEnabled);

            int[] ledModes = {4, 0, 1, 2, 3};
            for (int i = 0; i < 5; i++) {
                boolean active = (ledModes[i] == ctrl.moonLedMode);
                moonLedBtns[i].setTextColor(active ? theme.onPrimary : theme.onSurfaceMuted);
                moonLedBtns[i].setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
                moonLedBtns[i].setBackground(active ? pill(theme.primary) : null);
            }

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

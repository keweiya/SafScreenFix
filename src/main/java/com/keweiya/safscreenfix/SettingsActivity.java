package com.keweiya.safscreenfix;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Redesigned HyperOS-inspired Settings UI.
 * No LAUNCHER icon; reachable via LSPosed long-press "模块设置" (MODULE_SETTINGS) or am start.
 */
public final class SettingsActivity extends Activity implements SettingsStore.Listener {
    private SettingsStore store;
    private UiKit.Palette p;

    private LinearLayout body;
    private LinearLayout statusBanner;
    private UiKit.StatusDot statusDot;
    private TextView statusTitle;
    private TextView statusSub;
    private FrameLayout syncBtn;
    private UiKit.GlyphView syncIcon;

    private UiKit.PillSwitch safSwitch;
    private UiKit.PillSwitch captureSwitch;
    private TextView excludedBadge;
    private TextView excludedSubtitle;
    private LinearLayout excludedChipBox;
    private View excludedDivider;

    private boolean rendering;
    private boolean firstRender = true;
    private volatile List<ExcludedAppsSheet.AppItem> appCache;

    @Override protected void onCreate(Bundle savedInstanceState) {
        boolean dark = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        setTheme(dark ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(savedInstanceState);

        p = new UiKit.Palette(dark);
        getWindow().setStatusBarColor(p.bg);
        getWindow().setNavigationBarColor(p.bg);
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0
                : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(p.bg);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18), dp(14), dp(18), dp(32));
        scroll.addView(body, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(
                    insets.getSystemWindowInsetLeft(),
                    insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(),
                    insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });

        buildHeader();
        buildStatusBanner();
        buildFeatureSection();
        buildExclusionSection();
        buildInfoSection();

        setContentView(root);
        root.requestApplyInsets();

        store = SettingsStore.get(this);
        safSwitch.setOnCheckedChangeListener((sw, checked) -> {
            if (!rendering) store.setSafFix(checked);
        });
        captureSwitch.setOnCheckedChangeListener((sw, checked) -> {
            if (!rendering) store.setCaptureAuto(checked);
        });

        // Preload installed apps on background thread so opening exclusion sheet is instant
        new Thread(() -> appCache = ExcludedAppsSheet.loadInstalledApps(getApplicationContext()),
                "preload-apps").start();
    }

    private void buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), dp(10), dp(4), dp(14));

        // Left: title & subtle version pill
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(this);
        title.setText("SAF 与录屏修复");
        title.setTextColor(p.textPrimary);
        title.setTextSize(28);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setLetterSpacing(-0.02f);
        left.addView(title);

        LinearLayout subRow = new LinearLayout(this);
        subRow.setOrientation(LinearLayout.HORIZONTAL);
        subRow.setGravity(Gravity.CENTER_VERTICAL);
        subRow.setPadding(0, dp(4), 0, 0);

        TextView verPill = new TextView(this);
        verPill.setText("v1.1.0");
        verPill.setTextColor(p.accent);
        verPill.setTextSize(11.5f);
        verPill.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        verPill.setBackground(UiKit.rounded(p.accentSoft, dpf(7)));
        verPill.setPadding(dp(7), dp(2), dp(7), dp(2));
        subRow.addView(verPill);

        TextView apiTag = new TextView(this);
        apiTag.setText("LSPosed API 102 · 无桌面图标");
        apiTag.setTextColor(p.textSecondary);
        apiTag.setTextSize(12.5f);
        apiTag.setPadding(dp(8), 0, 0, 0);
        subRow.addView(apiTag);

        left.addView(subRow);
        header.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        body.addView(header);
    }

    private void buildStatusBanner() {
        statusBanner = new LinearLayout(this);
        statusBanner.setOrientation(LinearLayout.HORIZONTAL);
        statusBanner.setGravity(Gravity.CENTER_VERTICAL);
        statusBanner.setPadding(dp(16), dp(14), dp(14), dp(14));
        statusBanner.setBackground(UiKit.roundedStroke(p.card, dpf(20), 1, p.stroke));

        // Left circular icon badge with dot
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(UiKit.rounded(p.greenSoft, dpf(14)));
        statusDot = new UiKit.StatusDot(this, p.green, 10);
        FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dotLp.gravity = Gravity.CENTER;
        badge.addView(statusDot, dotLp);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        badgeLp.rightMargin = dp(13);
        statusBanner.addView(badge, badgeLp);
        statusBanner.setTag(badge);

        // Center status text
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        statusTitle = new TextView(this);
        statusTitle.setText("正在连接配置服务");
        statusTitle.setTextColor(p.textPrimary);
        statusTitle.setTextSize(15.5f);
        statusTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        col.addView(statusTitle);

        statusSub = new TextView(this);
        statusSub.setText("读取 LSPosed 远程偏好中…");
        statusSub.setTextColor(p.textSecondary);
        statusSub.setTextSize(12.5f);
        statusSub.setPadding(0, dp(2), 0, 0);
        col.addView(statusSub);

        statusBanner.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Right compact refresh icon button
        syncBtn = new FrameLayout(this);
        syncBtn.setBackground(UiKit.rippleRounded(p.chipBg, p.ripple, dpf(18)));
        syncBtn.setContentDescription("同步配置");
        syncBtn.setOnClickListener(v -> {
            v.animate().rotationBy(360f).setDuration(380).start();
            store.retrySync();
        });
        syncIcon = new UiKit.GlyphView(this, UiKit.Glyph.SYNC, p.textSecondary, 18);
        FrameLayout.LayoutParams siLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        siLp.gravity = Gravity.CENTER;
        syncBtn.addView(syncIcon, siLp);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        sbLp.leftMargin = dp(10);
        statusBanner.addView(syncBtn, sbLp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(20);
        body.addView(statusBanner, lp);
    }

    private void buildFeatureSection() {
        addSectionLabel("核心功能");

        LinearLayout card = makeCard();

        // Row 1: SAF folder picker fix
        safSwitch = new UiKit.PillSwitch(this, p.accent, p.switchOffTrack);
        LinearLayout safRow = makeToggleRow(
                UiKit.Glyph.FOLDER,
                p.accent,
                p.accentSoft,
                "修复 SAF 文件夹选择",
                "解除 Android 17 目录误拦截，保留 data / obb 隐私保护",
                safSwitch);
        card.addView(safRow);

        card.addView(makeInsetDivider());

        // Row 2: MediaProjection auto consent
        captureSwitch = new UiKit.PillSwitch(this, p.accent, p.switchOffTrack);
        LinearLayout capRow = makeToggleRow(
                UiKit.Glyph.SCREEN,
                p.green,
                p.greenSoft,
                "免确认屏幕录制",
                "自动同意整屏录制弹窗，锁屏状态下仍保留确认",
                captureSwitch);
        card.addView(capRow);

        body.addView(card, cardLayoutParams());
    }

    private void buildExclusionSection() {
        addSectionLabel("录屏排除名单");

        LinearLayout card = makeCard();

        // Main entry row
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(15), dp(16), dp(15));
        row.setBackground(UiKit.rippleTransparent(p.ripple, dpf(20)));
        row.setOnClickListener(v -> openExcludedPicker());

        // Icon badge
        FrameLayout iconWrap = makeIconBadge(UiKit.Glyph.SHIELD_CHECK, p.amber, p.amberSoft);
        LinearLayout.LayoutParams iwLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        iwLp.rightMargin = dp(13);
        row.addView(iconWrap, iwLp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(this);
        title.setText("不自动同意的应用");
        title.setTextColor(p.textPrimary);
        title.setTextSize(15.5f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        col.addView(title);

        excludedSubtitle = new TextView(this);
        excludedSubtitle.setText("全部应用均自动同意，点此按包名排除");
        excludedSubtitle.setTextColor(p.textSecondary);
        excludedSubtitle.setTextSize(12.5f);
        excludedSubtitle.setPadding(0, dp(2), 0, 0);
        col.addView(excludedSubtitle);

        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        excludedBadge = new TextView(this);
        excludedBadge.setText("0 个");
        excludedBadge.setTextSize(12.5f);
        excludedBadge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        excludedBadge.setTextColor(p.textSecondary);
        excludedBadge.setBackground(UiKit.rounded(p.chipBg, dpf(10)));
        excludedBadge.setPadding(dp(9), dp(4), dp(9), dp(4));
        LinearLayout.LayoutParams ebLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ebLp.leftMargin = dp(8);
        ebLp.rightMargin = dp(6);
        row.addView(excludedBadge, ebLp);

        UiKit.GlyphView chevron = new UiKit.GlyphView(this, UiKit.Glyph.CHEVRON, p.textMuted, 18);
        row.addView(chevron);
        card.addView(row);

        // Expandable preview list of excluded apps (only shown when > 0 excluded)
        excludedDivider = makeInsetDivider();
        excludedDivider.setVisibility(View.GONE);
        card.addView(excludedDivider);

        excludedChipBox = new LinearLayout(this);
        excludedChipBox.setOrientation(LinearLayout.VERTICAL);
        excludedChipBox.setPadding(dp(16), dp(8), dp(16), dp(12));
        excludedChipBox.setVisibility(View.GONE);
        card.addView(excludedChipBox);

        body.addView(card, cardLayoutParams());
    }

    private void buildInfoSection() {
        addSectionLabel("作用域与说明");

        LinearLayout card = makeCard();
        card.setPadding(dp(16), dp(14), dp(16), dp(14));

        // Scope rows
        card.addView(makeScopeRow("外部存储", "com.android.externalstorage", "SAF 修复"));
        View sep = new View(this);
        sep.setBackgroundColor(p.divider);
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        sepLp.setMargins(0, dp(10), 0, dp(10));
        card.addView(sep, sepLp);
        card.addView(makeScopeRow("系统界面", "com.android.systemui", "录屏授权"));

        View sep2 = new View(this);
        sep2.setBackgroundColor(p.divider);
        LinearLayout.LayoutParams sep2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        sep2Lp.setMargins(0, dp(12), 0, dp(10));
        card.addView(sep2, sep2Lp);

        LinearLayout noteRow = new LinearLayout(this);
        noteRow.setOrientation(LinearLayout.HORIZONTAL);
        noteRow.setGravity(Gravity.TOP);

        UiKit.GlyphView infoIcon = new UiKit.GlyphView(this, UiKit.Glyph.INFO, p.textMuted, 16);
        LinearLayout.LayoutParams iiLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        iiLp.topMargin = dp(2);
        iiLp.rightMargin = dp(8);
        noteRow.addView(infoIcon, iiLp);

        TextView note = new TextView(this);
        note.setText("开关修改会即时推送到目标进程，通常无需重启。可在 LSPosed 管理器长按模块 →「模块设置」随时进入本页；本模块不联网、不申请存储权限。");
        note.setTextColor(p.textSecondary);
        note.setTextSize(12.5f);
        note.setLineSpacing(dpf(3), 1f);
        noteRow.addView(note, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(noteRow);

        body.addView(card, cardLayoutParams());
    }

    private LinearLayout makeToggleRow(UiKit.Glyph glyph, int iconColor, int badgeBg,
            String titleText, String descText, UiKit.PillSwitch sw) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(15), dp(16), dp(15));
        row.setBackground(UiKit.rippleTransparent(p.ripple, dpf(16)));
        row.setOnClickListener(v -> sw.toggle());

        FrameLayout badge = makeIconBadge(glyph, iconColor, badgeBg);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        bLp.rightMargin = dp(13);
        row.addView(badge, bLp);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(this);
        title.setText(titleText);
        title.setTextColor(p.textPrimary);
        title.setTextSize(15.5f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        textCol.addView(title);

        TextView desc = new TextView(this);
        desc.setText(descText);
        desc.setTextColor(p.textSecondary);
        desc.setTextSize(12.5f);
        desc.setLineSpacing(dpf(2.5f), 1f);
        desc.setPadding(0, dp(3), 0, 0);
        textCol.addView(desc);

        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tcLp.rightMargin = dp(14);
        row.addView(textCol, tcLp);

        row.addView(sw);
        return row;
    }

    private LinearLayout makeScopeRow(String name, String pkg, String role) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);

        TextView n = new TextView(this);
        n.setText(name);
        n.setTextColor(p.textPrimary);
        n.setTextSize(14);
        n.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        left.addView(n);

        TextView pkgView = new TextView(this);
        pkgView.setText(pkg);
        pkgView.setTextColor(p.textMuted);
        pkgView.setTextSize(12);
        pkgView.setTypeface(Typeface.MONOSPACE);
        left.addView(pkgView);

        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView pill = new TextView(this);
        pill.setText(role);
        pill.setTextColor(p.textSecondary);
        pill.setTextSize(11.5f);
        pill.setBackground(UiKit.rounded(p.chipBg, dpf(8)));
        pill.setPadding(dp(9), dp(4), dp(9), dp(4));
        row.addView(pill);

        return row;
    }

    private FrameLayout makeIconBadge(UiKit.Glyph glyph, int iconColor, int bgColor) {
        FrameLayout box = new FrameLayout(this);
        box.setBackground(UiKit.rounded(bgColor, dpf(13)));
        UiKit.GlyphView g = new UiKit.GlyphView(this, glyph, iconColor, 20);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        box.addView(g, lp);
        return box;
    }

    private void addSectionLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(p.textSecondary);
        tv.setTextSize(13);
        tv.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        tv.setPadding(dp(8), 0, dp(8), dp(8));
        body.addView(tv);
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.roundedStroke(p.card, dpf(20), 1, p.stroke));
        card.setClipToOutline(true);
        return card;
    }

    private LinearLayout.LayoutParams cardLayoutParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(20);
        return lp;
    }

    private View makeInsetDivider() {
        View line = new View(this);
        line.setBackgroundColor(p.divider);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.setMargins(dp(69), 0, dp(16), 0);
        line.setLayoutParams(lp);
        return line;
    }

    private void openExcludedPicker() {
        ExcludedAppsSheet.show(this, p, appCache, store.getExcludedSnapshot(), selected -> {
            store.setExcluded(selected);
        });
    }

    @Override protected void onStart() {
        super.onStart();
        store.addListener(this);
    }

    @Override protected void onStop() {
        store.removeListener(this);
        super.onStop();
    }

    @Override public void onStateChanged(SettingsStore.State state) {
        rendering = true;
        safSwitch.setCheckedSilent(state.safFix, !firstRender);
        captureSwitch.setCheckedSilent(state.captureAuto, !firstRender);
        firstRender = false;
        rendering = false;

        safSwitch.setEnabled(!state.busy);
        captureSwitch.setEnabled(!state.busy);
        syncBtn.setEnabled(!state.busy);

        FrameLayout badge = (FrameLayout) statusBanner.getTag();
        if (state.connected) {
            statusDot.setColor(p.green);
            badge.setBackground(UiKit.rounded(p.greenSoft, dpf(14)));
            statusTitle.setText("已连接 · " + state.frameworkInfo);
        } else {
            statusDot.setColor(p.amber);
            badge.setBackground(UiKit.rounded(p.amberSoft, dpf(14)));
            statusTitle.setText("未连接 LSPosed 服务");
        }
        statusSub.setText(state.message);

        renderExcluded(state.excluded, state.captureAuto);
    }

    private void renderExcluded(Set<String> excluded, boolean captureAuto) {
        int count = excluded == null ? 0 : excluded.size();
        if (count == 0) {
            excludedBadge.setText("0 个");
            excludedBadge.setTextColor(p.textSecondary);
            excludedBadge.setBackground(UiKit.rounded(p.chipBg, dpf(10)));
            excludedSubtitle.setText(captureAuto
                    ? "全部应用均自动同意，点此按包名排除"
                    : "自动同意已关闭，名单将在重新开启后生效");
            excludedDivider.setVisibility(View.GONE);
            excludedChipBox.setVisibility(View.GONE);
            excludedChipBox.removeAllViews();
            return;
        }

        excludedBadge.setText(count + " 个");
        excludedBadge.setTextColor(p.accent);
        excludedBadge.setBackground(UiKit.rounded(p.accentSoft, dpf(10)));
        excludedSubtitle.setText(captureAuto
                ? "以下应用请求录屏时仍弹出系统确认框"
                : "自动同意已关闭，以下名单暂不生效");
        excludedDivider.setVisibility(View.VISIBLE);
        excludedChipBox.setVisibility(View.VISIBLE);
        excludedChipBox.removeAllViews();

        PackageManager pm = getPackageManager();
        int shown = 0;
        int limit = 5;
        for (String pkg : excluded) {
            if (shown >= limit) break;
            String label = resolveLabel(pm, pkg);
            excludedChipBox.addView(makeExcludedTagRow(label, pkg));
            shown++;
        }
        if (count > limit) {
            TextView more = new TextView(this);
            more.setText("还有 " + (count - limit) + " 个应用，点击上方查看全部");
            more.setTextColor(p.accent);
            more.setTextSize(12.5f);
            more.setPadding(dp(4), dp(6), dp(4), dp(2));
            more.setOnClickListener(v -> openExcludedPicker());
            excludedChipBox.addView(more);
        }
    }

    private LinearLayout makeExcludedTagRow(String label, String pkg) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(UiKit.rounded(p.cardElevated, dpf(12)));
        row.setPadding(dp(12), dp(8), dp(8), dp(8));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView name = new TextView(this);
        name.setText(label);
        name.setTextColor(p.textPrimary);
        name.setTextSize(13.5f);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(name);

        TextView pkgTv = new TextView(this);
        pkgTv.setText(pkg);
        pkgTv.setTextColor(p.textMuted);
        pkgTv.setTextSize(11.5f);
        pkgTv.setSingleLine(true);
        pkgTv.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(pkgTv);

        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout rmBtn = new FrameLayout(this);
        rmBtn.setBackground(UiKit.rippleTransparent(p.ripple, dpf(14)));
        rmBtn.setContentDescription("移除排除");
        rmBtn.setOnClickListener(v -> store.toggleExcluded(pkg, false));
        UiKit.GlyphView x = new UiKit.GlyphView(this, UiKit.Glyph.CLOSE, p.textMuted, 15);
        FrameLayout.LayoutParams xLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        xLp.gravity = Gravity.CENTER;
        rmBtn.addView(x, xLp);
        row.addView(rmBtn, new LinearLayout.LayoutParams(dp(28), dp(28)));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        row.setLayoutParams(lp);
        return row;
    }

    private String resolveLabel(PackageManager pm, String pkg) {
        try {
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            CharSequence cs = info.loadLabel(pm);
            if (cs != null && cs.length() > 0) return cs.toString().trim();
        } catch (Throwable ignored) {}
        return pkg;
    }

    private int dp(float value) {
        return UiKit.dp(this, value);
    }

    private float dpf(float value) {
        return UiKit.dpf(this, value);
    }
}

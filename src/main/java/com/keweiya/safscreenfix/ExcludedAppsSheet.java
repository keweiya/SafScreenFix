package com.keweiya.safscreenfix;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-height bottom-sheet style app exclusion picker with live search, real app icons,
 * system-app filter toggle, selected-first sorting, and custom PillSwitch rows.
 */
final class ExcludedAppsSheet {

    interface Callback {
        void onConfirm(Set<String> selectedPackages);
    }

    static final class AppItem {
        final String label;
        final String labelLower;
        final String packageName;
        final String pkgLower;
        final boolean isSystem;

        AppItem(String label, String packageName, boolean isSystem) {
            this.label = label;
            this.labelLower = label.toLowerCase(Locale.ROOT);
            this.packageName = packageName;
            this.pkgLower = packageName.toLowerCase(Locale.ROOT);
            this.isSystem = isSystem;
        }
    }

    private final Activity activity;
    private final UiKit.Palette p;
    private final Set<String> selected;
    private final Callback callback;
    private final PackageManager pm;
    private final LruCache<String, Drawable> iconCache = new LruCache<>(96);
    private final ExecutorService iconLoader = Executors.newFixedThreadPool(2);

    private List<AppItem> allApps = new ArrayList<>();
    private List<AppItem> visibleApps = new ArrayList<>();
    private boolean showSystem = false;
    private String query = "";

    private Dialog dialog;
    private TextView countBadge;
    private TextView clearBtn;
    private TextView systemChip;
    private TextView emptyView;
    private ProgressBar loadingView;
    private ListView listView;
    private AppAdapter adapter;

    static void show(Activity activity, UiKit.Palette palette, List<AppItem> preloaded,
            Set<String> initialSelected, Callback callback) {
        new ExcludedAppsSheet(activity, palette, preloaded, initialSelected, callback).open();
    }

    static List<AppItem> loadInstalledApps(Context context) {
        PackageManager pm = context.getPackageManager();
        String selfPkg = context.getPackageName();
        List<ApplicationInfo> raw = pm.getInstalledApplications(0);
        List<AppItem> list = new ArrayList<>(raw.size());
        Set<String> seen = new HashSet<>();
        for (ApplicationInfo info : raw) {
            if (info.packageName.equals(selfPkg)) continue;
            if (!seen.add(info.packageName)) continue;
            CharSequence cs = info.loadLabel(pm);
            String label = cs == null ? info.packageName : cs.toString().trim();
            if (label.isEmpty()) label = info.packageName;
            boolean sys = (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && (info.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
            list.add(new AppItem(label, info.packageName, sys));
        }
        return list;
    }

    private ExcludedAppsSheet(Activity activity, UiKit.Palette p, List<AppItem> preloaded,
            Set<String> initialSelected, Callback callback) {
        this.activity = activity;
        this.p = p;
        this.selected = new TreeSet<>(initialSelected);
        this.callback = callback;
        this.pm = activity.getPackageManager();
        if (preloaded != null) {
            this.allApps = new ArrayList<>(preloaded);
        }
    }

    private void open() {
        dialog = new Dialog(activity, android.R.style.Theme_Material_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setOnDismissListener(d -> iconLoader.shutdownNow());

        // Outer dim scrim container
        FrameLayout scrim = new FrameLayout(activity);
        scrim.setBackgroundColor(Color.argb(p.dark ? 150 : 110, 0, 0, 0));
        scrim.setOnClickListener(v -> dialog.dismiss());

        // Sheet card anchored at bottom
        LinearLayout sheet = new LinearLayout(activity);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable sheetBg = new GradientDrawable();
        sheetBg.setColor(p.bg);
        float topR = UiKit.dpf(activity, 26);
        sheetBg.setCornerRadii(new float[] {topR, topR, topR, topR, 0, 0, 0, 0});
        sheet.setBackground(sheetBg);
        sheet.setClickable(true);

        int screenH = activity.getResources().getDisplayMetrics().heightPixels;
        FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(screenH * 0.86f));
        sheetLp.gravity = Gravity.BOTTOM;
        scrim.addView(sheet, sheetLp);

        // Handle pill
        View handle = new View(activity);
        handle.setBackground(UiKit.rounded(p.divider, UiKit.dpf(activity, 2.5f)));
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(
                UiKit.dp(activity, 38), UiKit.dp(activity, 4.5f));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.topMargin = UiKit.dp(activity, 10);
        handleLp.bottomMargin = UiKit.dp(activity, 6);
        sheet.addView(handle, handleLp);

        // Top bar: title + count pill + close button
        LinearLayout topBar = new LinearLayout(activity);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(UiKit.dp(activity, 20), UiKit.dp(activity, 8),
                UiKit.dp(activity, 14), UiKit.dp(activity, 10));

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(activity);
        title.setText("排除录屏自动同意");
        title.setTextColor(p.textPrimary);
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleCol.addView(title);

        TextView subtitle = new TextView(activity);
        subtitle.setText("勾选后的应用请求录屏时仍弹出系统确认框");
        subtitle.setTextColor(p.textSecondary);
        subtitle.setTextSize(12.5f);
        subtitle.setPadding(0, UiKit.dp(activity, 2), 0, 0);
        titleCol.addView(subtitle);
        topBar.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Close button
        FrameLayout closeBtn = new FrameLayout(activity);
        closeBtn.setBackground(UiKit.rippleRounded(p.chipBg, p.ripple, UiKit.dpf(activity, 18)));
        closeBtn.setOnClickListener(v -> dialog.dismiss());
        UiKit.GlyphView closeIcon = new UiKit.GlyphView(activity, UiKit.Glyph.CLOSE, p.textSecondary, 18);
        FrameLayout.LayoutParams ciLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ciLp.gravity = Gravity.CENTER;
        closeBtn.addView(closeIcon, ciLp);
        topBar.addView(closeBtn, new LinearLayout.LayoutParams(UiKit.dp(activity, 36), UiKit.dp(activity, 36)));
        sheet.addView(topBar);

        // Search box
        LinearLayout searchWrap = new LinearLayout(activity);
        searchWrap.setOrientation(LinearLayout.HORIZONTAL);
        searchWrap.setGravity(Gravity.CENTER_VERTICAL);
        searchWrap.setBackground(UiKit.rounded(p.inputBg, UiKit.dpf(activity, 14)));
        searchWrap.setPadding(UiKit.dp(activity, 14), 0, UiKit.dp(activity, 10), 0);

        UiKit.GlyphView searchIcon = new UiKit.GlyphView(activity, UiKit.Glyph.SEARCH, p.textMuted, 18);
        searchWrap.addView(searchIcon);

        EditText searchInput = new EditText(activity);
        searchInput.setBackground(null);
        searchInput.setHint("搜索应用名称或包名");
        searchInput.setHintTextColor(p.textMuted);
        searchInput.setTextColor(p.textPrimary);
        searchInput.setTextSize(14.5f);
        searchInput.setSingleLine(true);
        searchInput.setPadding(UiKit.dp(activity, 10), UiKit.dp(activity, 11),
                UiKit.dp(activity, 8), UiKit.dp(activity, 11));
        searchWrap.addView(searchInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        UiKit.GlyphView clearSearch = new UiKit.GlyphView(activity, UiKit.Glyph.CLEAR_CIRCLE, p.textMuted, 18);
        clearSearch.setVisibility(View.GONE);
        clearSearch.setOnClickListener(v -> searchInput.setText(""));
        searchWrap.addView(clearSearch);

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                query = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                clearSearch.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
                applyFilter();
            }
        });

        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.setMargins(UiKit.dp(activity, 16), UiKit.dp(activity, 2),
                UiKit.dp(activity, 16), UiKit.dp(activity, 10));
        sheet.addView(searchWrap, swLp);

        // Filter bar: selected count + system toggle chip + clear all
        LinearLayout filterRow = new LinearLayout(activity);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterRow.setGravity(Gravity.CENTER_VERTICAL);
        filterRow.setPadding(UiKit.dp(activity, 16), 0, UiKit.dp(activity, 16), UiKit.dp(activity, 10));

        countBadge = new TextView(activity);
        countBadge.setTextSize(12.5f);
        countBadge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        countBadge.setPadding(UiKit.dp(activity, 10), UiKit.dp(activity, 5),
                UiKit.dp(activity, 10), UiKit.dp(activity, 5));
        filterRow.addView(countBadge);

        View spacer = new View(activity);
        filterRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        clearBtn = new TextView(activity);
        clearBtn.setText("清空已选");
        clearBtn.setTextSize(12.5f);
        clearBtn.setTextColor(p.textSecondary);
        clearBtn.setPadding(UiKit.dp(activity, 10), UiKit.dp(activity, 5),
                UiKit.dp(activity, 10), UiKit.dp(activity, 5));
        clearBtn.setBackground(UiKit.rippleTransparent(p.ripple, UiKit.dpf(activity, 10)));
        clearBtn.setOnClickListener(v -> {
            selected.clear();
            updateFilterBadges();
            adapter.notifyDataSetChanged();
        });
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.rightMargin = UiKit.dp(activity, 6);
        filterRow.addView(clearBtn, cbLp);

        systemChip = new TextView(activity);
        systemChip.setText("显示系统应用");
        systemChip.setTextSize(12.5f);
        systemChip.setPadding(UiKit.dp(activity, 11), UiKit.dp(activity, 5),
                UiKit.dp(activity, 11), UiKit.dp(activity, 5));
        systemChip.setOnClickListener(v -> {
            showSystem = !showSystem;
            updateSystemChip();
            applyFilter();
        });
        filterRow.addView(systemChip);
        sheet.addView(filterRow);

        // Divider
        View topDiv = new View(activity);
        topDiv.setBackgroundColor(p.divider);
        sheet.addView(topDiv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));

        // List area
        FrameLayout listWrap = new FrameLayout(activity);
        listView = new ListView(activity);
        listView.setDivider(new ColorDrawable(p.divider));
        listView.setDividerHeight(1);
        listView.setClipToPadding(false);
        listView.setPadding(0, UiKit.dp(activity, 4), 0, UiKit.dp(activity, 8));
        listView.setBackgroundColor(p.card);
        adapter = new AppAdapter();
        listView.setAdapter(adapter);
        listWrap.addView(listView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        emptyView = new TextView(activity);
        emptyView.setText("没有匹配的应用");
        emptyView.setTextColor(p.textMuted);
        emptyView.setTextSize(14);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setVisibility(View.GONE);
        listWrap.addView(emptyView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        loadingView = new ProgressBar(activity);
        loadingView.setIndeterminate(true);
        FrameLayout.LayoutParams lvLp = new FrameLayout.LayoutParams(
                UiKit.dp(activity, 34), UiKit.dp(activity, 34));
        lvLp.gravity = Gravity.CENTER;
        listWrap.addView(loadingView, lvLp);

        sheet.addView(listWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom action bar
        View bottomDiv = new View(activity);
        bottomDiv.setBackgroundColor(p.divider);
        sheet.addView(bottomDiv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));

        LinearLayout bottomBar = new LinearLayout(activity);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setBackgroundColor(p.card);
        bottomBar.setPadding(UiKit.dp(activity, 16), UiKit.dp(activity, 12),
                UiKit.dp(activity, 16), UiKit.dp(activity, 16));

        TextView cancelBtn = new TextView(activity);
        cancelBtn.setText("取消");
        cancelBtn.setTextColor(p.textPrimary);
        cancelBtn.setTextSize(15);
        cancelBtn.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        cancelBtn.setGravity(Gravity.CENTER);
        cancelBtn.setBackground(UiKit.rippleRounded(p.chipBg, p.ripple, UiKit.dpf(activity, 14)));
        cancelBtn.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(0, UiKit.dp(activity, 48), 1f);
        cancelLp.rightMargin = UiKit.dp(activity, 10);
        bottomBar.addView(cancelBtn, cancelLp);

        TextView confirmBtn = new TextView(activity);
        confirmBtn.setText("保存设置");
        confirmBtn.setTextColor(Color.WHITE);
        confirmBtn.setTextSize(15);
        confirmBtn.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        confirmBtn.setGravity(Gravity.CENTER);
        confirmBtn.setBackground(UiKit.rippleRounded(p.accent, Color.argb(60, 255, 255, 255),
                UiKit.dpf(activity, 14)));
        confirmBtn.setOnClickListener(v -> {
            callback.onConfirm(new TreeSet<>(selected));
            dialog.dismiss();
        });
        bottomBar.addView(confirmBtn, new LinearLayout.LayoutParams(0, UiKit.dp(activity, 48), 1.4f));
        sheet.addView(bottomBar);

        scrim.setOnApplyWindowInsetsListener((view, insets) -> {
            bottomBar.setPadding(UiKit.dp(activity, 16), UiKit.dp(activity, 12),
                    UiKit.dp(activity, 16),
                    UiKit.dp(activity, 14) + insets.getSystemWindowInsetBottom());
            return insets;
        });

        dialog.setContentView(scrim);
        Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            win.setStatusBarColor(Color.TRANSPARENT);
            win.setNavigationBarColor(p.card);
        }

        updateSystemChip();
        updateFilterBadges();
        dialog.show();

        // Smooth bottom-sheet slide-up animation
        sheet.setTranslationY(UiKit.dp(activity, 56));
        sheet.setAlpha(0f);
        sheet.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(220)
                .setInterpolator(new DecelerateInterpolator(1.8f))
                .start();

        if (allApps.isEmpty()) {
            loadingView.setVisibility(View.VISIBLE);
            listView.setVisibility(View.INVISIBLE);
            new Thread(() -> {
                List<AppItem> loaded = loadInstalledApps(activity);
                activity.runOnUiThread(() -> {
                    if (!dialog.isShowing()) return;
                    allApps = loaded;
                    loadingView.setVisibility(View.GONE);
                    listView.setVisibility(View.VISIBLE);
                    applyFilter();
                });
            }, "sheet-app-load").start();
        } else {
            loadingView.setVisibility(View.GONE);
            applyFilter();
        }
    }

    private void updateSystemChip() {
        if (showSystem) {
            systemChip.setTextColor(p.accent);
            systemChip.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            systemChip.setBackground(UiKit.rippleRounded(p.accentSoft, p.accentRipple, UiKit.dpf(activity, 10)));
        } else {
            systemChip.setTextColor(p.textSecondary);
            systemChip.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
            systemChip.setBackground(UiKit.rippleRounded(p.chipBg, p.ripple, UiKit.dpf(activity, 10)));
        }
    }

    private void updateFilterBadges() {
        int n = selected.size();
        if (n == 0) {
            countBadge.setText("未排除任何应用");
            countBadge.setTextColor(p.textSecondary);
            countBadge.setBackground(UiKit.rounded(p.chipBg, UiKit.dpf(activity, 10)));
            clearBtn.setVisibility(View.GONE);
        } else {
            countBadge.setText("已排除 " + n + " 个");
            countBadge.setTextColor(p.accent);
            countBadge.setBackground(UiKit.rounded(p.accentSoft, UiKit.dpf(activity, 10)));
            clearBtn.setVisibility(View.VISIBLE);
        }
    }

    private void applyFilter() {
        List<AppItem> filtered = new ArrayList<>();
        for (AppItem item : allApps) {
            boolean isSel = selected.contains(item.packageName);
            if (item.isSystem && !showSystem && !isSel) continue;
            if (!query.isEmpty() && !item.labelLower.contains(query) && !item.pkgLower.contains(query)) {
                continue;
            }
            filtered.add(item);
        }
        filtered.sort((a, b) -> {
            boolean sa = selected.contains(a.packageName);
            boolean sb = selected.contains(b.packageName);
            if (sa != sb) return sa ? -1 : 1;
            int byLabel = a.label.compareToIgnoreCase(b.label);
            return byLabel != 0 ? byLabel : a.packageName.compareToIgnoreCase(b.packageName);
        });
        visibleApps = filtered;
        adapter.notifyDataSetChanged();
        emptyView.setVisibility(filtered.isEmpty() && loadingView.getVisibility() != View.VISIBLE
                ? View.VISIBLE : View.GONE);
    }

    private void bindIcon(ImageView view, String pkg) {
        view.setTag(pkg);
        Drawable cached = iconCache.get(pkg);
        if (cached != null) {
            view.setImageDrawable(cached);
            return;
        }
        view.setImageDrawable(UiKit.rounded(p.chipBg, UiKit.dpf(activity, 11)));
        if (iconLoader.isShutdown()) return;
        iconLoader.execute(() -> {
            Drawable d;
            try {
                d = pm.getApplicationIcon(pkg);
            } catch (Throwable ignored) {
                return;
            }
            if (d == null) return;
            iconCache.put(pkg, d);
            activity.runOnUiThread(() -> {
                if (pkg.equals(view.getTag())) {
                    view.setImageDrawable(d);
                }
            });
        });
    }

    private final class AppAdapter extends BaseAdapter {
        @Override public int getCount() { return visibleApps.size(); }
        @Override public AppItem getItem(int position) { return visibleApps.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            Holder h;
            if (convertView == null) {
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(UiKit.dp(activity, 16), UiKit.dp(activity, 11),
                        UiKit.dp(activity, 16), UiKit.dp(activity, 11));
                row.setBackground(UiKit.rippleTransparent(p.ripple, 0));

                ImageView icon = new ImageView(activity);
                icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(
                        UiKit.dp(activity, 40), UiKit.dp(activity, 40));
                iLp.rightMargin = UiKit.dp(activity, 13);
                row.addView(icon, iLp);

                LinearLayout textCol = new LinearLayout(activity);
                textCol.setOrientation(LinearLayout.VERTICAL);

                LinearLayout nameRow = new LinearLayout(activity);
                nameRow.setOrientation(LinearLayout.HORIZONTAL);
                nameRow.setGravity(Gravity.CENTER_VERTICAL);

                TextView label = new TextView(activity);
                label.setTextColor(p.textPrimary);
                label.setTextSize(15);
                label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                label.setSingleLine(true);
                label.setEllipsize(TextUtils.TruncateAt.END);
                nameRow.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView sysTag = new TextView(activity);
                sysTag.setText("系统");
                sysTag.setTextSize(10.5f);
                sysTag.setTextColor(p.textMuted);
                sysTag.setBackground(UiKit.rounded(p.chipBg, UiKit.dpf(activity, 5)));
                sysTag.setPadding(UiKit.dp(activity, 5), UiKit.dp(activity, 1),
                        UiKit.dp(activity, 5), UiKit.dp(activity, 1));
                LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                stLp.leftMargin = UiKit.dp(activity, 6);
                nameRow.addView(sysTag, stLp);
                textCol.addView(nameRow);

                TextView pkg = new TextView(activity);
                pkg.setTextColor(p.textSecondary);
                pkg.setTextSize(12);
                pkg.setSingleLine(true);
                pkg.setEllipsize(TextUtils.TruncateAt.END);
                pkg.setPadding(0, UiKit.dp(activity, 2), 0, 0);
                textCol.addView(pkg);

                LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tcLp.rightMargin = UiKit.dp(activity, 12);
                row.addView(textCol, tcLp);

                UiKit.PillSwitch sw = new UiKit.PillSwitch(activity, p.accent, p.switchOffTrack);
                sw.setClickable(false);
                sw.setFocusable(false);
                row.addView(sw);

                h = new Holder(icon, label, pkg, sysTag, sw);
                row.setTag(h);
                convertView = row;
            } else {
                h = (Holder) convertView.getTag();
            }

            AppItem item = visibleApps.get(position);
            h.label.setText(item.label);
            h.pkg.setText(item.packageName);
            h.sysTag.setVisibility(item.isSystem ? View.VISIBLE : View.GONE);
            boolean isChecked = selected.contains(item.packageName);
            h.sw.setCheckedSilent(isChecked, false);
            bindIcon(h.icon, item.packageName);

            convertView.setOnClickListener(v -> {
                boolean next = !selected.contains(item.packageName);
                if (next) selected.add(item.packageName);
                else selected.remove(item.packageName);
                h.sw.setCheckedSilent(next, true);
                updateFilterBadges();
            });
            return convertView;
        }
    }

    private static final class Holder {
        final ImageView icon;
        final TextView label;
        final TextView pkg;
        final TextView sysTag;
        final UiKit.PillSwitch sw;

        Holder(ImageView icon, TextView label, TextView pkg, TextView sysTag, UiKit.PillSwitch sw) {
            this.icon = icon;
            this.label = label;
            this.pkg = pkg;
            this.sysTag = sysTag;
            this.sw = sw;
        }
    }
}

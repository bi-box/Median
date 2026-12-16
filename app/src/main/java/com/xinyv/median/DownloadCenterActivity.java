// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import static com.xinyv.median.ByteFormat.humanBytes;
import static com.xinyv.median.ByteFormat.humanSpeed;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.webkit.CookieManager;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Compact, state-driven download center. No task action is shown unless it is valid for that state. */
public final class DownloadCenterActivity extends Activity {
    private static final String TAG = "DownloadCenterActivity";

    // A completion notification carries the finished task id so the tap goes straight to the
    // file instead of the list; EXTRA_OPEN_SHARE switches that jump to the share chooser.
    public static final String EXTRA_OPEN_ID = "open_id";
    public static final String EXTRA_OPEN_SHARE = "open_share";

    // Palette comes from Theme so this screen follows the same light/dark values as the browser
    // chrome instead of keeping a second, light-only copy of the colours.
    private boolean dark;
    private int BG;
    private int CARD;
    private int TEXT;
    private int MUTED;
    private int PRIMARY;
    private int GREEN;
    private int RED;
    private int AMBER;
    private int LINE;

    private static final int FILTER_ALL = 0;
    private static final int FILTER_ACTIVE = 1;
    private static final int FILTER_COMPLETED = 2;
    private static final int FILTER_PROBLEM = 3;

    private static final int CLEAN_PROBLEMS = 0;
    private static final int CLEAN_COMPLETED = 1;
    private static final int CLEAN_TERMINAL = 2;
    private static final int DOWNLOAD_DIRECTORY_REQUEST = 412;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresher = new Runnable() {
        @Override public void run() { refreshData(); }
    };

    private final HashMap<Long, SystemState> systemStates = new HashMap<Long, SystemState>();
    private final HashMap<Long, Long> previousSystemBytes = new HashMap<Long, Long>();
    private final HashMap<Long, Long> previousSystemTimes = new HashMap<Long, Long>();
    private final Button[] filterButtons = new Button[4];

    private DownloadStore store;
    private DownloadAdapter adapter;
    private TextView summaryTitle;
    private TextView summaryDetail;
    private int filter = FILTER_ALL;
    private boolean resumed;

    // 多选态：长按任意一行进入，行点击切换选中，顶部操作条替换普通头部。选中集合只装屏幕上
    // 可见且被勾中的行 id（refreshData 会剪掉消失的行），确认后逐条走单条删除的同一条路径。
    private boolean selecting;
    private Object predictiveBackCallback;
    private final Set<Long> selectedIds = new HashSet<Long>();
    private View normalHeader;
    private View selectionHeader;
    private TextView selectionTitle;
    private Button selectionDelete;

    private static final class SystemState {
        String status = DownloadStore.STATUS_PENDING;
        int reason;
        long downloadedBytes;
        long totalBytes;
        long bytesPerSecond;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        applyPalette();
        Window window = getWindow();
        window.setStatusBarColor(BG);
        window.setNavigationBarColor(BG);
        // The browser activity stores the user's theme in the shared preference file; reading it
        // here keeps the two screens from disagreeing after the user toggles dark mode.
        int flags = dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 26) flags |= dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        window.getDecorView().setSystemUiVisibility(flags);
        store = new DownloadStore(this);
        setContentView(buildUi());
        registerPredictiveBack();
    }

    private void applyPalette() {
        // The browser stores a tri-state preference (follow system / light / dark); resolving it
        // here keeps the download centre from disagreeing with the chrome after a system
        // appearance change (r2 / finding E-10).
        android.content.SharedPreferences prefs = getSharedPreferences("median_browser_v2", Context.MODE_PRIVATE);
        String mode = ThemeMode.migrate(prefs.contains(ThemeMode.PREF_KEY),
                prefs.getString(ThemeMode.PREF_KEY, null),
                prefs.contains(ThemeMode.LEGACY_PREF_KEY),
                prefs.getBoolean(ThemeMode.LEGACY_PREF_KEY, false));
        dark = ThemeMode.isDark(mode, (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES);
        BG = Theme.background(dark);
        CARD = Theme.card(dark);
        TEXT = Theme.text(dark);
        MUTED = Theme.muted(dark);
        PRIMARY = Theme.accent(dark);
        GREEN = Theme.success(dark);
        RED = Theme.danger(dark);
        AMBER = Theme.warning(dark);
        LINE = Theme.divider(dark);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        refreshData();
        handleOpenIntent();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleOpenIntent();
    }

    /**
     * The extra is consumed on read: a later onResume (rotation, theme change, returning from the
     * viewer) must not reopen the file the user already dismissed.
     */
    private void handleOpenIntent() {
        Intent intent = getIntent();
        if (intent == null || !intent.hasExtra(EXTRA_OPEN_ID)) return;
        long id = intent.getLongExtra(EXTRA_OPEN_ID, 0L);
        boolean share = intent.getBooleanExtra(EXTRA_OPEN_SHARE, false);
        intent.removeExtra(EXTRA_OPEN_ID);
        intent.removeExtra(EXTRA_OPEN_SHARE);
        DownloadStore.Item item = store.get(id);
        if (item == null) { toast(getString(R.string.downloads_toast_file_missing)); return; }
        openFile(item, share);
    }

    @Override protected void onPause() {
        resumed = false;
        handler.removeCallbacks(refresher);
        super.onPause();
    }

    @Override protected void onDestroy() {
        unregisterPredictiveBack();
        super.onDestroy();
    }

    private void registerPredictiveBack() {
        if (Build.VERSION.SDK_INT < 33 || predictiveBackCallback != null) return;
        registerPredictiveBackApi33();
    }

    @android.annotation.TargetApi(33)
    private void registerPredictiveBackApi33() {
        final android.window.OnBackInvokedCallback callback = new android.window.OnBackInvokedCallback() {
            @Override public void onBackInvoked() { handleDownloadBack(); }
        };
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
        predictiveBackCallback = callback;
    }

    private void unregisterPredictiveBack() {
        if (Build.VERSION.SDK_INT < 33 || predictiveBackCallback == null) return;
        try {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                    (android.window.OnBackInvokedCallback) predictiveBackCallback);
        } catch (RuntimeException ignored) {}
        predictiveBackCallback = null;
    }

    /** 多选态下返回键先退出多选（与顶部「取消」同一出口），再退一次才关页面。 */
    // API 33+ 走 registerPredictiveBackApi33()；此处是旧系统回退（AGP 9 lint 不识别平台回调）。
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Override public void onBackPressed() {
        handleDownloadBack();
    }

    private void handleDownloadBack() {
        if (selecting) { exitSelection(); return; }
        if (Build.VERSION.SDK_INT >= 33) {
            finishAfterTransition();
            return;
        }
        super.onBackPressed();
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.addView(buildHeader(), new LinearLayout.LayoutParams(-1, dp(60)));
        root.addView(buildSummary(), new LinearLayout.LayoutParams(-1, dp(58)));
        root.addView(buildFilters(), new LinearLayout.LayoutParams(-1, dp(50)));

        FrameLayout body = new FrameLayout(this);
        ListView list = new ListView(this);
        list.setId(android.R.id.list);
        list.setBackgroundColor(BG);
        list.setDivider(new ColorDrawable(Color.TRANSPARENT));
        list.setDividerHeight(dp(9));
        list.setPadding(dp(12), dp(8), dp(12), dp(22));
        list.setClipToPadding(false);
        list.setVerticalScrollBarEnabled(false);
        adapter = new DownloadAdapter();
        list.setAdapter(adapter);
        body.addView(list, new FrameLayout.LayoutParams(-1, -1));

        // 空态：图标+主文案+一行说明，替代原先孤零零的一行文字（F-16）。
        LinearLayout emptyBox = new LinearLayout(this);
        emptyBox.setOrientation(LinearLayout.VERTICAL);
        emptyBox.setGravity(Gravity.CENTER);
        emptyBox.setId(android.R.id.empty);
        emptyBox.setPadding(dp(24), dp(40), dp(24), dp(40));
        BrowserIconView emptyIcon = new BrowserIconView(this, BrowserIconView.DOWNLOAD);
        emptyIcon.setTintColor(MUTED);
        // 图标仅作装饰，不响应点击。
        emptyIcon.setClickable(false);
        emptyIcon.setFocusable(false);
        emptyBox.addView(emptyIcon, new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView empty = text(getString(R.string.downloads_empty_title), 15, MUTED, Gravity.CENTER);
        empty.setPadding(0, dp(10), 0, 0);
        emptyBox.addView(empty, new LinearLayout.LayoutParams(-2, -2));
        TextView emptyHint = text(getString(R.string.downloads_empty_hint), 12, MUTED, Gravity.CENTER);
        emptyHint.setPadding(0, dp(6), 0, 0);
        emptyBox.addView(emptyHint, new LinearLayout.LayoutParams(-2, -2));
        FrameLayout.LayoutParams emptyParams = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        body.addView(emptyBox, emptyParams);
        list.setEmptyView(emptyBox);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        // Without this the header draws under the status bar and the list under the navigation
        // bar: invisible on a white status bar, obvious the moment the screen turns dark.
        final int basePadding = 0;
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public android.view.WindowInsets onApplyWindowInsets(View view, android.view.WindowInsets insets) {
                int top;
                int bottom;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                    top = bars.top;
                    bottom = bars.bottom;
                } else {
                    top = insets.getSystemWindowInsetTop();
                    bottom = insets.getSystemWindowInsetBottom();
                }
                view.setPadding(basePadding, top, basePadding, bottom);
                return insets;
            }
        });
        root.requestApplyInsets();
        return root;
    }

    private View buildHeader() {
        // 普通头部与多选操作条叠在同一个 60dp 槽位里，按 selecting 切换可见性，页面其余部分不重排。
        FrameLayout holder = new FrameLayout(this);
        normalHeader = buildNormalHeader();
        selectionHeader = buildSelectionHeader();
        selectionHeader.setVisibility(View.GONE);
        holder.addView(normalHeader, new FrameLayout.LayoutParams(-1, -1));
        holder.addView(selectionHeader, new FrameLayout.LayoutParams(-1, -1));
        return holder;
    }

    private View buildNormalHeader() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        // 头部左右内边距不对称，用 setPaddingRelative 保证 RTL 下正确镜像（E-15）。
        bar.setPaddingRelative(dp(8), 0, dp(10), 0);
        bar.setBackgroundColor(CARD);
        bar.setElevation(dp(2));

        // 返回键：旧实现在 48dp 方框里放 32sp 的「‹」文字，字形按字体基线居中——实测比框心低 5dp
        // （P40 Pro / 530dpi：框心 y=251、字形中心 y=267），且框比字形大一圈，看着「框和图案不同心」。
        // 改成画出来的 chevron：图形以 (cx,cy) 为中心绘制，同心是几何保证，不是留白调参。
        FrameLayout backSlot = new FrameLayout(this);
        backSlot.setContentDescription(getString(R.string.chrome_action_back_page));
        backSlot.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { finish(); }
        });
        BrowserIconView backIcon = new BrowserIconView(this, BrowserIconView.CHEVRON);
        // CHEVRON 画的是「›」；转半圈就是返回用的「‹」，而它在 RTL 下会自己镜像，转半圈后仍指向
        // 阅读方向的起点，所以两个方向共用同一个变换。
        backIcon.setRotation(180f);
        backIcon.setTintColor(TEXT);
        backIcon.setClickable(false);
        backIcon.setFocusable(false);
        backIcon.setBackground(rounded(CARD, dp(11), LINE, 1));
        backSlot.addView(backIcon, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));
        bar.addView(backSlot, new LinearLayout.LayoutParams(dp(48), dp(48)));

        TextView title = text(getString(R.string.downloads_title), 21, TEXT, Gravity.CENTER_VERTICAL);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0, -1, 1f));

        Button directory = button(getString(R.string.downloads_action_directory), false, false);
        directory.setContentDescription(getString(R.string.downloads_a11y_directory));
        directory.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                DownloadDirectory.showPickerDialog(DownloadCenterActivity.this, DOWNLOAD_DIRECTORY_REQUEST, dark, null);
            }
        });
        bar.addView(directory, new LinearLayout.LayoutParams(dp(64), dp(38)));

        Button clean = button(getString(R.string.downloads_action_cleanup), false, false);
        clean.setContentDescription(getString(R.string.downloads_a11y_cleanup));
        clean.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showCleanupMenu(); }
        });
        bar.addView(clean, new LinearLayout.LayoutParams(dp(64), dp(38)));
        return bar;
    }

    /** 多选操作条：已选条数（复用清理对话框的「将移除 %1$d 条记录」）＋删除＋取消。 */
    private View buildSelectionHeader() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPaddingRelative(dp(16), 0, dp(10), 0);
        bar.setBackgroundColor(CARD);
        bar.setElevation(dp(2));

        selectionTitle = text("", 14, TEXT, Gravity.CENTER_VERTICAL);
        selectionTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        selectionTitle.setSingleLine(true);
        selectionTitle.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(selectionTitle, new LinearLayout.LayoutParams(0, -1, 1f));

        selectionDelete = button(getString(R.string.downloads_action_delete_file), false, false);
        styleDanger(selectionDelete);
        selectionDelete.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { confirmDeleteSelection(); }
        });
        bar.addView(selectionDelete, new LinearLayout.LayoutParams(dp(72), dp(38)));

        Button cancel = button(getString(R.string.chrome_action_cancel), false, false);
        cancel.setContentDescription(getString(R.string.chrome_action_cancel));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { exitSelection(); }
        });
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(dp(64), dp(38));
        cancelParams.setMarginStart(dp(7));
        bar.addView(cancel, cancelParams);
        return bar;
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == DOWNLOAD_DIRECTORY_REQUEST)
            DownloadDirectory.handlePickerResult(this, resultCode, data, new Runnable() {
                @Override public void run() { refreshData(); }
            });
    }

    private View buildSummary() {
        LinearLayout summary = new LinearLayout(this);
        summary.setOrientation(LinearLayout.VERTICAL);
        summary.setGravity(Gravity.CENTER_VERTICAL);
        summary.setPadding(dp(16), dp(5), dp(16), dp(5));
        summary.setBackgroundColor(CARD);
        summaryTitle = text(getString(R.string.downloads_summary_initial), 14, TEXT, Gravity.START);
        summaryTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        summaryDetail = text(getString(R.string.downloads_summary_space_calculating), 12, MUTED, Gravity.START);
        summaryDetail.setPadding(0, dp(3), 0, 0);
        summary.addView(summaryTitle);
        summary.addView(summaryDetail);
        return summary;
    }

    private View buildFilters() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(6), dp(12), dp(6));
        row.setBackgroundColor(BG);
        for (int i = 0; i < filterButtons.length; i++) {
            final int selected = i;
            Button button = button(filterName(i), true, i == filter);
            button.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    if (filter == selected) return;
                    filter = selected;
                    refreshData();
                }
            });
            filterButtons[i] = button;
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(38), 1f);
            if (i > 0) params.setMarginStart(dp(7));
            row.addView(button, params);
        }
        return row;
    }

    private void refreshData() {
        handler.removeCallbacks(refresher);
        if (!resumed) return;
        List<DownloadStore.Item> all = store.getAll();
        recoverInterruptedTasks(all);
        refreshSystemStates(all);
        ArrayList<DownloadStore.Item> visible = new ArrayList<DownloadStore.Item>();
        int active = 0;
        int paused = 0;
        int completed = 0;
        int problems = 0;
        long speed = 0L;
        long remaining = 0L;
        for (DownloadStore.Item item : all) {
            String status = effectiveStatus(item);
            if (isActiveStatus(status)) {
                active++;
                long taskSpeed = bytesPerSecond(item);
                speed += taskSpeed;
                long total = totalBytes(item);
                long current = downloadedBytes(item);
                if (total > current) remaining += total - current;
            } else if (DownloadStore.STATUS_PAUSED.equals(status)) paused++;
            if (DownloadStore.STATUS_COMPLETED.equals(status)) completed++;
            if (isProblemStatus(status)) problems++;
            if (matchesFilter(status)) visible.add(item);
        }

        summaryTitle.setText(getString(R.string.downloads_summary_active, active) +
                (paused > 0 ? getString(R.string.downloads_summary_paused, paused) : "") +
                getString(R.string.downloads_summary_completed, completed) +
                getString(R.string.downloads_summary_problems, problems));
        String detail = getString(R.string.downloads_summary_space_available, availableStorage());
        if (speed > 0L) {
            detail = getString(R.string.downloads_summary_speed, humanSpeed(speed), detail);
            if (remaining > 0L) detail += getString(R.string.downloads_summary_eta, humanDuration(remaining / speed));
        }
        summaryDetail.setText(detail);
        int[] counts = new int[] { all.size(), active + paused, completed, problems };
        for (int i = 0; i < filterButtons.length; i++) {
            filterButtons[i].setText(filterName(i) + (counts[i] > 0 ? " " + counts[i] : ""));
            styleToggle(filterButtons[i], i == filter);
        }
        pruneSelection(visible);
        adapter.replace(visible);
        if (active > 0) handler.postDelayed(refresher, 1000L);
    }

    /**
     * 选中集合始终等于「屏幕上可见且被勾中」的行：切过滤、任务状态迁移或记录被删后不再可见的 id
     * 一律剪掉，否则确认框里的条数会包含用户已经看不到的记录。剪空则自动退出多选。
     */
    private void pruneSelection(List<DownloadStore.Item> visible) {
        if (!selecting || selectedIds.isEmpty()) return;
        HashSet<Long> present = new HashSet<Long>();
        for (DownloadStore.Item item : visible) present.add(Long.valueOf(item.id));
        if (!selectedIds.retainAll(present)) return;
        if (selectedIds.isEmpty()) { exitSelection(); return; }
        updateSelectionChrome();
    }

    private void enterSelection(long id) {
        selecting = true;
        selectedIds.clear();
        selectedIds.add(Long.valueOf(id));
        applySelectionChrome();
        adapter.notifyDataSetChanged();
    }

    private void exitSelection() {
        if (!selecting && selectedIds.isEmpty()) return;
        selecting = false;
        selectedIds.clear();
        applySelectionChrome();
        adapter.notifyDataSetChanged();
    }

    private void toggleSelection(long id) {
        if (!selecting) return;
        Long key = Long.valueOf(id);
        if (!selectedIds.remove(key)) selectedIds.add(key);
        updateSelectionChrome();
        adapter.notifyDataSetChanged();
    }

    private void applySelectionChrome() {
        if (normalHeader != null) normalHeader.setVisibility(selecting ? View.GONE : View.VISIBLE);
        if (selectionHeader != null) selectionHeader.setVisibility(selecting ? View.VISIBLE : View.GONE);
        updateSelectionChrome();
    }

    private void updateSelectionChrome() {
        if (selectionTitle == null) return;
        int count = selectedIds.size();
        selectionTitle.setText(getString(R.string.downloads_dialog_cleanup_count, count));
        if (selectionDelete == null) return;
        boolean live = DownloadSelectionPolicy.canDelete(selecting, count);
        selectionDelete.setEnabled(live);
        selectionDelete.setAlpha(live ? 1f : 0.45f);
        selectionDelete.setContentDescription(getString(R.string.downloads_a11y_delete_selection, count));
    }

    private void recoverInterruptedTasks(List<DownloadStore.Item> items) {
        long now = System.currentTimeMillis();
        for (DownloadStore.Item item : items) {
            if (!item.isAdaptive() || !DownloadCenterPolicy.isActive(item.status) ||
                    AdaptiveDownloadService.isTaskScheduled(item.id) ||
                    item.updatedAt <= 0L || now - item.updatedAt < 5000L) continue;
            item.status = DownloadStore.STATUS_PAUSED;
            item.reason = getString(R.string.downloads_reason_interrupted);
            item.updatedAt = now;
            store.updateAdaptiveTelemetry(item.id, item.status, item.reason,
                    item.downloadedBytes, item.totalBytes, 0L, null, item.etaSeconds, item.retryCount);
        }
    }

    /** Legacy DownloadManager entries are read in one query. New tasks never enter this path. */
    private void refreshSystemStates(List<DownloadStore.Item> items) {
        ArrayList<Long> idsList = new ArrayList<Long>();
        for (DownloadStore.Item item : items) if (!item.isAdaptive()) idsList.add(Long.valueOf(item.id));
        HashMap<Long, SystemState> next = new HashMap<Long, SystemState>();
        if (!idsList.isEmpty()) {
            long[] ids = new long[idsList.size()];
            for (int i = 0; i < ids.length; i++) ids[i] = idsList.get(i).longValue();
            DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            Cursor cursor = null;
            try {
                cursor = manager == null ? null : manager.query(new DownloadManager.Query().setFilterById(ids));
                long now = SystemClock.elapsedRealtime();
                while (cursor != null && cursor.moveToNext()) {
                    long id = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID));
                    SystemState state = new SystemState();
                    state.status = mapSystemStatus(cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)));
                    state.reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON));
                    state.downloadedBytes = Math.max(0L, cursor.getLong(cursor.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)));
                    state.totalBytes = Math.max(0L, cursor.getLong(cursor.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_TOTAL_SIZE_BYTES)));
                    Long oldBytes = previousSystemBytes.get(Long.valueOf(id));
                    Long oldTime = previousSystemTimes.get(Long.valueOf(id));
                    if (DownloadStore.STATUS_DOWNLOADING.equals(state.status) && oldBytes != null && oldTime != null &&
                            state.downloadedBytes >= oldBytes.longValue() && now - oldTime.longValue() >= 250L) {
                        state.bytesPerSecond = (state.downloadedBytes - oldBytes.longValue()) * 1000L /
                                Math.max(1L, now - oldTime.longValue());
                    }
                    previousSystemBytes.put(Long.valueOf(id), Long.valueOf(state.downloadedBytes));
                    previousSystemTimes.put(Long.valueOf(id), Long.valueOf(now));
                    next.put(Long.valueOf(id), state);
                }
            } catch (RuntimeException ignored) {
                if (BuildConfig.DEBUG) Log.w(TAG, "读取下载状态失败", ignored);
            } finally { if (cursor != null) cursor.close(); }
        }
        systemStates.clear();
        systemStates.putAll(next);
        previousSystemBytes.keySet().retainAll(next.keySet());
        previousSystemTimes.keySet().retainAll(next.keySet());
    }

    private final class DownloadAdapter extends BaseAdapter {
        private final ArrayList<DownloadStore.Item> items = new ArrayList<DownloadStore.Item>();

        void replace(List<DownloadStore.Item> next) {
            items.clear();
            if (next != null) items.addAll(next);
            notifyDataSetChanged();
        }

        @Override public int getCount() { return items.size(); }
        @Override public DownloadStore.Item getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return items.get(position).id; }
        @Override public boolean hasStableIds() { return true; }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            TaskRow row;
            if (convertView == null || !(convertView.getTag() instanceof TaskRow)) {
                row = new TaskRow();
                convertView = row.root;
                convertView.setTag(row);
            } else row = (TaskRow) convertView.getTag();
            row.bind(getItem(position));
            return convertView;
        }
    }

    private final class TaskRow {
        final LinearLayout root;
        final TextView title;
        final TextView badge;
        final ProgressBar progress;
        final TextView telemetry;
        final TextView reason;
        final LinearLayout actions;
        final Button[] actionButtons = new Button[4];

        TaskRow() {
            root = new LinearLayout(DownloadCenterActivity.this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(14), dp(12), dp(14), dp(11));
            root.setBackground(rounded(CARD, dp(14), LINE, 1));
            root.setElevation(dp(1));

            LinearLayout top = new LinearLayout(DownloadCenterActivity.this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.TOP);
            title = text("", 15, TEXT, Gravity.START);
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            top.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
            badge = text("", 11, PRIMARY, Gravity.CENTER);
            badge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            badge.setPadding(dp(9), 0, dp(9), 0);
            LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(-2, dp(25));
            badgeParams.setMarginStart(dp(9));
            top.addView(badge, badgeParams);
            root.addView(top);

            progress = new ProgressBar(DownloadCenterActivity.this, null, android.R.attr.progressBarStyleHorizontal);
            progress.setMax(1000);
            progress.setProgressBackgroundTintList(ColorStateList.valueOf(LINE));
            LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(-1, dp(6));
            progressParams.topMargin = dp(9);
            root.addView(progress, progressParams);

            telemetry = text("", 12, MUTED, Gravity.START);
            telemetry.setPadding(0, dp(7), 0, 0);
            root.addView(telemetry);

            reason = text("", 12, RED, Gravity.START);
            reason.setPadding(0, dp(4), 0, 0);
            reason.setMaxLines(2);
            reason.setEllipsize(TextUtils.TruncateAt.END);
            root.addView(reason);

            actions = new LinearLayout(DownloadCenterActivity.this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setGravity(Gravity.START);
            for (int i = 0; i < actionButtons.length; i++) {
                Button action = button("", false, false);
                action.setVisibility(View.GONE);
                actionButtons[i] = action;
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(35));
                if (i > 0) params.setMarginStart(dp(7));
                actions.addView(action, params);
            }
            LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(-1, -2);
            actionParams.topMargin = dp(9);
            root.addView(actions, actionParams);
        }

        void bind(final DownloadStore.Item item) {
            String status = effectiveStatus(item);
            int color = statusColor(status);
            title.setText(displayName(item));
            badge.setText(statusLabel(status));
            badge.setTextColor(color);
            badge.setBackground(rounded(withAlpha(color, 20), dp(13), withAlpha(color, 52), 1));

            long current = downloadedBytes(item);
            long total = totalBytes(item);
            boolean active = isActiveStatus(status);
            boolean showProgress = active || total > 0L || current > 0L || DownloadStore.STATUS_COMPLETED.equals(status);
            progress.setVisibility(showProgress ? View.VISIBLE : View.GONE);
            progress.setIndeterminate(active && total <= 0L);
            int progressValue = total > 0L ? DownloadCenterPolicy.progressPermille(current, total) :
                    (DownloadStore.STATUS_COMPLETED.equals(status) ? 1000 : 0);
            progress.setProgress(progressValue);
            progress.setProgressTintList(ColorStateList.valueOf(color));
            progress.setIndeterminateTintList(ColorStateList.valueOf(color));
            progress.setContentDescription(total > 0L ? getString(R.string.downloads_a11y_progress, progressText(progressValue)) :
                    (active ? getString(R.string.downloads_a11y_progress_unknown_total)
                            : getString(R.string.downloads_a11y_progress_unknown)));
            telemetry.setText(taskTelemetry(item, status, current, total));

            String why = taskReason(item);
            reason.setText(why);
            reason.setTextColor(color);
            reason.setVisibility(why.length() == 0 ? View.GONE : View.VISIBLE);
            // 多选态：行内单条控制（暂停/取消/删除）全部收起，避免与「批量删除」抢同一次点击；
            // 行背景在这里按选中状态重设，ListView 复用 view 时高亮不会漏到相邻行。
            final boolean picked = selecting && selectedIds.contains(Long.valueOf(item.id));
            root.setSelected(picked);
            root.setBackground(picked ? rounded(withAlpha(PRIMARY, 26), dp(14), PRIMARY, 2) : rounded(CARD, dp(14), LINE, 1));
            if (selecting) hideTaskActions(this);
            else configureTaskActions(this, item, status);
            root.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    if (selecting) { toggleSelection(item.id); return; }
                    showDetails(item);
                }
            });
            // 长按是进入多选最自然的入口；已在多选态时长按与点击同义（取消/重新勾选）。
            root.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View view) {
                    if (selecting) { toggleSelection(item.id); return true; }
                    if (!DownloadSelectionPolicy.canSelect(status)) return false;
                    enterSelection(item.id);
                    return true;
                }
            });
            root.setContentDescription(getString(R.string.downloads_a11y_row, displayName(item), statusLabel(status)));
        }
    }

    /** 多选态下行内按钮全部收起：它们占着行的点击区域，留着会和多选点击打架。 */
    private void hideTaskActions(TaskRow row) {
        for (Button action : row.actionButtons) {
            action.setVisibility(View.GONE);
            action.setOnClickListener(null);
        }
    }

    private void configureTaskActions(TaskRow row, final DownloadStore.Item item, String status) {
        for (Button action : row.actionButtons) {
            action.setVisibility(View.GONE);
            action.setOnClickListener(null);
        }
        int slot = 0;
        if (DownloadStore.STATUS_COMPLETED.equals(status)) {
            showAction(row, slot++, getString(R.string.downloads_action_open), true, new View.OnClickListener() {
                @Override public void onClick(View view) { openFile(item, false); }
            });
            showAction(row, slot++, getString(R.string.downloads_action_share), false, new View.OnClickListener() {
                @Override public void onClick(View view) { openFile(item, true); }
            });
            showAction(row, slot++, getString(R.string.downloads_action_remove), false, new View.OnClickListener() {
                @Override public void onClick(View view) { removeRecord(item); }
            });
            final int deleteSlot = slot;
            showAction(row, deleteSlot, getString(R.string.downloads_action_delete_file), false, new View.OnClickListener() {
                @Override public void onClick(View view) { confirmDeleteFile(item); }
            });
            // 红字 + 红边（与失败原因同色）把「会毁数据」和只删记录的「移除」区分开。
            styleDanger(row.actionButtons[deleteSlot]);
            return;
        }
        if (isActiveStatus(status)) {
            if (item.isAdaptive()) showAction(row, slot++, getString(R.string.downloads_action_pause), false, new View.OnClickListener() {
                @Override public void onClick(View view) { sendService(item.id, AdaptiveDownloadService.ACTION_PAUSE, false); }
            });
            else showAction(row, slot++, getString(R.string.downloads_action_take_over), true, new View.OnClickListener() {
                @Override public void onClick(View view) { startMedianDownload(item); }
            });
            showAction(row, slot, getString(R.string.chrome_action_cancel), false, new View.OnClickListener() {
                @Override public void onClick(View view) { confirmCancel(item); }
            });
            return;
        }
        if (DownloadCenterPolicy.canResume(status)) {
            showAction(row, slot++, DownloadStore.STATUS_PAUSED.equals(status) ? getString(R.string.chrome_action_continue) : getString(R.string.downloads_action_retry), true,
                    new View.OnClickListener() {
                @Override public void onClick(View view) { resume(item); }
            });
            if (DownloadStore.STATUS_PAUSED.equals(status)) {
                showAction(row, slot, getString(R.string.chrome_action_cancel), false, new View.OnClickListener() {
                    @Override public void onClick(View view) { confirmCancel(item); }
                });
                return;
            }
        }
        showAction(row, slot, getString(R.string.chrome_action_delete), false, new View.OnClickListener() {
            @Override public void onClick(View view) { removeRecord(item); }
        });
    }

    private void showAction(TaskRow row, int index, String label, boolean primary, View.OnClickListener listener) {
        if (index < 0 || index >= row.actionButtons.length) return;
        Button action = row.actionButtons[index];
        action.setText(label);
        styleToggle(action, primary);
        action.setOnClickListener(listener);
        action.setVisibility(View.VISIBLE);
    }

    private void resume(DownloadStore.Item item) {
        if (!item.isAdaptive()) { startMedianDownload(item); return; }
        sendService(item.id, AdaptiveDownloadService.ACTION_RESUME, true);
        toast(getString(R.string.downloads_toast_resuming));
    }

    private boolean startMedianDownload(DownloadStore.Item item) {
        long newId = store.addAdaptive(item.url, item.filename, item.mime,
                item.userAgent, item.headersJson, item.wifiOnly, item.allowRoaming,
                item.chargingOnly, false, item.totalBytes);
        try {
            Intent service = new Intent(this, AdaptiveDownloadService.class);
            service.setAction(AdaptiveDownloadService.ACTION_DOWNLOAD);
            service.putExtra(AdaptiveDownloadService.EXTRA_ID, newId);
            service.putExtra(AdaptiveDownloadService.EXTRA_URL, item.url);
            service.putExtra(AdaptiveDownloadService.EXTRA_NAME, item.filename);
            service.putExtra(AdaptiveDownloadService.EXTRA_MIME, item.mime);
            service.putExtra(AdaptiveDownloadService.EXTRA_USER_AGENT, item.userAgent);
            String cookie = CookieManager.getInstance().getCookie(item.url);
            service.putExtra(AdaptiveDownloadService.EXTRA_COOKIE, cookie == null ? "" : cookie);
            service.putExtra(AdaptiveDownloadService.EXTRA_HEADERS, item.headersJson);
            service.putExtra(AdaptiveDownloadService.EXTRA_WIFI_ONLY, item.wifiOnly);
            service.putExtra(AdaptiveDownloadService.EXTRA_ALLOW_ROAMING, item.allowRoaming);
            service.putExtra(AdaptiveDownloadService.EXTRA_CHARGING_ONLY, item.chargingOnly);
            service.putExtra(AdaptiveDownloadService.EXTRA_PUBLIC_ONLY, false);
            service.putExtra(AdaptiveDownloadService.EXTRA_TOTAL_BYTES, item.totalBytes);
            startForegroundService(service);
            DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            if (manager != null) manager.remove(item.id);
            store.remove(item.id);
            toast(getString(R.string.downloads_toast_took_over));
            refreshSoon();
            return true;
        } catch (Exception error) {
            store.remove(newId);
            toast(getString(R.string.downloads_toast_start_failed, ErrorText.message(error, 80)));
            return false;
        }
    }

    private void confirmCancel(final DownloadStore.Item item) {
        new AlertDialog.Builder(this, dark ? R.style.MedianAlertDialogDark : R.style.MedianAlertDialogLight).setTitle(getString(R.string.downloads_dialog_cancel_title))
                .setMessage(getString(R.string.downloads_dialog_cancel_message))
                .setPositiveButton(getString(R.string.downloads_action_cancel_task), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        if (item.isAdaptive()) sendService(item.id, AdaptiveDownloadService.ACTION_CANCEL, false);
                        else {
                            DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                            if (manager != null) manager.remove(item.id);
                            store.remove(item.id);
                        }
                        refreshSoon();
                    }
                }).setNegativeButton(getString(R.string.chrome_action_back_page), null).show();
    }

    private void removeRecord(final DownloadStore.Item item) {
        releaseTaskForDrop(item);
        store.remove(item.id);
        refreshData();
    }

    /**
     * Stops whatever still runs for a record that is about to be dropped — the single-row buttons,
     * the batch delete and the cleanup dialog all share this one entry, so no path can drop a row
     * while its task keeps running.
     *
     * <p>Adaptive records go through the service's cancel action (except completed ones, which have
     * nothing running). Legacy records are removed from {@link DownloadManager} while their system
     * task can still be queued, wait for a network, download or stay paused with bytes on disk —
     * otherwise that task would outlive its row and keep writing into the public directory with no
     * way to reach it. Terminal legacy states are left alone on purpose: {@code DownloadManager
     * .remove()} also deletes the downloaded file, and dropping a finished record's row must not
     * touch its file (that is what the separate delete-file action is for).
     */
    private void releaseTaskForDrop(final DownloadStore.Item item) {
        String status = effectiveStatus(item);
        if (!item.isAdaptive()) {
            if (!DownloadSelectionPolicy.ownsSystemTask(status)) return;
            DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            if (manager != null) manager.remove(item.id);
            return;
        }
        if (!DownloadStore.STATUS_COMPLETED.equals(status)) cancelSilently(item.id);
    }

    /**
     * 「移除」只删记录，这个按钮会真删磁盘文件，所以先过一道带文件名的二次确认；确认后
     * 先删文件、成功（或文件已不在）再删记录，删失败则保留记录让用户能重试。
     */
    private void confirmDeleteFile(final DownloadStore.Item original) {
        DownloadStore.Item fresh = store.get(original.id);
        final DownloadStore.Item item = fresh == null ? original : fresh;
        final String name = displayName(item);
        new AlertDialog.Builder(this, dark ? R.style.MedianAlertDialogDark : R.style.MedianAlertDialogLight)
                .setTitle(getString(R.string.downloads_dialog_delete_file_title, name))
                .setMessage(getString(R.string.downloads_dialog_delete_file_message, name))
                .setPositiveButton(getString(R.string.downloads_action_delete_file), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        String outcome = deleteDownloadedFile(item, true);
                        if (outcome == null) return;
                        store.remove(item.id);
                        refreshData();
                        toast(outcome);
                    }
                }).setNegativeButton(getString(R.string.chrome_action_cancel), null).show();
    }

    /** 多选删除同样先给一次确认（复用清理对话框的条数文案），再逐条执行。 */
    private void confirmDeleteSelection() {
        final ArrayList<DownloadStore.Item> targets = selectedItems();
        if (targets.isEmpty()) { toast(getString(R.string.downloads_toast_nothing_to_clean)); return; }
        boolean unfinished = false;
        boolean permanent = false;
        for (DownloadStore.Item item : targets)
            if (DownloadSelectionPolicy.actionFor(effectiveStatus(item)) != DownloadSelectionPolicy.Action.DELETE_BYTES) {
                unfinished = true;
            } else {
                permanent = true;
            }
        // Deleting completed rows wipes their bytes off the disk, so the confirm must say so;
        // the cleanup wording (records only) is reserved for the no-files case.
        StringBuilder message = permanent
                ? new StringBuilder(getString(R.string.downloads_dialog_delete_selection_message, targets.size()))
                : new StringBuilder(getString(R.string.downloads_dialog_cleanup_count, targets.size()));
        if (unfinished && !permanent) message.append(getString(R.string.downloads_dialog_cleanup_delete_temp));
        new AlertDialog.Builder(this, dark ? R.style.MedianAlertDialogDark : R.style.MedianAlertDialogLight)
                .setTitle(getString(R.string.downloads_dialog_cleanup_confirm_title)).setMessage(message.toString())
                .setPositiveButton(getString(R.string.downloads_action_delete_file), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { deleteSelected(targets); }
                }).setNegativeButton(getString(R.string.chrome_action_cancel), null).show();
    }

    /**
     * 逐条执行：完成态走 {@link #deleteDownloadedFile}（与单条「删除」完全同一条路径，字节由
     * {@link DownloadDeletePolicy} 定怎么删），未完成态先按既有取消语义停掉任务再删记录。
     * 单条失败不中断整批：跳过它、保留它的记录，最后报一个失败提示。
     */
    private void deleteSelected(ArrayList<DownloadStore.Item> targets) {
        int removed = 0;
        String failedName = "";
        for (DownloadStore.Item item : targets) {
            String status = effectiveStatus(item);
            if (!DownloadSelectionPolicy.canSelect(status)) {
                if (failedName.length() == 0) failedName = displayName(item);
                continue;
            }
            if (DownloadSelectionPolicy.actionFor(status) == DownloadSelectionPolicy.Action.DELETE_BYTES) {
                if (deleteDownloadedFile(item, false) == null) {
                    if (failedName.length() == 0) failedName = displayName(item);
                    continue;
                }
            } else {
                // 与单条「删除/移除」同一条口径（releaseTaskForDrop）：adaptive 经服务取消，legacy 在
                // 系统任务还能跑/还能恢复时一并 DownloadManager.remove，否则删了记录会留下一个看不见的任务。
                releaseTaskForDrop(item);
            }
            store.remove(item.id);
            removed++;
        }
        exitSelection();
        refreshData();
        if (failedName.length() > 0) toast(getString(R.string.downloads_toast_delete_failed, failedName));
        if (removed > 0) toast(getString(R.string.downloads_toast_cleaned, removed));
        else if (failedName.length() == 0) toast(getString(R.string.downloads_toast_nothing_to_clean));
    }

    private ArrayList<DownloadStore.Item> selectedItems() {
        ArrayList<DownloadStore.Item> targets = new ArrayList<DownloadStore.Item>();
        for (DownloadStore.Item item : store.getAll())
            if (selectedIds.contains(Long.valueOf(item.id))) targets.add(item);
        return targets;
    }

    /**
     * Deletes the bytes behind a finished record. Returns the toast text when the record may be
     * dropped, or null when the delete failed (the record stays so the user can try again).
     *
     * @param announceFailure false in a batch: the loop reports one summary toast for the whole
     *                        selection instead of one toast per failed row.
     */
    private String deleteDownloadedFile(DownloadStore.Item item, boolean announceFailure) {
        DownloadDeletePolicy.Action action = DownloadDeletePolicy.decide(item.isAdaptive(),
                effectiveStatus(item), item.localUri, appDownloadsRoot());
        try {
            if (action == DownloadDeletePolicy.Action.DELETE_VIA_CONTENT_URI) return deleteContentUri(item.localUri);
            if (action == DownloadDeletePolicy.Action.DELETE_VIA_FILE)
                return deleteLocalFile(DownloadDeletePolicy.pathOf(item.localUri));
            if (action == DownloadDeletePolicy.Action.DELETE_VIA_DOWNLOAD_MANAGER) return deleteSystemTask(item);
            // 没有可删的位置（完成态但 URI 不可用）：字节已不可达，只清记录。
            return getString(R.string.downloads_toast_file_missing_removed);
        } catch (Exception error) {
            if (announceFailure) toast(getString(R.string.downloads_toast_delete_failed, ErrorText.message(error, 80)));
            else if (BuildConfig.DEBUG) Log.w(TAG, "批量删除失败", error);
            return null;
        }
    }

    private String deleteContentUri(String localUri) throws Exception {
        Uri uri = Uri.parse(localUri);
        ContentResolver resolver = getContentResolver();
        if (resolver.delete(uri, null, null) > 0) return getString(R.string.downloads_toast_file_deleted);
        // 自家 DownloadContentProvider 是只读桥（API 26–28 的应用目录落点，delete() 恒返回 0），
        // 要删的其实是它背后的那个文件。
        if (DownloadContentProvider.AUTHORITY.equals(uri.getAuthority())) {
            String name = uri.getLastPathSegment();
            if (name == null || name.length() == 0) return getString(R.string.downloads_toast_file_missing_removed);
            return deleteLocalFile(new File(DownloadContentProvider.root(this), name).getAbsolutePath());
        }
        // MediaStore 删除返回 0：既可能是行已经不在了，也可能是没有删除权限。无法区分时保守处理——
        // 保留记录并报失败（V10b P2-1），不让「文件可能还在」被静默说成「已删」。用户仍可用「移除」清记录。
        throw new IllegalStateException(getString(R.string.downloads_toast_file_missing));
    }

    private String deleteLocalFile(String path) {
        if (!DownloadDeletePolicy.isInsideDirectory(path, appDownloadsRoot()))
            throw new SecurityException(getString(R.string.downloads_toast_file_missing));
        File file = new File(path);
        if (!file.exists()) return getString(R.string.downloads_toast_file_missing_removed);
        if (!file.delete()) throw new IllegalStateException(file.getName());
        return getString(R.string.downloads_toast_file_deleted);
    }

    private String deleteSystemTask(DownloadStore.Item item) {
        DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        if (manager == null) throw new IllegalStateException(getString(R.string.downloads_toast_file_missing));
        // remove() 同时删掉系统记录和它下载到公共目录的文件。
        return manager.remove(item.id) > 0 ? getString(R.string.downloads_toast_file_deleted)
                : getString(R.string.downloads_toast_file_missing_removed);
    }

    private String appDownloadsRoot() {
        return DownloadContentProvider.root(this).getAbsolutePath();
    }

    private void sendService(long id, String action, boolean foreground) {
        Intent intent = new Intent(this, AdaptiveDownloadService.class);
        intent.setAction(action);
        intent.putExtra(AdaptiveDownloadService.EXTRA_ID, id);
        DownloadStore.Item previous = null;
        boolean prewrote = false;
        if (AdaptiveDownloadService.ACTION_RESUME.equals(action)) {
            previous = store.get(id);
            // 只给真的还能继续的记录写 PENDING：UI 的乐观状态发生在服务的 DownloadStartPolicy 与 runTask 守卫**之前**，
            // 若把已完成/已取消的记录改写成 PENDING，守卫就看不到真实状态 —— 已完成的任务会被重新下载一遍。
            if (previous != null && DownloadCenterPolicy.canResume(previous.status)) {
                store.updateAdaptiveTelemetry(id, DownloadStore.STATUS_PENDING,
                        getString(R.string.downloads_status_resuming), previous.downloadedBytes, previous.totalBytes, 0L, null, 0L,
                        previous.retryCount);
                prewrote = true;
            }
        }
        try {
            if (foreground && Build.VERSION.SDK_INT >= 26) startForegroundService(intent);
            else startService(intent);
            refreshSoon();
        } catch (RuntimeException error) {
            if (prewrote) store.updateAdaptiveTelemetry(id, previous.status, previous.reason,
                    previous.downloadedBytes, previous.totalBytes, previous.bytesPerSecond,
                    previous.localUri, previous.etaSeconds, previous.retryCount);
            toast(getString(R.string.downloads_toast_operation_failed, ErrorText.message(error, 80)));
        }
    }

    private void cancelSilently(long id) {
        Intent intent = new Intent(this, AdaptiveDownloadService.class);
        intent.setAction(AdaptiveDownloadService.ACTION_CANCEL);
        intent.putExtra(AdaptiveDownloadService.EXTRA_ID, id);
        try { startService(intent); } catch (RuntimeException ignored) {
            if (BuildConfig.DEBUG) Log.w(TAG, "发送取消下载请求失败", ignored);
        }
    }

    private void refreshSoon() {
        handler.removeCallbacks(refresher);
        if (resumed) handler.postDelayed(refresher, 250L);
    }

    private void showCleanupMenu() {
        new AlertDialog.Builder(this, dark ? R.style.MedianAlertDialogDark : R.style.MedianAlertDialogLight).setTitle(getString(R.string.downloads_dialog_cleanup_title))
                .setItems(new String[] {
                        getString(R.string.downloads_cleanup_mode_problems),
                        getString(R.string.downloads_cleanup_mode_completed),
                        getString(R.string.downloads_cleanup_mode_all)
                }, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { confirmCleanup(which); }
                }).setNegativeButton(getString(R.string.chrome_action_close), null).show();
    }

    private void confirmCleanup(final int mode) {
        final ArrayList<DownloadStore.Item> candidates = cleanupCandidates(mode);
        if (candidates.isEmpty()) { toast(getString(R.string.downloads_toast_nothing_to_clean)); return; }
        String message = getString(R.string.downloads_dialog_cleanup_count, candidates.size());
        if (mode == CLEAN_PROBLEMS || mode == CLEAN_TERMINAL) message += getString(R.string.downloads_dialog_cleanup_delete_temp);
        else message += getString(R.string.downloads_dialog_cleanup_keep_files);
        new AlertDialog.Builder(this, dark ? R.style.MedianAlertDialogDark : R.style.MedianAlertDialogLight).setTitle(getString(R.string.downloads_dialog_cleanup_confirm_title)).setMessage(message)
                .setPositiveButton(getString(R.string.downloads_action_cleanup), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        ArrayList<Long> ids = new ArrayList<Long>();
                        for (DownloadStore.Item item : candidates) {
                            ids.add(Long.valueOf(item.id));
                            releaseTaskForDrop(item);
                        }
                        int removed = store.removeAll(ids);
                        toast(getString(R.string.downloads_toast_cleaned, removed));
                        refreshData();
                    }
                }).setNegativeButton(getString(R.string.chrome_action_back_page), null).show();
    }

    private ArrayList<DownloadStore.Item> cleanupCandidates(int mode) {
        ArrayList<DownloadStore.Item> result = new ArrayList<DownloadStore.Item>();
        for (DownloadStore.Item item : store.getAll()) {
            String status = effectiveStatus(item);
            boolean match = mode == CLEAN_PROBLEMS ? isProblemStatus(status) :
                    mode == CLEAN_COMPLETED ? DownloadStore.STATUS_COMPLETED.equals(status) :
                            !isActiveStatus(status);
            if (match) result.add(item);
        }
        return result;
    }

    private void showDetails(final DownloadStore.Item original) {
        DownloadStore.Item fresh = store.get(original.id);
        final DownloadStore.Item item = fresh == null ? original : fresh;
        String status = effectiveStatus(item);
        long current = downloadedBytes(item);
        long total = totalBytes(item);
        StringBuilder message = new StringBuilder();
        message.append(getString(R.string.downloads_details_label_status)).append(statusLabel(status));
        String why = taskReason(item);
        if (why.length() > 0) message.append(getString(R.string.downloads_details_label_reason)).append(why);
        message.append(getString(R.string.downloads_details_label_file)).append(item.filename.length() == 0 ? getString(R.string.downloads_item_untitled) : item.filename);
        message.append(getString(R.string.downloads_details_label_total)).append(total > 0L ? humanBytes(total) : getString(R.string.downloads_value_unknown_total));
        message.append(getString(R.string.downloads_details_label_downloaded)).append(humanBytes(current));
        if (bytesPerSecond(item) > 0L) message.append(getString(R.string.downloads_details_label_speed)).append(humanSpeed(bytesPerSecond(item)));
        if (item.retryCount > 0) message.append(getString(R.string.downloads_details_retried, item.retryCount));
        message.append(getString(R.string.downloads_details_label_created)).append(formatTime(item.createdAt));
        if (item.completedAt > 0L) message.append(getString(R.string.downloads_details_label_completed)).append(formatTime(item.completedAt));
        message.append(getString(R.string.downloads_details_label_source)).append(urlHost(item.url));
        new AlertDialog.Builder(this, dark ? R.style.MedianAlertDialogDark : R.style.MedianAlertDialogLight).setTitle(getString(R.string.downloads_details_title)).setMessage(message.toString())
                .setPositiveButton(getString(R.string.downloads_action_copy_url), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        android.content.ClipboardManager clipboard =
                                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        if (clipboard != null) clipboard.setPrimaryClip(
                                android.content.ClipData.newPlainText(getString(R.string.downloads_clipboard_url), item.url));
                        toast(getString(R.string.downloads_toast_url_copied));
                    }
                }).setNegativeButton(getString(R.string.chrome_action_close), null).show();
    }

    private void openFile(DownloadStore.Item item, boolean share) {
        DownloadStore.Item fresh = store.get(item.id);
        if (fresh != null) item = fresh;
        try {
            Uri uri = downloadedUri(item);
            if (uri == null) { toast(getString(R.string.downloads_toast_file_missing)); return; }
            String mime = DownloadFileTypes.mimeForOpen(getContentResolver(), uri, item.filename, item.mime);
            if (!share && DownloadFileTypes.isApk(item.filename, mime) && Build.VERSION.SDK_INT >= 26 &&
                    !getPackageManager().canRequestPackageInstalls()) {
                new AlertDialog.Builder(this, dark ? R.style.MedianAlertDialogDark : R.style.MedianAlertDialogLight).setTitle(getString(R.string.downloads_dialog_install_title))
                        .setMessage(getString(R.string.downloads_dialog_install_message))
                        .setPositiveButton(getString(R.string.downloads_action_open_settings), new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        Uri.parse("package:" + getPackageName())));
                            }
                        }).setNegativeButton(getString(R.string.chrome_action_cancel), null).show();
                return;
            }
            Intent intent;
            if (share) {
                intent = new Intent(Intent.ACTION_SEND);
                intent.setType(mime);
                intent.putExtra(Intent.EXTRA_STREAM, uri);
            } else {
                intent = new Intent(Intent.ACTION_VIEW);
                intent.setDataAndType(uri, mime);
            }
            intent.setClipData(ClipData.newRawUri(item.filename, uri));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(share ? Intent.createChooser(intent, getString(R.string.downloads_chooser_share)) : intent);
        } catch (Exception error) { toast(getString(R.string.downloads_toast_no_app)); }
    }

    private Uri downloadedUri(DownloadStore.Item item) {
        if (item.isAdaptive()) {
            if (!DownloadStore.STATUS_COMPLETED.equals(item.status) || item.localUri.length() == 0) return null;
            try { return Uri.parse(item.localUri); } catch (RuntimeException ignored) { return null; }
        }
        DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        return manager == null ? null : manager.getUriForDownloadedFile(item.id);
    }

    private String taskTelemetry(DownloadStore.Item item, String status, long current, long total) {
        StringBuilder line = new StringBuilder();
        if (DownloadStore.STATUS_COMPLETED.equals(status)) {
            line.append(total > 0L ? getString(R.string.downloads_telemetry_total, humanBytes(total)) : getString(R.string.downloads_telemetry_completed));
            if (item.completedAt > 0L) line.append(" · ").append(shortTime(item.completedAt));
            return line.toString();
        }
        if (total > 0L) {
            int progress = DownloadCenterPolicy.progressPermille(current, total);
            line.append(progressText(progress)).append(getString(R.string.downloads_telemetry_downloaded)).append(humanBytes(current))
                    .append(getString(R.string.downloads_telemetry_total_of)).append(humanBytes(total));
        }
        else if (current > 0L) line.append(getString(R.string.downloads_telemetry_downloaded_plain)).append(humanBytes(current)).append(getString(R.string.downloads_telemetry_unknown_total));
        else if (isActiveStatus(status)) line.append(getString(R.string.downloads_telemetry_connecting));
        else if (DownloadStore.STATUS_PAUSED.equals(status)) line.append(getString(R.string.downloads_status_waiting_resume));
        else line.append(getString(R.string.downloads_status_not_started));
        long speed = bytesPerSecond(item);
        if (speed > 0L && isActiveStatus(status)) line.append(" · ").append(humanSpeed(speed));
        long eta = speed > 0L && total > current ? (total - current) / speed : item.etaSeconds;
        if (eta > 0L && isActiveStatus(status)) line.append(" · ").append(humanDuration(eta));
        return line.toString();
    }

    private static String progressText(int permille) {
        int safe = Math.max(0, Math.min(1000, permille));
        if (safe == 1000) return "100%";
        return (safe / 10) + "." + (safe % 10) + "%";
    }

    private String taskReason(DownloadStore.Item item) {
        String status = effectiveStatus(item);
        if (item.isAdaptive()) {
            if (DownloadStore.STATUS_FAILED.equals(status) || DownloadStore.STATUS_PAUSED.equals(status) ||
                    DownloadStore.STATUS_WAITING.equals(status)) return value(item.reason);
            return "";
        }
        SystemState state = systemStates.get(Long.valueOf(item.id));
        if (state == null || (!DownloadStore.STATUS_FAILED.equals(status) &&
                !DownloadStore.STATUS_PAUSED.equals(status))) return "";
        return downloadReason(state.reason);
    }

    private boolean matchesFilter(String status) {
        if (filter == FILTER_ALL) return true;
        if (filter == FILTER_ACTIVE) return isActiveStatus(status) || DownloadStore.STATUS_PAUSED.equals(status);
        if (filter == FILTER_COMPLETED) return DownloadStore.STATUS_COMPLETED.equals(status);
        return isProblemStatus(status);
    }

    private static boolean isActiveStatus(String status) {
        return DownloadCenterPolicy.isActive(status);
    }

    private static boolean isProblemStatus(String status) {
        return DownloadCenterPolicy.isProblem(status);
    }

    /** 回落口径的唯一实现在 {@link DownloadCenterPolicy#effectiveStatus}（纯函数 + 自测），这里只取数据。 */
    private String effectiveStatus(DownloadStore.Item item) {
        SystemState state = item.isAdaptive() ? null : systemStates.get(Long.valueOf(item.id));
        return DownloadCenterPolicy.effectiveStatus(item.isAdaptive(), value(item.status),
                state == null ? null : state.status);
    }

    private long downloadedBytes(DownloadStore.Item item) {
        SystemState state = item.isAdaptive() ? null : systemStates.get(Long.valueOf(item.id));
        return Math.max(0L, state == null ? item.downloadedBytes : state.downloadedBytes);
    }

    private long totalBytes(DownloadStore.Item item) {
        SystemState state = item.isAdaptive() ? null : systemStates.get(Long.valueOf(item.id));
        return Math.max(0L, state == null ? item.totalBytes : state.totalBytes);
    }

    private long bytesPerSecond(DownloadStore.Item item) {
        SystemState state = item.isAdaptive() ? null : systemStates.get(Long.valueOf(item.id));
        return Math.max(0L, state == null ? item.bytesPerSecond : state.bytesPerSecond);
    }

    private static String mapSystemStatus(int status) {
        if (status == DownloadManager.STATUS_SUCCESSFUL) return DownloadStore.STATUS_COMPLETED;
        if (status == DownloadManager.STATUS_FAILED) return DownloadStore.STATUS_FAILED;
        if (status == DownloadManager.STATUS_PAUSED) return DownloadStore.STATUS_PAUSED;
        if (status == DownloadManager.STATUS_RUNNING) return DownloadStore.STATUS_DOWNLOADING;
        return DownloadStore.STATUS_PENDING;
    }

    private String downloadReason(int reason) {
        if (reason == DownloadManager.PAUSED_WAITING_TO_RETRY) return getString(R.string.downloads_reason_waiting_retry);
        if (reason == DownloadManager.PAUSED_WAITING_FOR_NETWORK) return getString(R.string.downloads_reason_waiting_network);
        if (reason == DownloadManager.PAUSED_QUEUED_FOR_WIFI) return getString(R.string.downloads_reason_waiting_wifi);
        if (reason == DownloadManager.ERROR_CANNOT_RESUME) return getString(R.string.downloads_reason_cannot_resume);
        if (reason == DownloadManager.ERROR_DEVICE_NOT_FOUND) return getString(R.string.downloads_reason_storage_unavailable);
        if (reason == DownloadManager.ERROR_FILE_ALREADY_EXISTS) return getString(R.string.downloads_reason_file_exists);
        if (reason == DownloadManager.ERROR_FILE_ERROR) return getString(R.string.downloads_reason_write_failed);
        if (reason == DownloadManager.ERROR_HTTP_DATA_ERROR) return getString(R.string.downloads_reason_data_interrupted);
        if (reason == DownloadManager.ERROR_INSUFFICIENT_SPACE) return getString(R.string.downloads_reason_insufficient_space);
        if (reason >= 400 && reason <= 599) return getString(R.string.downloads_reason_http_code, reason);
        return getString(R.string.downloads_reason_aborted);
    }

    private String statusLabel(String status) {
        if (DownloadStore.STATUS_COMPLETED.equals(status)) return getString(R.string.downloads_status_completed);
        if (DownloadStore.STATUS_FAILED.equals(status)) return getString(R.string.downloads_status_failed);
        if (DownloadStore.STATUS_CANCELLED.equals(status)) return getString(R.string.downloads_status_cancelled);
        if (DownloadStore.STATUS_PAUSED.equals(status)) return getString(R.string.downloads_action_pause);
        if (DownloadStore.STATUS_WAITING.equals(status)) return getString(R.string.downloads_status_waiting);
        if (DownloadStore.STATUS_PENDING.equals(status)) return getString(R.string.downloads_status_preparing);
        return getString(R.string.downloads_status_downloading);
    }

    private int statusColor(String status) {
        if (DownloadStore.STATUS_COMPLETED.equals(status)) return GREEN;
        if (DownloadStore.STATUS_FAILED.equals(status) || DownloadStore.STATUS_CANCELLED.equals(status)) return RED;
        if (DownloadStore.STATUS_PAUSED.equals(status) || DownloadStore.STATUS_WAITING.equals(status)) return AMBER;
        return PRIMARY;
    }

    private String availableStorage() {
        try {
            StatFs stat = new StatFs(Environment.getDataDirectory().getAbsolutePath());
            return humanBytes(stat.getAvailableBytes());
        } catch (RuntimeException ignored) { return getString(R.string.downloads_value_unknown); }
    }

    private String urlHost(String raw) {
        try { return NetworkSecurity.normalizedHost(NetworkSecurity.parseHttpUrl(raw)); }
        catch (Exception ignored) { return getString(R.string.downloads_value_unknown); }
    }

    private String filterName(int index) {
        if (index == FILTER_ACTIVE) return getString(R.string.downloads_filter_active);
        if (index == FILTER_COMPLETED) return getString(R.string.downloads_status_completed);
        if (index == FILTER_PROBLEM) return getString(R.string.downloads_filter_problem);
        return getString(R.string.downloads_filter_all);
    }

    private Button button(String label, boolean compact, boolean selected) {
        Button button = new Button(this);
        // The framework Button tints whatever background we install; clearing the tint keeps our
        // rounded rect crisp instead of drawing the default ring on top of it.
        button.setBackgroundTintList(null);
        button.setText(label);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, compact ? 12 : 13);
        button.setTextColor(selected ? Color.WHITE : TEXT);
        button.setTypeface(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setPadding(dp(compact ? 6 : 12), 0, dp(compact ? 6 : 12), 0);
        button.setBackground(rounded(selected ? PRIMARY : CARD, dp(11), selected ? PRIMARY : LINE, 1));
        return button;
    }

    private void styleToggle(Button button, boolean selected) {
        button.setBackgroundTintList(null);
        button.setTextColor(selected ? Color.WHITE : TEXT);
        button.setTypeface(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL);
        button.setBackground(rounded(selected ? PRIMARY : CARD, dp(11), selected ? PRIMARY : LINE, 1));
    }

    private void styleDanger(Button button) {
        button.setBackgroundTintList(null);
        button.setTextColor(RED);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setBackground(rounded(CARD, dp(11), RED, 1));
    }

    private TextView text(String value, int sp, int color, int gravity) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        view.setTextColor(color);
        view.setGravity(gravity);
        return view;
    }

    private GradientDrawable rounded(int color, int radius, int strokeColor, int strokeDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        if (strokeDp > 0) drawable.setStroke(dp(strokeDp), strokeColor);
        return drawable;
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP,
                value, getResources().getDisplayMetrics()));
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    private String humanDuration(long seconds) {
        if (seconds < 60L) return getString(R.string.downloads_duration_seconds, Math.max(1L, seconds));
        if (seconds < 3600L) return getString(R.string.downloads_duration_minutes, seconds / 60L);
        return getString(R.string.downloads_duration_hours_minutes, seconds / 3600L,
                (seconds % 3600L) / 60L);
    }

    private static String shortTime(long millis) {
        return new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new Date(millis));
    }

    private String formatTime(long millis) {
        if (millis <= 0L) return getString(R.string.downloads_value_unknown);
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date(millis));
    }

    private static String value(String text) { return text == null ? "" : text; }

    /** 显示名：空文件名回落到「未命名下载」，行标题、无障碍文案和确认框共用一处。 */
    private String displayName(DownloadStore.Item item) {
        return item.filename.length() == 0 ? getString(R.string.downloads_item_untitled) : item.filename;
    }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
}

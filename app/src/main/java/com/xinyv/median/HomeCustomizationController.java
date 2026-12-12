// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/** Owns the homepage appearance panels, editor return paths, and image-picker state. */
final class HomeCustomizationController {
    static final int REQUEST_WALLPAPER = 409;
    static final int REQUEST_LOGO = 410;
    private static final int HOME_SECTION_MAIN = 0;
    private static final int HOME_SECTION_LAYOUT = 1;
    private static final int HOME_SECTION_LOGO = 2;
    private static final int HOME_SECTION_SEARCH = 3;
    private static final int HOME_SECTION_BACKGROUND = 4;
    private static final int HOME_SECTION_SHORTCUTS = 5;
    private static final int HOME_SECTION_CODE = 6;
    private static final int TEXT = 0xFF0A0D12;
    private static final int MUTED = 0xFF6B7280;
    private static final int SURFACE = 0xFFF4F6F8;
    private static final int DARK_SURFACE = 0xFF1E2636;
    private static final int DARK_TEXT = 0xFFF0F1F3;
    private static final int DARK_MUTED = 0xFF9CA3AF;

    /** 撤销快照的偏好键：只保留「上一次外观改动之前」的一份配置，用完即清（一级撤销）。 */
    private static final String SNAPSHOT_KEY = "home_appearance_undo";
    private static final String SNAPSHOT_VERSION = "v1";
    private static final char SNAPSHOT_FIELD = '\u0001';
    /**
     * 快照键表：类型前缀（s 文本 / i 整数 / b 布尔 / l 长整数）+ 偏好键名。
     * 下标与 appearanceValues() 严格对应，两张表必须同时修改；长度不一致时不写快照。
     */
    private static final String[] SNAPSHOT_KEYS = new String[] {
            "s:home_title", "s:home_subtitle", "s:home_logo_style", "s:home_logo_code",
            "s:home_logo_mode", "s:home_accent", "s:home_wallpaper_fit", "s:home_search_style",
            "s:home_layout", "s:home_tile_shape", "s:home_custom_css",
            "i:home_logo_letter_spacing", "i:home_logo_gradient_angle", "i:home_logo_font_size",
            "i:home_logo_font_weight", "i:home_logo_image_width", "i:home_logo_image_height",
            "i:home_logo_image_radius", "i:home_wallpaper_dim", "i:home_wallpaper_blur",
            "i:home_shortcut_columns",
            "b:home_show_search", "b:home_show_engines", "b:home_show_shortcuts",
            "b:home_show_corner", "b:home_show_clock", "b:home_custom_html_enabled",
            "l:home_custom_html_version"
    };

    interface SheetHandler { void onItem(int index); }

    interface TaskQueue {
        boolean isAvailable();
        boolean execute(Runnable task);
    }

    interface Host {
        HomePageConfig homePageConfig();
        boolean isNightMode();
        void refreshHomeIfVisible();
        void toast(String message);
        void postAfterUiTransition(Runnable action);
        void showActionSheet(String title, String subtitle, String[] items, int[] icons,
                             Runnable backAction, SheetHandler handler);
        String searchEngineLabel();
        void showSearchEngineDialog(Runnable returnAction);
        void openBookmarkManager(Runnable returnAction);
        String homeOpenBehaviorLabel();
        void showHomeOpenBehaviorChoice();
    }

    private final Activity activity;
    private final SharedPreferences prefs;
    private final HomeImageStore homeImages;
    private final Handler uiHandler;
    private final TaskQueue queue;
    private final Host host;
    private volatile boolean closed;
    private Runnable homeCustomizationBackAction;
    private int pendingHomeImageReturnSection = HOME_SECTION_MAIN;

    HomeCustomizationController(Activity activity, SharedPreferences prefs, HomeImageStore images,
                                Handler uiHandler, TaskQueue queue, Host host) {
        this.activity = activity;
        this.prefs = prefs;
        this.homeImages = images;
        this.uiHandler = uiHandler;
        this.queue = queue;
        this.host = host;
    }

    void show(Runnable backAction) {
        if (!isInactive()) showHomeCustomization(backAction);
    }

    void continueCustomization() {
        if (!isInactive()) continueHomeCustomization();
    }

    void onImagePickerResult(HomeImageStore.Kind kind, int resultCode, Intent data) {
        if (isInactive()) return;
        if (resultCode == Activity.RESULT_OK && data != null) importHomeImage(data.getData(), kind);
        else continueHomeSection(pendingHomeImageReturnSection);
    }

    /** Cancels publication without waiting for image decoding or disk IO. */
    void close() {
        closed = true;
        homeCustomizationBackAction = null;
    }

    private boolean isInactive() {
        return closed || activity.isFinishing() || activity.isDestroyed();
    }

    /** One object handles both dialog cancellation paths instead of allocating two listeners. */
    private final class HomeDialogReturn implements DialogInterface.OnClickListener,
            DialogInterface.OnCancelListener, Runnable {
        private final int section;
        HomeDialogReturn(int section) { this.section = section; }
        @Override public void onClick(DialogInterface dialog, int which) { postAfterUiTransition(this); }
        @Override public void onCancel(DialogInterface dialog) { postAfterUiTransition(this); }
        @Override public void run() { showHomeSection(section); }
    }

    private void showHomeCustomization(Runnable backAction) {
        homeCustomizationBackAction = backAction;
        showHomeCustomizationPanel();
    }

    private void showHomeCustomizationPanel() {
        final HomePageConfig value = homePageConfig();
        boolean hasCustomHtml = CustomHomeHtml.valid(prefs.getString("home_custom_html", ""));
        boolean hasCustomCss = CustomHomeCss.clean(prefs.getString("home_custom_css", "")).length() > 0;
        boolean hasSnapshot = prefs.getString(SNAPSHOT_KEY, "").length() > 0;
        String[] items = new String[] {
                activity.getString(R.string.settings_home_menu_section_layout_summary),
                activity.getString(R.string.settings_home_row_open_behavior, homeOpenBehaviorLabel()),
                activity.getString(R.string.settings_home_row_logo, logoModeLabel(value)),
                activity.getString(R.string.settings_home_row_search, !value.showSearch
                        ? activity.getString(R.string.settings_home_value_hidden)
                        : ("glass".equals(value.searchStyle)
                                ? activity.getString(R.string.settings_home_value_frosted)
                                : activity.getString(R.string.settings_home_value_solid))),
                activity.getString(R.string.settings_home_row_background, value.hasWallpaper
                        ? activity.getString(R.string.settings_home_value_custom_wallpaper)
                        : activity.getString(R.string.settings_home_value_default_solid)),
                activity.getString(R.string.settings_home_row_shortcuts, value.showShortcuts
                        ? activity.getString(R.string.settings_home_value_columns, value.shortcutColumns)
                        : activity.getString(R.string.settings_home_value_hidden)),
                activity.getString(R.string.settings_home_row_custom_home, value.customHtmlEnabled
                        ? activity.getString(R.string.settings_home_value_full_html)
                        : (hasCustomCss ? activity.getString(R.string.settings_home_value_custom_css)
                                : (hasCustomHtml
                                        ? activity.getString(R.string.settings_home_value_html_saved_disabled)
                                        : activity.getString(R.string.settings_home_value_unset)))),
                // D-13：布局 / Logo / 壁纸的取值提到一级（原来是 4 层），点一行即生效；
                // 上面三个子面板保留高级项（副标题、字重、遮罩等），避免把不常用的选项也摊平。
                valueRow(activity.getString(R.string.settings_home_choice_layout_center), "center".equals(value.layout)),
                valueRow(activity.getString(R.string.settings_home_choice_layout_compact), "compact".equals(value.layout)),
                valueRow(activity.getString(R.string.settings_home_choice_logo_text), "text".equals(value.logoMode)),
                valueRow(activity.getString(R.string.settings_home_choice_logo_image), "image".equals(value.logoMode)),
                valueRow(activity.getString(R.string.settings_home_choice_logo_none), "none".equals(value.logoMode)),
                valueRow(activity.getString(R.string.settings_home_choice_wallpaper_default), !value.hasWallpaper),
                valueRow(activity.getString(R.string.settings_home_choice_wallpaper_custom), value.hasWallpaper),
                hasSnapshot ? activity.getString(R.string.settings_home_undo_available)
                : activity.getString(R.string.settings_home_undo_unavailable)
        };
        int[] icons = new int[] {
                BrowserIconView.TABS, BrowserIconView.HOME, BrowserIconView.INFO,
                BrowserIconView.SEARCH, BrowserIconView.DESKTOP, BrowserIconView.TABS,
                BrowserIconView.SCRIPT, BrowserIconView.TABS, BrowserIconView.TABS,
                BrowserIconView.INFO, BrowserIconView.INFO, BrowserIconView.INFO,
                BrowserIconView.DESKTOP, BrowserIconView.DESKTOP, BrowserIconView.BACK
        };
        showActionSheet(activity.getString(R.string.settings_home_sheet_title),
                activity.getString(R.string.settings_home_sheet_subtitle), items, icons,
                null, null, homeCustomizationBackAction, new SheetHandler() {
            @Override public void onItem(int which) {
                if (which == 0) showHomeLayoutCustomization();
                else if (which == 1) host.showHomeOpenBehaviorChoice();
                else if (which == 2) showLogoCustomization();
                else if (which == 3) showSearchCustomization();
                else if (which == 4) showBackgroundCustomization();
                else if (which == 5) showShortcutCustomization();
                else if (which == 6) showCustomCodeCustomization();
                else if (which == 7 || which == 8) {
                    appearanceEdit().putString("home_layout", which == 7 ? "center" : "compact").apply();
                    homeCustomizationChanged(null, HOME_SECTION_MAIN);
                } else if (which == 9 || which == 10 || which == 11) {
                    chooseHomeLogoMode(which == 9 ? "text" : (which == 10 ? "image" : "none"), value);
                } else if (which == 12) {
                    if (!value.hasWallpaper) { toast(activity.getString(R.string.settings_home_toast_already_default_background)); return; }
                    if (homeImages != null) homeImages.remove(HomeImageStore.Kind.WALLPAPER);
                    homeCustomizationChanged(activity.getString(R.string.settings_home_toast_background_reset), HOME_SECTION_MAIN);
                } else if (which == 13) {
                    showHomeAssetActions(HomeImageStore.Kind.WALLPAPER);
                } else restoreAppearanceSnapshot();
            }
        });
    }

    /** 一级面板里的「值直选」行：沿用设置页「✓ 当前选择」的约定，点一行即生效。 */
    private String valueRow(String label, boolean current) {
        return (current ? "✓ " : "") + label + (current ? activity.getString(R.string.settings_home_value_current_suffix) : "");
    }

    /** Logo 类型的值直选与 Logo 子面板共用同一套副作用：没选图时先进入选图。 */
    private void chooseHomeLogoMode(String mode, HomePageConfig value) {
        if ("image".equals(mode) && !value.hasLogo) {
            appearanceEdit().putString("home_logo_mode", mode).apply();
            host.refreshHomeIfVisible();
            chooseHomeImage(HomeImageStore.Kind.LOGO, HOME_SECTION_MAIN);
            return;
        }
        appearanceEdit().putString("home_logo_mode", mode).apply();
        homeCustomizationChanged("none".equals(mode) ? activity.getString(R.string.settings_home_toast_logo_hidden) : null, HOME_SECTION_MAIN);
    }

    private void showHomeLayoutCustomization() {
        final HomePageConfig value = homePageConfig();
        String[] items = new String[] {
                activity.getString(R.string.settings_home_row_subtitle, settingPreview(value.subtitle, 16,
                        activity.getString(R.string.settings_home_value_unset))),
                activity.getString(R.string.settings_home_row_layout, "compact".equals(value.layout)
                        ? activity.getString(R.string.settings_home_value_compact)
                        : activity.getString(R.string.settings_home_value_center)),
                activity.getString(R.string.settings_home_row_clock, value.showClock
                        ? activity.getString(R.string.settings_home_value_shown)
                        : activity.getString(R.string.settings_home_value_hidden)),
                activity.getString(R.string.settings_home_row_accent, accentLabel(value.accent)),
                activity.getString(R.string.settings_home_row_corner_brand, value.showCornerBrand
                        ? activity.getString(R.string.settings_home_value_shown)
                        : activity.getString(R.string.settings_home_value_hidden)),
                activity.getString(R.string.settings_home_action_restore_all)
        };
        showActionSheet(activity.getString(R.string.settings_home_sheet_layout), null, items,
                new int[] { BrowserIconView.INFO, BrowserIconView.TABS, BrowserIconView.INFO,
                        BrowserIconView.SPEED, BrowserIconView.TABS, BrowserIconView.CLOSE },
                null, null, new HomeDialogReturn(HOME_SECTION_MAIN), new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which == 0) showHomeTextSetting(false, HOME_SECTION_LAYOUT);
                        else if (which == 1) showHomeStringChoiceInSection(activity.getString(R.string.settings_home_sheet_layout), "home_layout",
                                new String[] { "center", "compact" },
                                new String[] { activity.getString(R.string.settings_home_value_center),
                                        activity.getString(R.string.settings_home_value_compact) }, value.layout, HOME_SECTION_LAYOUT);
                        else if (which == 2) toggleHomeBooleanInSection("home_show_clock", value.showClock, HOME_SECTION_LAYOUT);
                        else if (which == 3) showHomeStringChoiceInSection(activity.getString(R.string.settings_home_sheet_accent), "home_accent",
                                new String[] { "blue", "violet", "green", "orange", "rose", "teal" },
                                new String[] { activity.getString(R.string.settings_home_value_accent_blue),
                                        activity.getString(R.string.settings_home_value_accent_purple),
                                        activity.getString(R.string.settings_home_value_accent_green),
                                        activity.getString(R.string.settings_home_value_accent_orange),
                                        activity.getString(R.string.settings_home_value_accent_rose),
                                        activity.getString(R.string.settings_home_value_accent_teal) }, value.accent, HOME_SECTION_LAYOUT);
                        else if (which == 4) toggleHomeBooleanInSection("home_show_corner", value.showCornerBrand, HOME_SECTION_LAYOUT);
                        else confirmResetHomeCustomization(HOME_SECTION_LAYOUT);
                    }
                });
    }

    private void showLogoCustomization() {
        final HomePageConfig value = homePageConfig();
        ArrayList<String> labels = new ArrayList<String>();
        ArrayList<Integer> actions = new ArrayList<Integer>();
        labels.add(activity.getString(R.string.settings_home_row_logo_type, logoModeLabel(value)));
        actions.add(Integer.valueOf(0));
        if ("text".equals(value.logoMode)) {
            labels.add(activity.getString(R.string.settings_home_row_logo_text,
                    settingPreview(value.title, 18, "Median"))); actions.add(Integer.valueOf(1));
            labels.add(activity.getString(R.string.settings_home_row_logo_style, logoStyleLabel(value.logoStyle)));
            actions.add(Integer.valueOf(2));
            labels.add(activity.getString(R.string.settings_home_row_logo_typography, value.logoFontSize,
                    value.logoFontWeight,
                    logoLetterSpacingLabel(value.logoLetterSpacing))); actions.add(Integer.valueOf(3));
            labels.add(activity.getString(R.string.settings_home_row_logo_code)); actions.add(Integer.valueOf(7));
        } else if ("image".equals(value.logoMode)) {
            labels.add(value.hasLogo
                    ? activity.getString(R.string.settings_home_row_logo_replace)
                    : activity.getString(R.string.settings_home_row_logo_choose)); actions.add(Integer.valueOf(8));
            labels.add(activity.getString(R.string.settings_home_row_image_width, value.logoImageWidth)); actions.add(Integer.valueOf(9));
            labels.add(activity.getString(R.string.settings_home_row_image_height, value.logoImageHeight)); actions.add(Integer.valueOf(10));
            labels.add(activity.getString(R.string.settings_home_row_image_radius, value.logoImageRadius)); actions.add(Integer.valueOf(11));
        }
        final int[] mapped = new int[actions.size()];
        for (int i = 0; i < mapped.length; i++) mapped[i] = actions.get(i).intValue();
        String[] items = labels.toArray(new String[labels.size()]);
        int[] icons = new int[items.length];
        for (int i = 0; i < icons.length; i++) icons[i] = i == 0 ? BrowserIconView.INFO : BrowserIconView.SPEED;
        showActionSheet("Logo", null, items, icons,
                null, null, new HomeDialogReturn(HOME_SECTION_MAIN), new SheetHandler() {
            @Override public void onItem(int which) {
                int action = mapped[which];
                if (action == 0) showLogoModeChoice(value);
                else if (action == 1) showHomeTextSetting(true, HOME_SECTION_LOGO);
                else if (action == 2) showLogoStyleChoice(value, HOME_SECTION_LOGO);
                else if (action == 3) showLogoTypographyCustomization();
                else if (action == 7) showLogoCodeEditor(HOME_SECTION_LOGO);
                else if (action == 8) chooseHomeImage(HomeImageStore.Kind.LOGO, HOME_SECTION_LOGO);
                else if (action == 9) showHomeIntegerChoiceInSection(activity.getString(R.string.settings_home_sheet_image_width), "home_logo_image_width",
                        new int[] { 64, 88, 112, 132, 160, 200, 240 },
                        new String[] { "64 px", "88 px", "112 px", "132 px", "160 px", "200 px", "240 px" }, value.logoImageWidth, HOME_SECTION_LOGO);
                else if (action == 10) showHomeIntegerChoiceInSection(activity.getString(R.string.settings_home_sheet_image_height), "home_logo_image_height",
                        new int[] { 48, 64, 80, 96, 112, 144, 176 },
                        new String[] { "48 px", "64 px", "80 px", "96 px", "112 px", "144 px", "176 px" }, value.logoImageHeight, HOME_SECTION_LOGO);
                else showHomeIntegerChoiceInSection(activity.getString(R.string.settings_home_sheet_image_radius), "home_logo_image_radius",
                        new int[] { 0, 8, 16, 24, 32, 50 },
                        new String[] { "0%", "8%", "16%", "24%", "32%", activity.getString(R.string.settings_home_value_radius_circle) }, value.logoImageRadius, HOME_SECTION_LOGO);
            }
        });
    }

    private void showLogoTypographyCustomization() {
        final HomePageConfig value = homePageConfig();
        String[] items = new String[] {
                activity.getString(R.string.settings_home_row_font_size, value.logoFontSize),
                activity.getString(R.string.settings_home_row_font_weight, value.logoFontWeight),
                activity.getString(R.string.settings_home_row_letter_spacing,
                logoLetterSpacingLabel(value.logoLetterSpacing)),
                activity.getString(R.string.settings_home_row_gradient_angle,
                logoGradientAngleLabel(value.logoGradientAngle))
        };
        showActionSheet(activity.getString(R.string.settings_home_sheet_typography), null, items,
                new int[] { BrowserIconView.SPEED, BrowserIconView.SPEED, BrowserIconView.SPEED, BrowserIconView.SPEED },
                null, null, new HomeDialogReturn(HOME_SECTION_LOGO), new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which == 0) showHomeIntegerChoiceInSection(activity.getString(R.string.settings_home_sheet_logo_font_size), "home_logo_font_size",
                                new int[] { 28, 36, 44, 47, 52, 64, 72, 88 },
                                new String[] { "28 px", "36 px", "44 px", "47 px", "52 px", "64 px", "72 px", "88 px" }, value.logoFontSize, HOME_SECTION_LOGO);
                        else if (which == 1) showHomeIntegerChoiceInSection(activity.getString(R.string.settings_home_sheet_logo_font_weight), "home_logo_font_weight",
                                new int[] { 300, 400, 500, 600, 700, 800, 900 },
                                new String[] { activity.getString(R.string.settings_home_value_weight_thin),
                                        activity.getString(R.string.settings_home_value_weight_regular),
                                        activity.getString(R.string.settings_home_value_weight_medium),
                                        activity.getString(R.string.settings_home_value_weight_semibold),
                                        activity.getString(R.string.settings_home_value_weight_bold),
                                        activity.getString(R.string.settings_home_value_weight_extrabold),
                                        activity.getString(R.string.settings_home_value_weight_black) }, value.logoFontWeight, HOME_SECTION_LOGO);
                        else if (which == 2) showHomeIntegerChoiceInSection(activity.getString(R.string.settings_home_sheet_logo_letter_spacing), "home_logo_letter_spacing",
                                new int[] { -3, -2, -1, 0, 1, 2, 3, 4, 6, 8, 10 },
                                new String[] { "-3 px", "-2 px", "-1 px", activity.getString(R.string.settings_home_value_standard), "+1 px", "+2 px", "+3 px", "+4 px", "+6 px", "+8 px", "+10 px" }, value.logoLetterSpacing, HOME_SECTION_LOGO);
                        else showHomeIntegerChoiceInSection(activity.getString(R.string.settings_home_sheet_gradient_angle), "home_logo_gradient_angle",
                                new int[] { 90, 135, 180, 45, 0 },
                                new String[] { activity.getString(R.string.settings_home_value_angle_left),
                                        activity.getString(R.string.settings_home_value_angle_top_left),
                                        activity.getString(R.string.settings_home_value_angle_top),
                                        activity.getString(R.string.settings_home_value_angle_bottom_left),
                                        activity.getString(R.string.settings_home_value_angle_bottom) }, value.logoGradientAngle, HOME_SECTION_LOGO);
                    }
                });
    }

    private void showLogoModeChoice(final HomePageConfig value) {
        HomeDialogReturn back = new HomeDialogReturn(HOME_SECTION_LOGO);
        int checked;
        boolean defaults = "text".equals(value.logoMode) && "Median".equals(value.title) &&
                "median".equals(value.logoStyle) && value.logoFontSize == 47 &&
                value.logoFontWeight == 720 && value.logoLetterSpacing == 0;
        if ("none".equals(value.logoMode)) checked = 3;
        else if ("image".equals(value.logoMode)) checked = 2;
        else checked = defaults ? 0 : 1;
        new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.settings_home_sheet_logo_type)).setSingleChoiceItems(
                new String[] { activity.getString(R.string.settings_home_value_logo_default),
                                activity.getString(R.string.settings_home_value_logo_custom_text),
                                activity.getString(R.string.settings_home_value_logo_image),
                                activity.getString(R.string.settings_home_value_logo_none) }, checked,
                new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                        SharedPreferences.Editor editor = appearanceEdit();
                        if (which == 0) {
                            editor.putString("home_logo_mode", "text").putString("home_title", "Median")
                                    .putString("home_logo_style", "median").remove("home_logo_code")
                                    .putInt("home_logo_font_size", 47).putInt("home_logo_font_weight", 720)
                                    .putInt("home_logo_letter_spacing", 0).apply();
                            homeCustomizationChanged(activity.getString(R.string.settings_home_toast_logo_default), HOME_SECTION_LOGO);
                        } else if (which == 1) {
                            editor.putString("home_logo_mode", "text").apply();
                            homeCustomizationChanged(null, HOME_SECTION_LOGO);
                        } else if (which == 2) {
                            editor.putString("home_logo_mode", "image").apply();
                            if (value.hasLogo) homeCustomizationChanged(null, HOME_SECTION_LOGO);
                            else {
                                host.refreshHomeIfVisible();
                                chooseHomeImage(HomeImageStore.Kind.LOGO, HOME_SECTION_LOGO);
                            }
                        } else {
                            editor.putString("home_logo_mode", "none").apply();
                            homeCustomizationChanged(activity.getString(R.string.settings_home_toast_logo_hidden), HOME_SECTION_LOGO);
                        }
                    }
                }).setNegativeButton(activity.getString(R.string.chrome_action_cancel), back).setOnCancelListener(back).show();
    }

    private void showSearchCustomization() {
        final HomePageConfig value = homePageConfig();
        // D-12：引擎 chips 嵌在主页的 showSearch 分支里，搜索框隐藏时这个开关没有可见效果。
        // 行禁用需要宿主侧能力（Host 只透传 title/items/icons），这里用副标题点明前提，
        // 并在隐藏状态下补一句提示，避免用户以为开关坏了。
        String[] items = new String[] {
                activity.getString(R.string.settings_home_row_search_short, !value.showSearch
                        ? activity.getString(R.string.settings_home_value_hidden)
                        : ("glass".equals(value.searchStyle)
                                ? activity.getString(R.string.settings_home_value_frosted)
                                : activity.getString(R.string.settings_home_value_solid))),
                activity.getString(R.string.settings_home_row_engine_button, value.showEngines
                        ? activity.getString(R.string.settings_home_value_shown)
                        : activity.getString(R.string.settings_home_value_hidden)) +
                        (value.showSearch ? "" : activity.getString(R.string.settings_home_value_needs_search)),
                activity.getString(R.string.settings_home_row_default_engine, searchEngineLabel())
        };
        showActionSheet(activity.getString(R.string.settings_home_sheet_search), null, items,
                new int[] { BrowserIconView.SEARCH, BrowserIconView.SEARCH, BrowserIconView.SEARCH },
                null, null, new HomeDialogReturn(HOME_SECTION_MAIN), new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which == 0) showHomeSearchChoice(value, HOME_SECTION_SEARCH);
                        else if (which == 1) {
                            toggleHomeBooleanInSection("home_show_engines", value.showEngines, HOME_SECTION_SEARCH);
                            if (!value.showSearch) toast(activity.getString(R.string.settings_home_toast_engine_needs_search));
                        } else showSearchEngineDialog(new HomeDialogReturn(HOME_SECTION_SEARCH));
                    }
                });
    }

    private void showBackgroundCustomization() {
        final HomePageConfig value = homePageConfig();
        String[] items = new String[] {
                activity.getString(R.string.settings_home_row_wallpaper, value.hasWallpaper
                        ? activity.getString(R.string.settings_home_value_set)
                        : activity.getString(R.string.settings_home_value_default_solid)),
                activity.getString(R.string.settings_home_row_wallpaper_dim, value.wallpaperDim),
                activity.getString(R.string.settings_home_row_wallpaper_blur, value.wallpaperBlur == 0
                        ? activity.getString(R.string.settings_home_value_off)
                        : activity.getString(R.string.settings_home_value_px, value.wallpaperBlur)),
                activity.getString(R.string.settings_home_row_wallpaper_fit, "contain".equals(value.wallpaperFit)
                        ? activity.getString(R.string.settings_home_value_fit_contain)
                        : activity.getString(R.string.settings_home_value_fit_cover))
        };
        showActionSheet(activity.getString(R.string.settings_home_sheet_background), null, items,
                new int[] { BrowserIconView.DESKTOP, BrowserIconView.SHIELD, BrowserIconView.SPEED, BrowserIconView.DESKTOP },
                null, null, new HomeDialogReturn(HOME_SECTION_MAIN), new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which == 0) showHomeAssetActions(HomeImageStore.Kind.WALLPAPER);
                        else if (which == 1) showHomeIntegerChoiceInSection(activity.getString(R.string.settings_home_sheet_wallpaper_dim), "home_wallpaper_dim",
                                new int[] { 0, 15, 28, 40, 55, 70 }, new String[] { "0%", "15%", "28%", "40%", "55%", "70%" }, value.wallpaperDim, HOME_SECTION_BACKGROUND);
                        else if (which == 2) showHomeIntegerChoiceInSection(activity.getString(R.string.settings_home_sheet_wallpaper_blur), "home_wallpaper_blur",
                                new int[] { 0, 3, 6, 9, 12 }, new String[] { activity.getString(R.string.settings_home_value_off), "3 px", "6 px", "9 px", "12 px" }, value.wallpaperBlur, HOME_SECTION_BACKGROUND);
                        else showHomeStringChoiceInSection(activity.getString(R.string.settings_home_sheet_wallpaper_fit), "home_wallpaper_fit",
                                new String[] { "cover", "contain" },
                                new String[] { activity.getString(R.string.settings_home_value_fit_cover),
                                        activity.getString(R.string.settings_home_value_fit_contain) }, value.wallpaperFit, HOME_SECTION_BACKGROUND);
                    }
                });
    }

    private void showShortcutCustomization() {
        final HomePageConfig value = homePageConfig();
        String[] items = new String[] {
                activity.getString(R.string.settings_home_row_shortcuts_short, value.showShortcuts
                        ? activity.getString(R.string.settings_home_value_shown)
                        : activity.getString(R.string.settings_home_value_hidden)),
                activity.getString(R.string.settings_home_row_columns, value.shortcutColumns),
                activity.getString(R.string.settings_home_row_tile_shape,
                        tileShapeLabel(value.tileShape)),
                activity.getString(R.string.settings_home_action_manage_shortcuts)
        };
        showActionSheet(activity.getString(R.string.settings_home_sheet_shortcuts), null, items,
                new int[] { BrowserIconView.TABS, BrowserIconView.TABS, BrowserIconView.TABS, BrowserIconView.INFO },
                null, null, new HomeDialogReturn(HOME_SECTION_MAIN), new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which == 0) toggleHomeBooleanInSection("home_show_shortcuts", value.showShortcuts, HOME_SECTION_SHORTCUTS);
                        else if (which == 1) showHomeIntegerChoiceInSection(activity.getString(R.string.settings_home_sheet_shortcut_columns), "home_shortcut_columns",
                                new int[] { 3, 4, 5 }, new String[] { activity.getString(R.string.settings_home_value_columns, 3),
                                        activity.getString(R.string.settings_home_value_columns, 4),
                                        activity.getString(R.string.settings_home_value_columns, 5) }, value.shortcutColumns, HOME_SECTION_SHORTCUTS);
                        else if (which == 2) showHomeStringChoiceInSection(activity.getString(R.string.settings_home_sheet_tile_shape), "home_tile_shape",
                                new String[] { "rounded", "circle", "square" }, new String[] { activity.getString(R.string.settings_home_value_tile_rounded),
                                        activity.getString(R.string.settings_home_value_tile_circle),
                                        activity.getString(R.string.settings_home_value_tile_square) }, value.tileShape, HOME_SECTION_SHORTCUTS);
                        else openBookmarkManager(new HomeDialogReturn(HOME_SECTION_SHORTCUTS));
                    }
                });
    }

    private void showCustomCodeCustomization() {
        HomePageConfig value = homePageConfig();
        boolean hasCss = value.customCss.length() > 0;
        boolean hasHtml = CustomHomeHtml.valid(prefs.getString("home_custom_html", ""));
        String[] items = new String[] {
                activity.getString(R.string.settings_home_row_custom_css, hasCss
                        ? (value.customHtmlEnabled
                                ? activity.getString(R.string.settings_home_value_saved_not_shown)
                                : activity.getString(R.string.settings_home_value_enabled))
                        : activity.getString(R.string.settings_home_value_unset)),
                activity.getString(R.string.settings_home_row_full_html, value.customHtmlEnabled
                        ? activity.getString(R.string.settings_home_value_enabled)
                        : (hasHtml ? activity.getString(R.string.settings_home_value_saved)
                                : activity.getString(R.string.settings_home_value_unset)))
        };
        showActionSheet(activity.getString(R.string.settings_home_sheet_custom_home), null, items,
                new int[] { BrowserIconView.SPEED, BrowserIconView.SCRIPT },
                null, null, new HomeDialogReturn(HOME_SECTION_MAIN), new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which == 0) showCustomCssActions();
                        else showCustomHomeActions(HOME_SECTION_CODE);
                    }
                });
    }

    private void showCustomCssActions() {
        final String saved = CustomHomeCss.clean(prefs.getString("home_custom_css", ""));
        if (saved.length() == 0) { showCustomCssEditor(); return; }
        HomeDialogReturn back = new HomeDialogReturn(HOME_SECTION_CODE);
        new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.settings_home_dialog_custom_css))
                .setItems(new String[] { activity.getString(R.string.settings_home_action_edit_css),
                        activity.getString(R.string.settings_home_action_clear_css) }, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) showCustomCssEditor();
                        else {
                            appearanceEdit().remove("home_custom_css").apply();
                            homeCustomizationChanged(activity.getString(R.string.settings_home_toast_css_cleared), HOME_SECTION_CODE);
                        }
                    }
                }).setNegativeButton(activity.getString(R.string.chrome_action_cancel), back).setOnCancelListener(back).show();
    }

    private void showCustomCssEditor() {
        final EditText input = compactCodeEditor();
        final HomeDialogReturn back = new HomeDialogReturn(HOME_SECTION_CODE);
        String saved = CustomHomeCss.clean(prefs.getString("home_custom_css", ""));
        String example = activity.getString(R.string.settings_home_css_example);
        input.setText(saved.length() == 0 ? example : saved);
        input.setHint(example);
        final AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.settings_home_dialog_custom_css))
                .setMessage(activity.getString(R.string.settings_home_dialog_css_message))
                .setView(input).setPositiveButton(activity.getString(R.string.settings_home_action_save_and_use), null)
                .setNeutralButton(activity.getString(R.string.settings_home_action_example), null)
                .setNegativeButton(activity.getString(R.string.chrome_action_cancel), back).create();
        dialog.setOnCancelListener(back);
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        input.setText(activity.getString(R.string.settings_home_css_example));
                        input.setSelection(input.length());
                    }
                });
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        String raw = input.getText().toString().trim();
                        if (raw.length() == 0) { toast(activity.getString(R.string.settings_home_toast_css_empty)); return; }
                        String error = CustomHomeCss.error(raw);
                        if (error.length() > 0) { toast(customCssErrorText(error)); return; }
                        appearanceEdit().putString("home_custom_css", raw)
                                .putBoolean("home_custom_html_enabled", false).apply();
                        dialog.dismiss();
                        homeCustomizationChanged(activity.getString(R.string.settings_home_toast_css_enabled), HOME_SECTION_CODE);
                    }
                });
            }
        });
        dialog.show();
    }

    /**
     * Maps a {@link CustomHomeCss#error(String)} reason code onto its localized message.
     *
     * <p>Every {@link CustomHomeCss#errorTextId(String)} identity has an explicit branch, including
     * {@code TEXT_STYLE_TAG}; an unidentifiable code falls to {@code settings_home_css_error_unknown}
     * rather than to a specific message the user cannot act on. Pinned by
     * {@code tools/check_css_error_map.py} and {@code tools/tests/CssErrorMapSelfTest.java}.
     */
    private String customCssErrorText(String reason) {
        switch (CustomHomeCss.errorTextId(reason)) {
            case CustomHomeCss.TEXT_TOO_LARGE: return activity.getString(R.string.settings_home_css_error_too_large);
            case CustomHomeCss.TEXT_STYLE_TAG: return activity.getString(R.string.settings_home_css_error_style_tag);
            case CustomHomeCss.TEXT_ESCAPE_SEQUENCE: return activity.getString(R.string.settings_home_css_error_escape_sequence);
            case CustomHomeCss.TEXT_IMPORT: return activity.getString(R.string.settings_home_css_error_import);
            case CustomHomeCss.TEXT_EXTERNAL_URL: return activity.getString(R.string.settings_home_css_error_external_url);
            case CustomHomeCss.TEXT_EXPRESSION: return activity.getString(R.string.settings_home_css_error_expression);
            case CustomHomeCss.TEXT_LEGACY_BEHAVIOR: return activity.getString(R.string.settings_home_css_error_legacy_behavior);
            default: return activity.getString(R.string.settings_home_css_error_unknown);
        }
    }

    private EditText compactCodeEditor() {
        EditText input = new EditText(activity);
        input.setMinLines(4);
        input.setMaxLines(8);
        input.setMinHeight(dp(132));
        input.setMaxHeight(dp(238));
        input.setVerticalScrollBarEnabled(true);
        input.setHorizontallyScrolling(false);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setTypeface(android.graphics.Typeface.MONOSPACE);
        input.setTextSize(13.5f);
        input.setTextColor(host.isNightMode() ? DARK_TEXT : TEXT);
        input.setHintTextColor(host.isNightMode() ? DARK_MUTED : MUTED);
        input.setBackground(roundRect(host.isNightMode() ? DARK_SURFACE : SURFACE, 12));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE |
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setPadding(dp(14), dp(10), dp(14), dp(10));
        return input;
    }

    private void showCustomHomeActions() { showCustomHomeActions(HOME_SECTION_MAIN); }

    private void showCustomHomeActions(final int returnSection) {
        final String saved = prefs.getString("home_custom_html", "");
        if (!CustomHomeHtml.valid(saved)) { showCustomHomeEditor(returnSection); return; }
        final boolean enabled = prefs.getBoolean("home_custom_html_enabled", false);
        HomeDialogReturn back = new HomeDialogReturn(returnSection);
        new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.settings_home_dialog_full_html))
                .setItems(new String[] { activity.getString(R.string.settings_home_action_edit_html),
                                enabled ? activity.getString(R.string.settings_home_action_disable_html)
                                        : activity.getString(R.string.settings_home_action_enable_html),
                                activity.getString(R.string.settings_home_action_delete_html) },
                        new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                if (which == 0) showCustomHomeEditor(returnSection);
                                else if (which == 1) {
                                    appearanceEdit().putBoolean("home_custom_html_enabled", !enabled).apply();
                                    homeCustomizationChanged(enabled ? activity.getString(R.string.settings_home_toast_html_disabled)
                        : activity.getString(R.string.settings_home_toast_html_enabled), returnSection);
                                } else confirmDeleteCustomHome(returnSection);
                            }
                        }).setNegativeButton(activity.getString(R.string.chrome_action_cancel), back).setOnCancelListener(back).show();
    }

    private void showCustomHomeEditor(final int returnSection) {
        final EditText input = compactCodeEditor();
        final HomeDialogReturn back = new HomeDialogReturn(returnSection);
        String saved = prefs.getString("home_custom_html", "");
        String example = activity.getString(R.string.settings_home_html_example);
        input.setText(CustomHomeHtml.valid(saved) ? saved : example);
        input.setHint(example);
        final AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.settings_home_dialog_custom_html))
                .setMessage(activity.getString(R.string.settings_home_dialog_html_message))
                .setView(input).setPositiveButton(activity.getString(R.string.settings_home_action_save_and_enable), null)
                .setNeutralButton(activity.getString(R.string.settings_home_action_example), null)
                .setNegativeButton(activity.getString(R.string.chrome_action_cancel), back).create();
        dialog.setOnCancelListener(back);
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        input.setText(activity.getString(R.string.settings_home_html_example));
                        input.setSelection(input.length());
                    }
                });
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        String raw = input.getText().toString().trim();
                        if (raw.length() == 0) { toast(activity.getString(R.string.settings_home_toast_html_empty)); return; }
                        if (raw.getBytes(StandardCharsets.UTF_8).length > CustomHomeHtml.MAX_LENGTH) {
                            toast(activity.getString(R.string.settings_home_toast_html_too_large)); return;
                        }
                        long previous = Math.max(0L, prefs.getLong("home_custom_html_version", 0L));
                        long next = previous == Long.MAX_VALUE ? 1L : previous + 1L;
                        boolean saved = appearanceEdit().putString("home_custom_html", raw)
                                .putBoolean("home_custom_html_enabled", true)
                                .putLong("home_custom_html_version", next).commit();
                        if (!saved) { toast(activity.getString(R.string.settings_home_toast_custom_home_save_failed)); return; }
                        dialog.dismiss();
                        homeCustomizationChanged(activity.getString(R.string.settings_home_toast_html_saved_enabled), returnSection);
                    }
                });
            }
        });
        dialog.show();
    }

    private void confirmDeleteCustomHome(final int returnSection) {
        HomeDialogReturn back = new HomeDialogReturn(returnSection);
        new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.settings_home_dialog_delete_custom_home))
                .setMessage(activity.getString(R.string.settings_home_dialog_delete_html_message))
                .setPositiveButton(activity.getString(R.string.chrome_action_delete), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        appearanceEdit().remove("home_custom_html").remove("home_custom_html_enabled")
                                .remove("home_custom_html_version").apply();
                        homeCustomizationChanged(activity.getString(R.string.settings_home_toast_html_deleted), returnSection);
                    }
                }).setNegativeButton(activity.getString(R.string.chrome_action_cancel), back).setOnCancelListener(back).show();
    }

    private void showHomeAssetActions(final HomeImageStore.Kind kind) {
        final int returnSection = kind == HomeImageStore.Kind.WALLPAPER ? HOME_SECTION_BACKGROUND : HOME_SECTION_LOGO;
        if (homeImages == null || !homeImages.has(kind)) { chooseHomeImage(kind, returnSection); return; }
        String label = kind == HomeImageStore.Kind.WALLPAPER
                ? activity.getString(R.string.settings_home_value_wallpaper) : "Logo";
        HomeDialogReturn back = new HomeDialogReturn(returnSection);
        new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.settings_home_dialog_asset_title, label))
                .setItems(new String[] { activity.getString(R.string.settings_home_action_replace_image),
                        activity.getString(R.string.settings_home_action_remove_custom_asset, label) }, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) chooseHomeImage(kind, returnSection);
                        else {
                            homeImages.remove(kind);
                            if (kind == HomeImageStore.Kind.LOGO) appearanceEdit().putString("home_logo_mode", "text").apply();
                            homeCustomizationChanged(kind == HomeImageStore.Kind.WALLPAPER ?
                                    activity.getString(R.string.settings_home_toast_background_reset)
                                    : activity.getString(R.string.settings_home_toast_text_logo_restored), returnSection);
                        }
                    }
                }).setNegativeButton(activity.getString(R.string.chrome_action_cancel), back).setOnCancelListener(back).show();
    }

    private void chooseHomeImage(HomeImageStore.Kind kind, int returnSection) {
        pendingHomeImageReturnSection = returnSection;
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivityForResult(intent, kind == HomeImageStore.Kind.WALLPAPER ? REQUEST_WALLPAPER : REQUEST_LOGO);
        } catch (Exception error) {
            toast(activity.getString(R.string.settings_home_toast_no_image_picker));
            continueHomeSection(pendingHomeImageReturnSection);
        }
    }

    private void importHomeImage(final Uri uri, final HomeImageStore.Kind kind) {
        if (isInactive()) return;
        if (uri == null || homeImages == null || !queue.isAvailable()) {
            toast(activity.getString(R.string.settings_home_toast_image_read_failed));
            continueHomeSection(pendingHomeImageReturnSection);
            return;
        }
        toast(kind == HomeImageStore.Kind.WALLPAPER
                ? activity.getString(R.string.settings_home_toast_optimizing_wallpaper)
                : activity.getString(R.string.settings_home_toast_optimizing_logo));
        try {
            queue.execute(new Runnable() {
                @Override public void run() {
                    if (closed) return;
                    Exception failure = null;
                    try { homeImages.save(uri, kind); }
                    catch (Exception error) { failure = error; }
                    if (closed) return;
                    final Exception result = failure;
                    uiHandler.post(new Runnable() {
                        @Override public void run() {
                            if (isInactive()) return;
                            if (result != null) {
                                toast(activity.getString(R.string.settings_home_toast_image_failed,
                                ErrorText.message(result, 180)));
                                continueHomeSection(pendingHomeImageReturnSection);
                                return;
                            }
                            if (kind == HomeImageStore.Kind.LOGO)
                                appearanceEdit().putString("home_logo_mode", "image").apply();
                            homeCustomizationChanged(kind == HomeImageStore.Kind.WALLPAPER ?
                                    activity.getString(R.string.settings_home_toast_wallpaper_updated)
                            : activity.getString(R.string.settings_home_toast_logo_updated), pendingHomeImageReturnSection);
                        }
                    });
                }
            });
        } catch (RuntimeException rejected) {
            toast(activity.getString(R.string.settings_home_toast_image_queue_busy));
            continueHomeSection(pendingHomeImageReturnSection);
        }
    }

    private void showHomeTextSetting(final boolean title) { showHomeTextSetting(title, HOME_SECTION_MAIN); }

    private void showHomeTextSetting(final boolean title, final int returnSection) {
        final EditText input = new EditText(activity);
        HomeDialogReturn back = new HomeDialogReturn(returnSection);
        input.setSingleLine(true);
        input.setText(title ? homePageConfig().title : homePageConfig().subtitle);
        input.setHint(title ? "Median" : activity.getString(R.string.settings_home_hint_subtitle_example));
        input.setSelectAllOnFocus(true);
        input.setPadding(dp(16), dp(8), dp(16), dp(8));
        new AlertDialog.Builder(activity).setTitle(title ? activity.getString(R.string.settings_home_dialog_logo_text)
                : activity.getString(R.string.settings_home_dialog_home_subtitle))
                .setMessage(title ? activity.getString(R.string.settings_home_dialog_logo_text_message)
                : activity.getString(R.string.settings_home_dialog_subtitle_message))
                .setView(input).setPositiveButton(activity.getString(R.string.chrome_action_save), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        String value = title ? HomePageConfig.cleanTitle(input.getText().toString()) :
                                HomePageConfig.cleanSubtitle(input.getText().toString());
                        SharedPreferences.Editor editor = appearanceEdit().putString(title ? "home_title" : "home_subtitle", value);
                        if (title) {
                            editor.putString("home_logo_mode", "text");
                            if ("custom".equals(homePageConfig().logoStyle))
                                editor.putString("home_logo_style", "median").remove("home_logo_code");
                        }
                        editor.apply();
                        homeCustomizationChanged(title ? activity.getString(R.string.settings_home_toast_logo_text_updated)
                        : activity.getString(R.string.settings_home_toast_subtitle_updated), returnSection);
                    }
                }).setNegativeButton(activity.getString(R.string.chrome_action_cancel), back).setOnCancelListener(back).show();
    }

    private void showLogoStyleChoice(final HomePageConfig value) { showLogoStyleChoice(value, HOME_SECTION_MAIN); }

    private void showLogoStyleChoice(final HomePageConfig value, final int returnSection) {
        final String[] styles = new String[] { "median", "google", "aurora", "sunset", "ocean", "rose_gold", "custom" };
        String[] labels = new String[] {
                activity.getString(R.string.settings_home_value_style_median),
                activity.getString(R.string.settings_home_value_style_google),
                activity.getString(R.string.settings_home_value_style_aurora),
                activity.getString(R.string.settings_home_value_style_sunset),
                activity.getString(R.string.settings_home_value_style_ocean),
                activity.getString(R.string.settings_home_value_style_rose_gold),
                activity.getString(R.string.settings_home_value_style_custom) };
        HomeDialogReturn back = new HomeDialogReturn(returnSection);
        int checked = 0;
        for (int i = 0; i < styles.length; i++) if (styles[i].equals(value.logoStyle)) checked = i;
        new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.settings_home_dialog_logo_style)).setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface dialog, int which) {
                String style = styles[which];
                dialog.dismiss();
                if ("custom".equals(style)) {
                    showLogoCodeEditor(returnSection);
                    return;
                }
                appearanceEdit().putString("home_logo_style", style)
                        .putString("home_logo_mode", "text").apply();
                homeCustomizationChanged(null, returnSection);
            }
        }).setNegativeButton(activity.getString(R.string.chrome_action_cancel), back).setOnCancelListener(back).show();
    }

    private void showLogoCodeEditor() { showLogoCodeEditor(HOME_SECTION_MAIN); }

    private void showLogoCodeEditor(final int returnSection) {
        final EditText input = new EditText(activity);
        final HomeDialogReturn back = new HomeDialogReturn(returnSection);
        String saved = homePageConfig().logoCode;
        String example = LogoMarkup.gradientExample(homePageConfig().title);
        input.setText(saved.length() == 0 ? example : saved);
        input.setHint(example);
        input.setMinLines(5);
        input.setMaxLines(9);
        input.setHorizontallyScrolling(false);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setTypeface(android.graphics.Typeface.MONOSPACE);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setPadding(dp(14), dp(10), dp(14), dp(10));
        final AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.settings_home_dialog_custom_logo))
                .setMessage(activity.getString(R.string.settings_home_dialog_custom_logo_message))
                .setView(input).setPositiveButton(activity.getString(R.string.chrome_action_save), null)
                .setNeutralButton(activity.getString(R.string.settings_home_action_google_example), null)
                .setNegativeButton(activity.getString(R.string.chrome_action_cancel), back).create();
        dialog.setOnCancelListener(back);
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) { input.setText(LogoMarkup.GOOGLE_CODE); input.setSelection(input.length()); }
                });
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        LogoMarkup.Result parsed = LogoMarkup.parse(input.getText().toString(), homePageConfig().logoGradientAngle);
                        if (!parsed.valid()) { toast(parsed.error); return; }
                        appearanceEdit().putString("home_logo_mode", "text")
                                .putString("home_logo_style", "custom")
                                .putString("home_logo_code", LogoMarkup.clean(input.getText().toString()))
                                .putString("home_title", HomePageConfig.cleanTitle(parsed.plainText)).apply();
                        dialog.dismiss();
                        homeCustomizationChanged(activity.getString(R.string.settings_home_toast_custom_logo_saved), returnSection);
                    }
                });
            }
        });
        dialog.show();
    }

    private void showHomeStringChoice(String title, final String key, final String[] values,
                                      String[] labels, String current) {
        showHomeStringChoiceInSection(title, key, values, labels, current, HOME_SECTION_MAIN);
    }

    private void showHomeStringChoiceInSection(String title, final String key, final String[] values,
                                      String[] labels, String current, final int returnSection) {
        HomeDialogReturn back = new HomeDialogReturn(returnSection);
        int checked = 0;
        for (int i = 0; i < values.length; i++) if (values[i].equals(current)) checked = i;
        new AlertDialog.Builder(activity).setTitle(title).setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface dialog, int which) {
                appearanceEdit().putString(key, values[which]).apply();
                dialog.dismiss();
                homeCustomizationChanged(null, returnSection);
            }
        }).setNegativeButton(activity.getString(R.string.chrome_action_cancel), back).setOnCancelListener(back).show();
    }

    private void showHomeIntegerChoice(String title, final String key, final int[] values,
                                       String[] labels, int current) {
        showHomeIntegerChoiceInSection(title, key, values, labels, current, HOME_SECTION_MAIN);
    }

    private void showHomeIntegerChoiceInSection(String title, final String key, final int[] values,
                                       String[] labels, int current, final int returnSection) {
        HomeDialogReturn back = new HomeDialogReturn(returnSection);
        int checked = 0;
        for (int i = 0; i < values.length; i++) if (values[i] == current) checked = i;
        new AlertDialog.Builder(activity).setTitle(title).setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface dialog, int which) {
                appearanceEdit().putInt(key, values[which]).apply();
                dialog.dismiss();
                homeCustomizationChanged(null, returnSection);
            }
        }).setNegativeButton(activity.getString(R.string.chrome_action_cancel), back).setOnCancelListener(back).show();
    }

    private void showHomeSearchChoice(HomePageConfig value) { showHomeSearchChoice(value, HOME_SECTION_MAIN); }

    private void showHomeSearchChoice(HomePageConfig value, final int returnSection) {
        HomeDialogReturn back = new HomeDialogReturn(returnSection);
        int checked = !value.showSearch ? 2 : ("glass".equals(value.searchStyle) ? 1 : 0);
        new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.settings_home_sheet_search)).setSingleChoiceItems(
                new String[] { activity.getString(R.string.settings_home_value_search_solid),
                                activity.getString(R.string.settings_home_value_search_frosted),
                                activity.getString(R.string.settings_home_value_hidden) }, checked, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        SharedPreferences.Editor editor = appearanceEdit().putBoolean("home_show_search", which != 2);
                        if (which != 2) editor.putString("home_search_style", which == 1 ? "glass" : "solid");
                        editor.apply();
                        dialog.dismiss();
                        homeCustomizationChanged(null, returnSection);
                    }
                }).setNegativeButton(activity.getString(R.string.chrome_action_cancel), back).setOnCancelListener(back).show();
    }

    private void toggleHomeBoolean(String key, boolean current) {
        toggleHomeBooleanInSection(key, current, HOME_SECTION_MAIN);
    }

    private void toggleHomeBooleanInSection(String key, boolean current, int returnSection) {
        appearanceEdit().putBoolean(key, !current).apply();
        homeCustomizationChanged(null, returnSection);
    }

    private void confirmResetHomeCustomization(final int returnSection) {
        HomeDialogReturn back = new HomeDialogReturn(returnSection);
        new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.settings_home_dialog_reset_title))
                .setMessage(activity.getString(R.string.settings_home_dialog_reset_message))
                .setPositiveButton(activity.getString(R.string.settings_home_action_reset), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        SharedPreferences.Editor editor = appearanceEdit();
                        String[] keys = new String[] { "home_title", "home_subtitle", "home_accent", "home_wallpaper_dim",
                                "home_logo_style", "home_logo_code", "home_logo_letter_spacing", "home_logo_gradient_angle",
                                "home_logo_mode", "home_logo_font_size", "home_logo_font_weight", "home_logo_image_width",
                                "home_logo_image_height", "home_logo_image_radius", "home_custom_css",
                                "home_wallpaper_blur", "home_wallpaper_fit", "home_search_style", "home_layout",
                                "home_tile_shape", "home_shortcut_columns", "home_show_search", "home_show_engines",
                                "home_show_shortcuts", "home_show_corner", "home_show_clock", "home_custom_html",
                                "home_custom_html_enabled", "home_custom_html_version" };
                        for (String key : keys) editor.remove(key);
                        editor.apply();
                        if (homeImages != null) homeImages.removeAll();
                        homeCustomizationChanged(activity.getString(R.string.settings_home_toast_home_reset), returnSection);
                    }
                }).setNegativeButton(activity.getString(R.string.chrome_action_cancel), back).setOnCancelListener(back).show();
    }

    private void homeCustomizationChanged(String message) {
        homeCustomizationChanged(message, HOME_SECTION_MAIN);
    }

    private void homeCustomizationChanged(String message, int returnSection) {
        if (isInactive()) return;
        host.refreshHomeIfVisible();
        if (message != null && message.length() > 0) toast(message);
        continueHomeSection(returnSection);
    }

    private void continueHomeCustomization() {
        continueHomeSection(HOME_SECTION_MAIN);
    }

    private void continueHomeSection(final int section) {
        postAfterUiTransition(new HomeDialogReturn(section));
    }

    private void showHomeSection(int section) {
        if (isInactive()) return;
        if (section == HOME_SECTION_LAYOUT) showHomeLayoutCustomization();
        else if (section == HOME_SECTION_LOGO) showLogoCustomization();
        else if (section == HOME_SECTION_SEARCH) showSearchCustomization();
        else if (section == HOME_SECTION_BACKGROUND) showBackgroundCustomization();
        else if (section == HOME_SECTION_SHORTCUTS) showShortcutCustomization();
        else if (section == HOME_SECTION_CODE) showCustomCodeCustomization();
        else showHomeCustomizationPanel();
    }

    private static String settingPreview(String value, int max, String empty) {
        String clean = value == null ? "" : value.trim();
        if (clean.length() == 0) return empty;
        return UiText.ellipsize(clean, max);
    }

    private String accentLabel(String value) {
        if ("violet".equals(value)) return activity.getString(R.string.settings_home_value_accent_purple);
        if ("green".equals(value)) return activity.getString(R.string.settings_home_value_accent_green);
        if ("orange".equals(value)) return activity.getString(R.string.settings_home_value_accent_orange);
        if ("rose".equals(value)) return activity.getString(R.string.settings_home_value_accent_rose);
        if ("teal".equals(value)) return activity.getString(R.string.settings_home_value_accent_teal);
        return activity.getString(R.string.settings_home_value_accent_blue);
    }

    private String tileShapeLabel(String value) {
        if ("circle".equals(value)) return activity.getString(R.string.settings_home_value_tile_circle);
        if ("square".equals(value)) return activity.getString(R.string.settings_home_value_tile_square);
        return activity.getString(R.string.settings_home_value_tile_rounded);
    }

    private String logoModeLabel(HomePageConfig value) {
        if (value == null || "none".equals(value.logoMode)) return activity.getString(R.string.settings_home_value_logo_none);
        if ("image".equals(value.logoMode)) return value.hasLogo
                ? activity.getString(R.string.settings_home_value_logo_image)
                : activity.getString(R.string.settings_home_value_logo_image_unpicked);
        return activity.getString(R.string.settings_home_value_logo_text_summary,
                settingPreview(value.title, 12, "Median"));
    }

    private String logoStyleLabel(String value) {
        if ("google".equals(value)) return activity.getString(R.string.settings_home_value_style_google);
        if ("aurora".equals(value)) return activity.getString(R.string.settings_home_value_style_aurora);
        if ("sunset".equals(value)) return activity.getString(R.string.settings_home_value_style_sunset);
        if ("ocean".equals(value)) return activity.getString(R.string.settings_home_value_style_ocean);
        if ("rose_gold".equals(value)) return activity.getString(R.string.settings_home_value_style_rose_gold);
        if ("custom".equals(value)) return activity.getString(R.string.settings_home_value_style_custom);
        return activity.getString(R.string.settings_home_value_style_median);
    }

    private String logoLetterSpacingLabel(int value) {
        if (value == 0) return activity.getString(R.string.settings_home_value_standard);
        return (value > 0 ? "+" : "") + value + " px";
    }

    private String logoGradientAngleLabel(int value) {
        if (value == 135) return activity.getString(R.string.settings_home_value_angle_top_left);
        if (value == 180) return activity.getString(R.string.settings_home_value_angle_top);
        if (value == 45) return activity.getString(R.string.settings_home_value_angle_bottom_left);
        if (value == 0) return activity.getString(R.string.settings_home_value_angle_bottom);
        if (value == 90) return activity.getString(R.string.settings_home_value_angle_left);
        return value + "°";
    }

    private HomePageConfig homePageConfig() { return host.homePageConfig(); }

    /**
     * 外观改动统一从这里取 editor：把「改前」配置写进同一个事务，撤销才有上一份配置可用；
     * 写入失败时改动与快照一起不生效，不会留下半份状态。
     */
    private SharedPreferences.Editor appearanceEdit() {
        SharedPreferences.Editor editor = prefs.edit();
        String snapshot = appearanceSnapshot();
        if (snapshot.length() > 0) editor.putString(SNAPSHOT_KEY, snapshot);
        return editor;
    }

    /** 只快照偏好项：壁纸/Logo 图片文件不参与（被删的图片文件无法用偏好还原）。 */
    private String appearanceSnapshot() {
        String[] values = appearanceValues(homePageConfig());
        if (values == null || values.length != SNAPSHOT_KEYS.length) return "";
        StringBuilder out = new StringBuilder(320).append(SNAPSHOT_VERSION);
        for (String item : values) out.append(SNAPSHOT_FIELD).append(item == null ? "" : item);
        return out.toString();
    }

    /** 顺序与 SNAPSHOT_KEYS 同一一下标对应（文本项在前，接着整数、布尔、长整数）。 */
    private static String[] appearanceValues(HomePageConfig value) {
        if (value == null) return null;
        return new String[] {
                value.title, value.subtitle, value.logoStyle, value.logoCode,
                value.logoMode, value.accent, value.wallpaperFit, value.searchStyle,
                value.layout, value.tileShape, value.customCss,
                String.valueOf(value.logoLetterSpacing), String.valueOf(value.logoGradientAngle),
                String.valueOf(value.logoFontSize), String.valueOf(value.logoFontWeight),
                String.valueOf(value.logoImageWidth), String.valueOf(value.logoImageHeight),
                String.valueOf(value.logoImageRadius), String.valueOf(value.wallpaperDim),
                String.valueOf(value.wallpaperBlur), String.valueOf(value.shortcutColumns),
                String.valueOf(value.showSearch), String.valueOf(value.showEngines),
                String.valueOf(value.showShortcuts), String.valueOf(value.showCornerBrand),
                String.valueOf(value.showClock), String.valueOf(value.customHtmlEnabled),
                String.valueOf(value.customHtmlVersion)
        };
    }

    /** 撤销上一次外观改动：撤销本身不产生新快照，否则反复点会在两种状态间来回翻转。 */
    private void restoreAppearanceSnapshot() {
        String snapshot = prefs.getString(SNAPSHOT_KEY, "");
        String[] fields = snapshot.length() == 0 ? new String[0]
                : snapshot.split(String.valueOf(SNAPSHOT_FIELD), -1);
        if (fields.length != SNAPSHOT_KEYS.length + 1 || !SNAPSHOT_VERSION.equals(fields[0])) {
            toast(activity.getString(R.string.settings_home_toast_nothing_to_undo));
            showHomeCustomizationPanel();
            return;
        }
        SharedPreferences.Editor editor = prefs.edit();
        for (int i = 0; i < SNAPSHOT_KEYS.length; i++) {
            String entry = SNAPSHOT_KEYS[i];
            String key = entry.substring(2);
            String text = fields[i + 1];
            char type = entry.charAt(0);
            if (type == 'i') editor.putInt(key, parseInt(text));
            else if (type == 'b') editor.putBoolean(key, Boolean.parseBoolean(text));
            else if (type == 'l') editor.putLong(key, parseLong(text));
            else editor.putString(key, text);
        }
        editor.remove(SNAPSHOT_KEY).apply();
        homeCustomizationChanged(activity.getString(R.string.settings_home_toast_undo_done), HOME_SECTION_MAIN);
    }

    private static int parseInt(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static long parseLong(String text) {
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }

    private String homeOpenBehaviorLabel() { return host.homeOpenBehaviorLabel(); }

    private String searchEngineLabel() { return host.searchEngineLabel(); }

    private void showSearchEngineDialog(Runnable returnAction) { host.showSearchEngineDialog(returnAction); }

    private void openBookmarkManager(Runnable returnAction) { host.openBookmarkManager(returnAction); }

    private void postAfterUiTransition(Runnable action) {
        if (!isInactive()) host.postAfterUiTransition(action);
    }

    private void toast(String message) {
        if (!isInactive()) host.toast(message);
    }

    private void showActionSheet(String title, String subtitle, String[] items, int[] icons,
                                 int[] rowKinds, String[] sectionHeaders, Runnable backAction,
                                 SheetHandler handler) {
        host.showActionSheet(title, subtitle, items, icons, backAction, handler);
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private GradientDrawable roundRect(int color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }
}

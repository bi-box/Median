// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.FrameLayout;

/**
 * Owns modal overlay state and lifecycle for full-screen library pages and bottom sheets.
 *
 * <p>The callers still build their own views and decide their back/dismiss actions; this class is
 * the single place that attaches them, tracks which one is active, hides the background from
 * accessibility, runs the close animation and handles back presses during it. Two invariants are
 * deliberately kept here:
 *
 * <ul>
 *   <li>C-06: after the close animation starts the active overlay is already {@code null}, so a
 *       second back press must be answered by {@link #finishDismissNow()} instead of falling
 *       through to WebView navigation.</li>
 *   <li>E-13: while any overlay is showing, the chrome and WebView leave the accessibility focus
 *       order; they are restored as soon as the close starts, matching the previous behaviour.</li>
 * </ul>
 */
final class OverlayController {
    interface Host {
        FrameLayout overlayRoot();
        FrameLayout browserChrome();
        WebView activeWebView();
        boolean reduceMotion();
        boolean activityDestroyed();
        void themeSheetTree(View panel);
        void beforeOverlayDismiss(View overlay);
        void cancelViewAnimationIfRunning(View view);
    }

    private final Host host;
    private View activeOverlay;
    private View activeOverlayPanel;
    private boolean activeOverlaySheet;
    private boolean dismissInProgress;
    // The close animation of the overlay being removed. Back during that window finishes the
    // close immediately instead of being dropped (C-06).
    private View dismissingView;
    private View dismissingPanel;
    private Runnable dismissCompletion;
    private Runnable backAction;
    private Runnable dismissAction;

    OverlayController(Host host) {
        this.host = host;
    }

    boolean isShowing() {
        return activeOverlay != null;
    }

    boolean isDismissing() {
        return dismissInProgress;
    }

    boolean isActive(View overlay) {
        return overlay != null && overlay == activeOverlay;
    }

    boolean isActivePanel(View panel) {
        return panel != null && panel == activeOverlayPanel;
    }

    /** Shows a bottom sheet: attach, expose accessibility, repaint for the theme, then animate in. */
    void showSheet(View overlay, View panel, Runnable backAction, Runnable dismissAction) {
        present(overlay, panel, true, backAction, dismissAction);
        host.themeSheetTree(panel);
        Motion.showSheet(overlay, panel, host.reduceMotion());
    }

    /** Shows a full-screen page and plays the page entrance transition. */
    void showPage(View overlay, View page, Runnable backAction, Runnable dismissAction) {
        present(overlay, page, false, backAction, dismissAction);
        Motion.showPage(overlay, page, host.reduceMotion());
    }

    /**
     * Re-attaches a page that stayed alive while an action sheet covered it. The page is already
     * fully opaque and must not replay its entrance animation (D-05).
     */
    void resumePage(View overlay, View page, Runnable backAction) {
        attach(overlay);
        install(overlay, page, false, backAction, null);
        overlay.setAlpha(1f);
    }

    private void present(View overlay, View panel, boolean sheet, Runnable backAction, Runnable dismissAction) {
        attach(overlay);
        install(overlay, panel, sheet, backAction, dismissAction);
    }

    private void attach(View overlay) {
        if (overlay == null) return;
        if (overlay.getParent() instanceof ViewGroup) ((ViewGroup) overlay.getParent()).removeView(overlay);
        FrameLayout root = host.overlayRoot();
        if (root != null) {
            root.addView(overlay, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    private void install(View overlay, View panel, boolean sheet,
                         Runnable backAction, Runnable dismissAction) {
        setBackgroundAccessibilityHidden(true);
        activeOverlay = overlay;
        activeOverlayPanel = panel;
        activeOverlaySheet = sheet;
        this.backAction = backAction;
        this.dismissAction = dismissAction;
        dismissInProgress = false;
    }

    /**
     * An open sheet was painted for the palette that is being replaced; repaint its tagged tree
     * instead of leaving a half-themed panel on screen.
     */
    void refreshTheme() {
        if (activeOverlayPanel != null && activeOverlaySheet) host.themeSheetTree(activeOverlayPanel);
    }

    /**
     * A modal overlay owns the screen: the chrome and page behind it must leave the accessibility
     * focus order, otherwise TalkBack walks into content the user cannot see (E-13).
     */
    private void setBackgroundAccessibilityHidden(boolean hidden) {
        FrameLayout chrome = host.browserChrome();
        if (chrome == null) return;
        int mode = hidden ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO;
        chrome.setImportantForAccessibility(mode);
        // WebView hosts its own virtual accessibility tree (Chromium), which keeps exposing
        // page nodes even when an ancestor is hidden; the WebView itself has to be told.
        WebView web = host.activeWebView();
        if (web != null) web.setImportantForAccessibility(mode);
    }

    /** Closes the active overlay with the regular exit animation. */
    void dismiss() {
        if (activeOverlay == null) return;
        host.beforeOverlayDismiss(activeOverlay);
        final View removing = activeOverlay;
        final View panel = activeOverlayPanel;
        final boolean sheet = activeOverlaySheet;
        final Runnable action = dismissAction;
        setBackgroundAccessibilityHidden(false);
        activeOverlay = null;
        activeOverlayPanel = null;
        backAction = null;
        dismissAction = null;
        activeOverlaySheet = false;
        dismissInProgress = true;
        final Runnable completion = new Runnable() {
            @Override public void run() {
                // Both the animation end action and a back press during the animation land here.
                if (dismissingView != removing) return;
                dismissingView = null;
                dismissingPanel = null;
                dismissCompletion = null;
                if (removing.getParent() instanceof ViewGroup) {
                    ((ViewGroup) removing.getParent()).removeView(removing);
                }
                dismissInProgress = false;
                if (!host.activityDestroyed() && action != null) action.run();
            }
        };
        dismissingView = removing;
        dismissingPanel = panel;
        dismissCompletion = completion;
        Motion.hideOverlay(removing, panel, sheet, host.reduceMotion(), completion);
    }

    /**
     * C-06: the close animation takes ~120 ms; a second back press inside it used to be swallowed.
     * Finish the close now (the animation never completes on its own after being cancelled), so
     * the next press is answered. The key itself must not fall through to the navigation chain.
     */
    void finishDismissNow() {
        View removing = dismissingView;
        if (removing != null) host.cancelViewAnimationIfRunning(removing);
        if (dismissingPanel != null) host.cancelViewAnimationIfRunning(dismissingPanel);
        Runnable completion = dismissCompletion;
        if (completion != null) completion.run();
        dismissInProgress = false;
    }

    /** Drops the overlay immediately when something else (navigation, a new page) takes over. */
    void dismissForNavigation() {
        if (activeOverlay == null) return;
        host.beforeOverlayDismiss(activeOverlay);
        View removing = activeOverlay;
        View panel = activeOverlayPanel;
        setBackgroundAccessibilityHidden(false);
        activeOverlay = null;
        activeOverlayPanel = null;
        backAction = null;
        dismissAction = null;
        activeOverlaySheet = false;
        dismissInProgress = false;
        host.cancelViewAnimationIfRunning(removing);
        host.cancelViewAnimationIfRunning(panel);
        if (removing.getParent() instanceof ViewGroup) ((ViewGroup) removing.getParent()).removeView(removing);
    }

    /** Handles the overlay's own back action, or closes it when it has none. */
    void navigateBack() {
        if (activeOverlay == null) return;
        Runnable action = backAction;
        if (action == null) {
            dismiss();
            return;
        }
        dismissForNavigation();
        action.run();
    }
}

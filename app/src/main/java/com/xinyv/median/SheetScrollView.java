// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.ScrollView;

/**
 * Scroll view that also drags its bottom sheet.
 *
 * <p>Sheet rows are clickable, so a plain touch listener on the sheet never sees the gesture. This
 * view watches the gesture itself: while the list is at the top a downward pull takes over the whole
 * panel, everything else (taps, flings, normal scrolling) is forwarded to the list untouched — the
 * same arbitration a platform bottom sheet performs.
 */
final class SheetScrollView extends ScrollView {

    /** Lets the host fade the scrim and finish the dismissal with its own animation. */
    interface Host {
        void onSheetDragMove(float fraction);

        void onSheetDragSettle(boolean dismiss);
    }

    private final View panel;
    private final Host host;
    private final float touchSlop;
    private final float dismissDistance;

    private float downRawX;
    private float downRawY;
    private float downPanelTranslation;
    private long downAt;
    private boolean dragging;
    private boolean cancelled;

    SheetScrollView(Context context, View panel, Host host, boolean reduceMotion) {
        super(context);
        this.panel = panel;
        this.host = host;
        this.touchSlop = Math.max(dp(8), ViewConfiguration.get(context).getScaledTouchSlop());
        this.dismissDistance = dp(120);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            // The DOWN itself goes to a row (rows are clickable), so onTouchEvent never sees it
            // and the drag baseline must be taken here. Without this reset shouldStartDrag()
            // measured against the previous gesture's start (0 on the first one), which made
            // every MOVE look like a huge downward pull and closed the sheet on any swipe.
            beginGesture(event);
        } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
            // A second finger is never a sheet pull: leave the gesture to the list.
            cancelled = true;
        }
        // A row may become the touch target (ripple, long press). Intercept the downward pull
        // before it turns into a scroll of the list.
        if (action == MotionEvent.ACTION_MOVE && shouldStartDrag(event)) {
            dragging = true;
            if (panel != null) panel.animate().setListener(null).withEndAction(null).cancel();
            return true;
        }
        return super.onInterceptTouchEvent(event);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            beginGesture(event);
            return super.onTouchEvent(event);
        }
        if (action == MotionEvent.ACTION_MOVE) {
            if (!dragging && !cancelled && shouldStartDrag(event)) {
                dragging = true;
                if (panel != null) panel.animate().setListener(null).withEndAction(null).cancel();
            }
            if (!dragging) return super.onTouchEvent(event);
            float dy = event.getRawY() - downRawY;
            float maximum = panel == null ? dp(480) : (panel.getHeight() > 0 ? panel.getHeight() : dp(480));
            float translation = Math.max(0f, Math.min(maximum, downPanelTranslation + dy));
            if (panel != null) panel.setTranslationY(translation);
            if (host != null && maximum > 0f) host.onSheetDragMove(Math.min(1f, translation / maximum));
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            boolean wasDragging = dragging;
            dragging = false;
            cancelled = false;
            if (!wasDragging) return super.onTouchEvent(event);
            float dy = event.getRawY() - downRawY;
            float dx = event.getRawX() - downRawX;
            long elapsed = Math.max(1L, event.getEventTime() - downAt);
            float threshold = Math.max(dp(64), panel == null || panel.getHeight() <= 0
                    ? dismissDistance : panel.getHeight() * .25f);
            boolean quickDismiss = dy >= dp(24) && dy * 1000f / elapsed >= dp(820);
            boolean dismiss = action == MotionEvent.ACTION_UP &&
                    (dy >= threshold || quickDismiss) && dy > Math.abs(dx) * 1.05f;
            if (host != null) host.onSheetDragSettle(dismiss);
            return true;
        }
        return super.onTouchEvent(event);
    }

    /** Records where the current gesture started; called from both touch entry points. */
    private void beginGesture(MotionEvent event) {
        downRawX = event.getRawX();
        downRawY = event.getRawY();
        downPanelTranslation = panel == null ? 0f : panel.getTranslationY();
        downAt = event.getEventTime();
        dragging = false;
        cancelled = false;
    }

    /** True when this gesture should pull the panel instead of scrolling the list. */
    private boolean shouldStartDrag(MotionEvent event) {
        float dx = event.getRawX() - downRawX;
        float dy = event.getRawY() - downRawY;
        if (dy > 0 && canScrollVertically(-1)) {
            // The list still has content above the viewport: let it scroll.
            cancelled = true;
            return false;
        }
        if (Math.abs(dx) <= touchSlop && Math.abs(dy) <= touchSlop) return false;
        if (dy > touchSlop && dy > Math.abs(dx) * 1.12f) return true;
        cancelled = true;
        return false;
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}

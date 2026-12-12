// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** Small, dependency-free vector icon view. Paths are decoded once and shared by every button. */
final class BrowserIconView extends View {
    static final int BACK = 1, FORWARD = 2, HOME = 3, TABS = 4, MENU = 5, RELOAD = 6,
            SHIELD = 7, SEARCH = 8, CLOSE = 9, PLUS = 10, KEY = 11, SPEED = 12,
            STORAGE = 13, DESKTOP = 14, SHARE = 15, INFO = 16, SCRIPT = 17,
            DOWNLOAD = 18, SETTINGS = 19, BOOKMARK = 20, HISTORY = 21,
            APPEARANCE = 22, COOKIE = 23, STARTUP = 24, DELETE = 25, CLEAN = 26,
            QR = 27;
    // Appended so the indices above (referenced as literals nowhere, but fixed by
    // MainActivity's icon mapping and by DATA) never shift.
    static final int LOCK = 28, WARN = 29, PRIVATE = 30, PAGE_TOOLS = 31, CHEVRON = 32;

    private static final String ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
    /* M/L: one point, C: three points, Z: close. Coordinates use a signed 1/100 grid.
       Index == icon constant, so entries must never be reordered and gaps stay as null.
       HOME/RELOAD were redrawn: below 54dp the old strings lost the house's bottom edge (reading
       as "back to top") and drew the reload arrow as an open ring with an inward hook (reading as
       a stopwatch). LOCK/WARN/PRIVATE/PAGE_TOOLS/CHEVRON are appended after QR so no index
       shifts. CHEVRON replaces the hard-coded "›" glyph so sheet rows mirror under RTL (E-15). */
    private static final String[] DATA = {
        null,
        "MMgL0gMMgLeOMMgLey",
        "MMgL0gM0gLiOM0gLiy",
        "MHiLgKL5iMOiLO3Ly3LyiMa3LapLmpLm3",
        null,
        "MLRL1RMLgL1gMLvL1v",
        "MgNCpNwTybC1jxspwCi1Z0TtCMnLeQXMeILsNLeSZ",
        "MgFCsM1M3NL0lCx1k8g_Cc8P1MlLJNCUMYJgF",
        "McMCnMwVwgCwrn0c0CR0IrIgCIVRMcMMosL37",
        "MPPLxxMxPLPx",
        "MMgL0gMgMLg0",
        "MVNCcNhShZChgclVlCOlJgJZCJSONVNMfhL24MsuLyoMy0L4u",
        "MHsCMWWNgNCqN0W5sMglLvWMenLij",
        "MLRCLI1I1RC1aLaLRLLwCL5151wL1RMLgCLp1p1g",
        "MHML5ML5vLHvZMgvLg5MT5Lt5",
        "MPgLxPMPgLxxMPaCXaXmPmCHmHaPaMxJC5J5VxVCpVpJxJMxrC5r53x3Cp3prxr",
        "MgJCtJ3T3gC3tt3g3CT3JtJgCJTTJgJMgULgWMgeLgv",
        "MZNLNgLZzMnNLzgLnzMkJLc3",
        "MgHLgtMTfLgtLtfMKuLK5L25L2u",
        "MgJCtJ3T3gC3tt3g3CT3JtJgCJTTJgJMgWCmWqaqgCqmmqgqCaqWmWgCWaaWgWM3gL9gMJgLDgMg3Lg9MgJLgDMwwL11MQQLLLMwQL1LMQwLL1",
        "MOHLyHLy6LguLO6Z",
        "MgICtI4T4gC4tt4g4CT4ItIgCITTIgIMggLgTMggLsn",
        "MgECjYod8gCojjog8CdoYjEgCYddYgEZ",
        "MgICtI4T4gC4tt4g4CT4ItIgCITTIgIMYYLZZMppLqqMVqLWr",
        "M0SCoFPKKeCFxb7txC2r5g0SMgELgi",
        "MQTLwTLw5LQ5ZMKLL2LMZELnEMabLawMmbLmw",
        "MO0LtMMJrLY4MNkLf0M0LL1MM4YL5Z",
        null,
        "MXZCXUbQgQClQpUpYMPYLxYLxyLPyZMgiLgo",
        "MgKL50LH0ZMgZLglMgsLgu",
        "MHhL5hMTgCUSaLgLCmLsStgMciLkiMWnCZnbpbsCbwZyWyCSyQwQsCQpSnVnZMqnCunwpwsCwwuyqyCnylwlsClpnnqnZ",
        "MPJLlJLxVLx3LP3ZMlJMlVLxVMWfLqfMgbLgjMWtLqtMlpLlx",
        "MOBLygLO_"
    };
    private static final Path[] PATHS = new Path[DATA.length];
    private static final Typeface BOLD = Typeface.create("sans", Typeface.BOLD);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float density;
    private final float minimumStrokeWidth;
    private int icon;
    private int count = 1;
    private String countText = "1";
    private boolean active;
    /** Caller-supplied label; {@link #composeDescription()} adds the live tab count to it. */
    private String label;
    /** Chrome foreground fallback; applyChromeTheme overrides it through {@link #setTintColor}. */
    private static final int DEFAULT_TINT = 0xFF3C4043;
    /** Selected/active accent; {@link #setActiveColor} lets applyChromeTheme follow the palette. */
    private static final int DEFAULT_ACTIVE_TINT = Theme.ACCENT_LIGHT;
    /** Pressed-halo alpha (12%). Derived per tint so a dark-theme foreground gets a light halo. */
    private static final int PRESSED_ALPHA = 0x1F;
    private int tintColor = DEFAULT_TINT;
    private int activeColor = DEFAULT_ACTIVE_TINT;
    private int pressedColor = pressedHalo(DEFAULT_TINT);
    private int pressedActiveColor = pressedHalo(DEFAULT_ACTIVE_TINT);

    BrowserIconView(Context context, int icon) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        minimumStrokeWidth = 1.75f * density;
        this.icon = icon;
        setClickable(true);
        setFocusable(true);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        // WCAG 2.5.8 / the project's own ICON_TARGET_DP: a 40dp icon is below the 48dp target.
        setMinimumWidth(dp(48));
        setMinimumHeight(dp(48));
    }

    void setIcon(int value) {
        if (icon != value) {
            icon = value;
            updateAccessibilityDescription();
            invalidate();
        }
    }

    void setActive(boolean value) {
        if (active != value) {
            active = value;
            // Expose the selected state so TalkBack can say which surface the count belongs to
            // (E-12); the drawn accent alone is invisible to assistive tech.
            setSelected(value);
            invalidate();
        }
    }

    /**
     * The tab button carries a live count drawn into the canvas, which assistive tech cannot see.
     * The caller's label is remembered and re-composed with the count (E-12).
     */
    @Override public void setContentDescription(CharSequence description) {
        label = description == null ? null : description.toString();
        super.setContentDescription(composeDescription());
    }

    private CharSequence composeDescription() {
        if (label == null) return null;
        if (icon != TABS || count <= 1) return label;
        return getContext().getString(R.string.chrome_a11y_tabs_badge, label, countText);
    }

    private void updateAccessibilityDescription() {
        if (label == null) return;
        super.setContentDescription(composeDescription());
    }
    void setTintColor(int value) {
        if (tintColor == value) return;
        tintColor = value;
        // The halo must follow the tint: a fixed #5F6368 halo is invisible over the dark chrome
        // (#0A0D12) while a near-white foreground needs a light one.
        pressedColor = pressedHalo(value);
        invalidate();
    }

    /**
     * Selected/active accent. The chrome palette switches between light and dark at runtime, and
     * the old hard-coded #1A73E8 was neither of them (A-11).
     */
    void setActiveColor(int value) {
        if (activeColor == value) return;
        activeColor = value;
        pressedActiveColor = pressedHalo(value);
        invalidate();
    }

    void setCount(int value) {
        if (count == value) return;
        count = value;
        countText = value > 99 ? "99" : String.valueOf(Math.max(1, value));
        updateAccessibilityDescription();
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float width = getWidth(), height = getHeight(), size = Math.min(width, height);
        float cx = width * .5f, cy = height * .5f;
        if (isPressed()) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(active ? pressedActiveColor : pressedColor);
            canvas.drawCircle(cx, cy, size * .38f, paint);
        }
        if (isFocused()) {
            // Keyboard/TV/Switch Access users had no focus indicator in the chrome at all
            // (WCAG 2.4.7, E-06): draw a 2dp accent ring inside the touch target.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2f * density, 2f));
            paint.setColor(active ? activeColor : tintColor);
            float inset = Math.max(2f * density, 1f);
            rect.set(inset, inset, width - inset, height - inset);
            canvas.drawRoundRect(rect, size * .18f, size * .18f, paint);
        }
        paint.setColor(active ? activeColor : tintColor);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(minimumStrokeWidth, size * .044f));
        if (icon == TABS) {
            rect.set(cx - size * .22f, cy - size * .22f, cx + size * .22f, cy + size * .22f);
            canvas.drawRoundRect(rect, size * .06f, size * .06f, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(BOLD);
            paint.setTextSize(count > 9 ? size * .22f : size * .27f);
            canvas.drawText(countText, cx, cy - (paint.ascent() + paint.descent()) * .5f, paint);
            return;
        }
        if (icon == QR) {
            float outer = size * .18f;
            float inner = size * .075f;
            float left = cx - size * .23f, top = cy - size * .23f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(minimumStrokeWidth, size * .042f));
            rect.set(left, top, left + outer, top + outer);
            canvas.drawRect(rect, paint);
            rect.offset(size * .28f, 0);
            canvas.drawRect(rect, paint);
            rect.offset(-size * .28f, size * .28f);
            canvas.drawRect(rect, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawRect(left + size * .053f, top + size * .053f,
                    left + size * .053f + inner, top + size * .053f + inner, paint);
            canvas.drawRect(left + size * .333f, top + size * .053f,
                    left + size * .333f + inner, top + size * .053f + inner, paint);
            canvas.drawRect(left + size * .053f, top + size * .333f,
                    left + size * .053f + inner, top + size * .333f + inner, paint);
            float module = size * .058f;
            canvas.drawRect(cx + size * .06f, cy + size * .05f,
                    cx + size * .06f + module, cy + size * .05f + module, paint);
            canvas.drawRect(cx + size * .15f, cy + size * .14f,
                    cx + size * .15f + module, cy + size * .14f + module, paint);
            canvas.drawRect(cx + size * .06f, cy + size * .19f,
                    cx + size * .06f + module, cy + size * .19f + module, paint);
            return;
        }
        Path path = path(icon);
        if (path == null) return;
        canvas.save();
        canvas.translate(cx, cy);
        canvas.scale(size, size);
        // A direction glyph must point where reading ends: mirror the chevron under RTL (E-15).
        if (icon == CHEVRON && getLayoutDirection() == LAYOUT_DIRECTION_RTL) canvas.scale(-1f, 1f);
        paint.setStrokeWidth(Math.max(.044f, minimumStrokeWidth / size));
        canvas.drawPath(path, paint);
        if (icon == SHIELD && active) {
            canvas.drawLine(-.10f, 0f, -.02f, .08f, paint);
            canvas.drawLine(-.02f, .08f, .13f, -.09f, paint);
        }
        canvas.restore();
    }

    private static Path path(int icon) {
        if (icon <= 0 || icon >= DATA.length || DATA[icon] == null) return null;
        Path cached = PATHS[icon];
        if (cached != null) return cached;
        String data = DATA[icon];
        Path result = new Path();
        for (int i = 0; i < data.length();) {
            char command = data.charAt(i++);
            if (command == 'Z') {
                result.close();
            } else if (command == 'C') {
                result.cubicTo(value(data.charAt(i++)), value(data.charAt(i++)),
                        value(data.charAt(i++)), value(data.charAt(i++)),
                        value(data.charAt(i++)), value(data.charAt(i++)));
            } else {
                float x = value(data.charAt(i++)), y = value(data.charAt(i++));
                if (command == 'M') result.moveTo(x, y); else result.lineTo(x, y);
            }
        }
        PATHS[icon] = result;
        return result;
    }

    private static float value(char encoded) { return (ALPHABET.indexOf(encoded) - 32) * .01f; }

    private static int pressedHalo(int color) { return (color & 0x00FFFFFF) | (PRESSED_ALPHA << 24); }

    private int dp(float value) { return Math.round(value * density); }
}

// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median.filedialog;

import android.content.Intent;
import android.net.Uri;
import android.util.Log;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebView;

import com.xinyv.median.BuildConfig;

/**
 * Owns the WebView file-chooser round trip. The selected URI is delivered only when the page that
 * opened the chooser is still the active document; navigation or teardown cancels it.
 */
public final class FileChooserController {
    public static final int REQUEST_CODE = 401;
    private static final String TAG = "FileChooserController";

    public interface Host {
        void startFileChooser(Intent intent, int requestCode);
        String navigationDocumentUrl(String url);
        void showNoFilePicker();
        boolean isActivityDestroyed();
    }

    private final Host host;
    private final int requestCode;
    private final boolean fallbackToGetContent;
    private ValueCallback<Uri[]> callback;
    private WebView view;
    private String documentUrl = "";

    public FileChooserController(Host host) {
        this(host, REQUEST_CODE, true);
    }

    public FileChooserController(Host host, int requestCode, boolean fallbackToGetContent) {
        this.host = host;
        this.requestCode = requestCode;
        this.fallbackToGetContent = fallbackToGetContent;
    }

    /** Handles {@code WebChromeClient.onShowFileChooser}; returns whether the request was consumed. */
    public boolean onShowFileChooser(WebView activeView, WebView view,
                                     ValueCallback<Uri[]> callback,
                                     WebChromeClient.FileChooserParams params) {
        if (view != activeView) {
            try {
                if (callback != null) callback.onReceiveValue(null);
            } catch (RuntimeException ignored) {
            }
            return true;
        }
        finish(null);
        this.callback = callback;
        this.view = view;
        this.documentUrl = host.navigationDocumentUrl(view == null ? null : view.getUrl());
        Intent intent;
        try {
            intent = params.createIntent();
        } catch (Exception error) {
            if (!fallbackToGetContent) {
                finish(null);
                host.showNoFilePicker();
                return true;
            }
            intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
        }
        try {
            host.startFileChooser(intent, requestCode);
            return true;
        } catch (Exception error) {
            finish(null);
            host.showNoFilePicker();
            return true;
        }
    }

    /** Handles the activity result for {@link #REQUEST_CODE}; returns whether it belonged to us. */
    public boolean handleResult(int requestCode, int resultCode, Intent data, WebView activeView) {
        if (requestCode != this.requestCode) return false;
        if (callback == null) return true;
        Uri[] result = null;
        try {
            result = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
        } catch (RuntimeException error) {
            if (BuildConfig.DEBUG) Log.w(TAG, "Failed to parse file chooser result", error);
        }
        WebView chooserView = view;
        String current = chooserView == null ? null : chooserView.getUrl();
        if (chooserView == null || chooserView != activeView || host.isActivityDestroyed()
                || !documentUrl.equals(host.navigationDocumentUrl(current))) {
            result = null;
        }
        finish(result);
        return true;
    }

    /** A chooser belongs to the document that opened it; navigation retires the pending callback. */
    public void onPageStarted(WebView startedView) {
        if (callback != null && view == startedView) finish(null);
    }

    /** Delivers the result (or null to cancel) and clears the pending request. */
    public void finish(Uri[] result) {
        ValueCallback<Uri[]> pending = callback;
        callback = null;
        view = null;
        documentUrl = "";
        if (pending != null) {
            try {
                pending.onReceiveValue(result);
            } catch (RuntimeException error) {
                if (BuildConfig.DEBUG) Log.w(TAG, "Failed to deliver file chooser result", error);
            }
        }
    }
}

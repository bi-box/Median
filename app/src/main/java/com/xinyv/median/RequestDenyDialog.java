// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import android.content.DialogInterface;
import android.webkit.GeolocationPermissions;
import android.webkit.HttpAuthHandler;
import android.webkit.PermissionRequest;

/** Shared denial path for auth, Web permission and geolocation dialogs. */
final class RequestDenyDialog implements DialogInterface.OnClickListener, DialogInterface.OnCancelListener {
    private final Object request;
    private final String origin;

    RequestDenyDialog(Object request, String origin) {
        this.request = request;
        this.origin = origin;
    }

    @Override public void onClick(DialogInterface dialog, int which) { deny(); }
    @Override public void onCancel(DialogInterface dialog) { deny(); }

    private void deny() {
        if (request instanceof HttpAuthHandler) ((HttpAuthHandler) request).cancel();
        else if (request instanceof PermissionRequest) ((PermissionRequest) request).deny();
        else if (request instanceof GeolocationPermissions.Callback) {
            ((GeolocationPermissions.Callback) request).invoke(origin, false, false);
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.webkit.GeolocationPermissions;
import android.webkit.PermissionRequest;
import android.webkit.WebView;

import java.util.ArrayList;
import java.util.List;

/**
 * Owns the WebView permission and geolocation prompts: origin binding, per-site policy, Android
 * runtime permission round trips, and pending-callback cleanup.
 */
final class WebPermissionController {
    static final int WEB_PERMISSION_REQUEST = 404;
    static final int GEOLOCATION_PERMISSION_REQUEST = 405;

    interface Host {
        WebView activeWebView();
        String hostOf(String url);
        SiteSettingsStore siteSettingsStore();
        boolean isScannerView(WebView view);
    }

    private final Activity activity;
    private final Host host;
    private PermissionRequest pendingPermissionRequest;
    private String[] pendingWebPermissionResources;
    private WebView pendingPermissionView;
    private String pendingPermissionOrigin;
    private GeolocationPermissions.Callback pendingGeolocationCallback;
    private String pendingGeolocationOrigin;
    private WebView pendingGeolocationView;

    WebPermissionController(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;
    }

    void handlePermissionRequest(final WebView source, final PermissionRequest request) {
        if (pendingPermissionRequest != null && pendingPermissionRequest != request) {
            clearPendingWebPermission(true);
        }
        if (request == null || source == null || source != host.activeWebView()
                || request.getOrigin() == null
                || !NetworkSecurity.sameSecureOrigin(request.getOrigin().toString(), source.getUrl())) {
            if (request != null) request.deny();
            return;
        }
        if (host.isScannerView(source)) {
            boolean wantsCamera = false;
            for (String resource : request.getResources()) {
                if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) wantsCamera = true;
            }
            if (!wantsCamera) {
                request.deny();
                return;
            }
            ArrayList<String> webResources = new ArrayList<String>();
            webResources.add(PermissionRequest.RESOURCE_VIDEO_CAPTURE);
            ArrayList<String> androidPermissions = new ArrayList<String>();
            androidPermissions.add(Manifest.permission.CAMERA);
            grantWebPermission(source, request.getOrigin().toString(), request,
                    webResources, androidPermissions);
            return;
        }
        final ArrayList<String> webResources = new ArrayList<String>();
        final ArrayList<String> androidPermissions = new ArrayList<String>();
        final ArrayList<Integer> siteShifts = new ArrayList<Integer>();
        StringBuilder names = new StringBuilder();
        boolean autoGrant = true;
        String originHost = request.getOrigin().getHost();
        if (originHost == null || originHost.length() == 0) {
            request.deny();
            return;
        }
        SiteSettingsStore store = host.siteSettingsStore();
        final SiteSettingsStore.SiteSettings site = store == null
                ? new SiteSettingsStore.SiteSettings() : store.forHost(originHost);
        for (String resource : request.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) {
                int camera = site.get(SiteSettingsStore.CAMERA);
                if (camera == SiteSettingsStore.BLOCK) continue;
                if (camera != SiteSettingsStore.ALLOW) autoGrant = false;
                webResources.add(resource);
                if (!siteShifts.contains(SiteSettingsStore.CAMERA)) {
                    siteShifts.add(SiteSettingsStore.CAMERA);
                }
                if (!androidPermissions.contains(Manifest.permission.CAMERA)) {
                    androidPermissions.add(Manifest.permission.CAMERA);
                }
                if (names.length() > 0) names.append("、");
                names.append(activity.getString(R.string.settings_permission_camera));
            } else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) {
                int microphone = site.get(SiteSettingsStore.MICROPHONE);
                if (microphone == SiteSettingsStore.BLOCK) continue;
                if (microphone != SiteSettingsStore.ALLOW) autoGrant = false;
                webResources.add(resource);
                if (!siteShifts.contains(SiteSettingsStore.MICROPHONE)) {
                    siteShifts.add(SiteSettingsStore.MICROPHONE);
                }
                if (!androidPermissions.contains(Manifest.permission.RECORD_AUDIO)) {
                    androidPermissions.add(Manifest.permission.RECORD_AUDIO);
                }
                if (names.length() > 0) names.append("、");
                names.append(activity.getString(R.string.settings_permission_microphone));
            }
        }
        if (webResources.size() == 0) {
            request.deny();
            return;
        }
        final String expectedOrigin = request.getOrigin().toString();
        if (autoGrant) {
            grantWebPermission(source, expectedOrigin, request, webResources, androidPermissions);
            return;
        }
        RequestDenyDialog deny = new RequestDenyDialog(request, null);
        final String siteHost = originHost;
        final int[] shifts = new int[siteShifts.size()];
        for (int i = 0; i < shifts.length; i++) shifts[i] = siteShifts.get(i);
        new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.chrome_permission_title, names))
                .setMessage(activity.getString(R.string.chrome_permission_message,
                        originHost == null ? activity.getString(R.string.chrome_value_current_site) : originHost))
                .setPositiveButton(activity.getString(R.string.chrome_action_allow_always),
                        new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                for (int shift : shifts) persistSiteChoice(siteHost, shift, SiteSettingsStore.ALLOW);
                                grantWebPermission(source, expectedOrigin, request, webResources, androidPermissions);
                            }
                        })
                .setNeutralButton(activity.getString(R.string.chrome_action_allow_once),
                        new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                grantWebPermission(source, expectedOrigin, request, webResources, androidPermissions);
                            }
                        })
                .setNegativeButton(activity.getString(R.string.chrome_action_block),
                        new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                for (int shift : shifts) persistSiteChoice(siteHost, shift, SiteSettingsStore.BLOCK);
                                request.deny();
                            }
                        })
                .setOnCancelListener(deny)
                .show();
    }

    void onPermissionRequestCanceled(PermissionRequest request) {
        if (request != null && request == pendingPermissionRequest) {
            pendingPermissionRequest = null;
            pendingWebPermissionResources = null;
            pendingPermissionView = null;
            pendingPermissionOrigin = null;
        }
    }

    private void grantWebPermission(WebView source, String origin, PermissionRequest request,
                                    List<String> webResources, List<String> androidPermissions) {
        if (origin == null || source == null || source != host.activeWebView()
                || !NetworkSecurity.sameSecureOrigin(origin, source.getUrl())) {
            request.deny();
            return;
        }
        ArrayList<String> missing = new ArrayList<String>();
        for (String permission : androidPermissions) {
            if (activity.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                missing.add(permission);
            }
        }
        if (missing.size() == 0) {
            request.grant(webResources.toArray(new String[webResources.size()]));
        } else {
            if (pendingPermissionRequest != null && pendingPermissionRequest != request) {
                clearPendingWebPermission(true);
            }
            pendingPermissionRequest = request;
            pendingPermissionView = source;
            pendingPermissionOrigin = origin;
            pendingWebPermissionResources = webResources.toArray(new String[webResources.size()]);
            activity.requestPermissions(missing.toArray(new String[missing.size()]), WEB_PERMISSION_REQUEST);
        }
    }

    /** Remembers the user's choice so the same site is not prompted on every page load. */
    private void persistSiteChoice(String hostName, int shift, int value) {
        SiteSettingsStore store = host.siteSettingsStore();
        if (store == null || hostName == null || hostName.length() == 0) return;
        SiteSettingsStore.SiteSettings settings = store.forHost(hostName);
        settings.set(shift, value);
        store.save(hostName, settings);
    }

    private void clearPendingWebPermission(boolean deny) {
        PermissionRequest pending = pendingPermissionRequest;
        pendingPermissionRequest = null;
        pendingWebPermissionResources = null;
        pendingPermissionView = null;
        pendingPermissionOrigin = null;
        if (deny && pending != null) pending.deny();
    }

    void handleGeolocationRequest(final WebView source, final String origin,
                                  final GeolocationPermissions.Callback callback) {
        if (callback == null) return;
        if (pendingGeolocationCallback != null && pendingGeolocationCallback != callback) {
            pendingGeolocationCallback.invoke(pendingGeolocationOrigin, false, false);
            pendingGeolocationCallback = null;
            pendingGeolocationOrigin = null;
            pendingGeolocationView = null;
        }
        final String hostName = host.hostOf(origin);
        if (source == null || source != host.activeWebView()
                || !NetworkSecurity.sameSecureOrigin(origin, source.getUrl())) {
            callback.invoke(origin, false, false);
            return;
        }
        SiteSettingsStore store = host.siteSettingsStore();
        SiteSettingsStore.SiteSettings site = store == null
                ? new SiteSettingsStore.SiteSettings() : store.forHost(hostName);
        int location = site.get(SiteSettingsStore.LOCATION);
        if (location == SiteSettingsStore.BLOCK) {
            callback.invoke(origin, false, false);
            return;
        }
        if (location == SiteSettingsStore.ALLOW) {
            grantGeolocation(source, hostName, origin, callback);
            return;
        }
        RequestDenyDialog deny = new RequestDenyDialog(callback, origin);
        final String siteHost = hostName;
        new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.chrome_geo_permission_title))
                .setMessage(activity.getString(R.string.chrome_geo_permission_message,
                        hostName.length() == 0 ? activity.getString(R.string.chrome_value_current_site) : hostName))
                .setPositiveButton(activity.getString(R.string.chrome_action_allow_always),
                        new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                persistSiteChoice(siteHost, SiteSettingsStore.LOCATION, SiteSettingsStore.ALLOW);
                                grantGeolocation(source, siteHost, origin, callback);
                            }
                        })
                .setNeutralButton(activity.getString(R.string.chrome_action_allow_once),
                        new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                grantGeolocation(source, siteHost, origin, callback);
                            }
                        })
                .setNegativeButton(activity.getString(R.string.chrome_action_block),
                        new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                persistSiteChoice(siteHost, SiteSettingsStore.LOCATION, SiteSettingsStore.BLOCK);
                                callback.invoke(origin, false, false);
                            }
                        })
                .setOnCancelListener(deny)
                .show();
    }

    private void grantGeolocation(WebView source, String hostName, String origin,
                                  GeolocationPermissions.Callback callback) {
        if (source == null || source != host.activeWebView()
                || !NetworkSecurity.sameSecureOrigin(origin, source.getUrl())) {
            callback.invoke(origin, false, false);
            return;
        }
        if (activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || activity.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            callback.invoke(origin, true, false);
        } else {
            pendingGeolocationCallback = callback;
            pendingGeolocationOrigin = origin;
            pendingGeolocationView = source;
            activity.requestPermissions(new String[] {
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION
            }, GEOLOCATION_PERMISSION_REQUEST);
        }
    }

    void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        boolean granted = grantResults != null && grantResults.length > 0;
        if (grantResults != null) {
            for (int result : grantResults) if (result != PackageManager.PERMISSION_GRANTED) granted = false;
        }
        if (requestCode == WEB_PERMISSION_REQUEST && pendingPermissionRequest != null) {
            WebView webView = host.activeWebView();
            if (granted && pendingWebPermissionResources != null && pendingPermissionView == webView &&
                    pendingPermissionOrigin != null
                    && NetworkSecurity.sameSecureOrigin(pendingPermissionOrigin, webView.getUrl())) {
                pendingPermissionRequest.grant(pendingWebPermissionResources);
            } else {
                pendingPermissionRequest.deny();
            }
            clearPendingWebPermission(false);
        } else if (requestCode == GEOLOCATION_PERMISSION_REQUEST && pendingGeolocationCallback != null) {
            boolean locationGranted =
                    activity.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            || activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
            WebView webView = host.activeWebView();
            pendingGeolocationCallback.invoke(pendingGeolocationOrigin,
                    locationGranted && webView != null && pendingGeolocationView == webView
                            && NetworkSecurity.sameSecureOrigin(pendingGeolocationOrigin, webView.getUrl()), false);
            pendingGeolocationCallback = null;
            pendingGeolocationOrigin = null;
            pendingGeolocationView = null;
        }
    }

    void close() {
        clearPendingWebPermission(true);
        if (pendingGeolocationCallback != null) {
            pendingGeolocationCallback.invoke(pendingGeolocationOrigin, false, false);
        }
        pendingGeolocationCallback = null;
        pendingGeolocationOrigin = null;
        pendingGeolocationView = null;
    }
}

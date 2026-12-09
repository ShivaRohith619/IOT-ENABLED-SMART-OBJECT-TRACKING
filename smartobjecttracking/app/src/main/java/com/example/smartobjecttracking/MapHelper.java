package com.example.smartobjecttracking;

import android.annotation.SuppressLint;
import android.graphics.Color;
import android.location.Location;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MapHelper {

    private final WebView webView;
    private boolean mapReady = false;

    private Location pendingLocation;
    private StorageManager.TrackedObject pendingObject;
    private JSONArray pendingZones = new JSONArray();

    public MapHelper(WebView webView) {
        this.webView = webView;
        initialize();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void initialize() {

        WebSettings settings = webView.getSettings();

        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);

        settings.setMixedContentMode(
                WebSettings.MIXED_CONTENT_NEVER_ALLOW
        );

        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);

        webView.setBackgroundColor(
                Color.parseColor("#E2E8F0")
        );

        webView.setWebViewClient(new WebViewClient() {

            @Override
            public boolean shouldOverrideUrlLoading(
                    WebView view,
                    WebResourceRequest request
            ) {
                return true;
            }

            @Override
            public void onPageFinished(
                    WebView view,
                    String url
            ) {

                super.onPageFinished(view, url);

                if (url.equals(
                        "file:///android_asset/tracker_map.html"
                )) {

                    mapReady = true;

                    renderUserLocation();
                    renderObjectLocation();
                    renderZones();
                    refreshMap();
                }
            }
        });

        webView.loadUrl(
                "file:///android_asset/tracker_map.html"
        );
    }

    private void executeJavaScript(String script) {

        if (!mapReady) return;

        webView.post(() -> {

            if (mapReady) {
                webView.evaluateJavascript(script, null);
            }
        });
    }

    // ---------------------------------------
    // SMARTPHONE LOCATION
    // ---------------------------------------

    public void updateUserLocation(Location location) {

        pendingLocation = location == null
                ? null
                : new Location(location);

        renderUserLocation();
    }

    private void renderUserLocation() {

        if (pendingLocation == null) {

            executeJavaScript("clearUserLocation();");
            return;
        }

        double latitude = pendingLocation.getLatitude();
        double longitude = pendingLocation.getLongitude();

        float accuracy = pendingLocation.hasAccuracy()
                ? pendingLocation.getAccuracy()
                : -1;

        if (!validCoordinates(latitude, longitude)) {

            executeJavaScript("clearUserLocation();");
            return;
        }

        String script = String.format(
                Locale.US,
                "updateUserLocation(%f,%f,%f);",
                latitude,
                longitude,
                accuracy
        );

        executeJavaScript(script);
    }

    // ---------------------------------------
    // OBJECT LAST SEEN LOCATION
    // ---------------------------------------

    public void updateObjectLocation(
            StorageManager.TrackedObject object
    ) {

        pendingObject = object;
        renderObjectLocation();
    }

    private void renderObjectLocation() {

        StorageManager.TrackedObject object = pendingObject;

        if (object == null ||
                !object.hasLocation ||
                !validCoordinates(
                        object.lastLatitude,
                        object.lastLongitude
                )) {

            executeJavaScript("clearObjectLocation();");
            return;
        }

        String name = JSONObject.quote(
                object.name == null
                        ? "Object"
                        : object.name
        );

        String status = JSONObject.quote(
                readableStatus(object.status)
        );

        String time = JSONObject.quote(
                formatTime(object.locationTime)
        );

        String gateway = JSONObject.quote(
                object.locationGateway == null
                        ? "Unknown"
                        : object.locationGateway
        );

        String script = String.format(
                Locale.US,
                "updateObjectLocation(%s,%f,%f,%s,%s,%s);",
                name,
                object.lastLatitude,
                object.lastLongitude,
                status,
                time,
                gateway
        );

        executeJavaScript(script);
    }

    // ---------------------------------------
    // GEOGRAPHICAL ZONES
    // ---------------------------------------

    public void updateZones(
            List<ZoneManager.Zone> zones
    ) {

        JSONArray array = new JSONArray();

        if (zones != null) {

            for (ZoneManager.Zone zone : zones) {

                try {

                    if (!validCoordinates(
                            zone.latitude,
                            zone.longitude
                    )) {
                        continue;
                    }

                    if (zone.radius <= 0 ||
                            !Float.isFinite(zone.radius)) {
                        continue;
                    }

                    JSONObject json = new JSONObject();

                    json.put("name", zone.name);
                    json.put("latitude", zone.latitude);
                    json.put("longitude", zone.longitude);
                    json.put("radius", zone.radius);

                    array.put(json);

                } catch (Exception e) {
                    android.util.Log.e(
                            "MapHelper",
                            "Unable to add zone",
                            e
                    );
                }
            }
        }

        pendingZones = array;
        renderZones();
    }

    private void renderZones() {

        executeJavaScript(
                "updateZones(" +
                        pendingZones.toString() +
                        ");"
        );
    }

    // ---------------------------------------
    // MAP CONTROLS
    // ---------------------------------------

    public void centerUser() {

        executeJavaScript("centerUser();");
    }

    public void centerObject() {

        executeJavaScript("centerObject();");
    }

    public void showBoth() {

        executeJavaScript("fitAll();");
    }

    public void refreshMap() {

        executeJavaScript("refreshMap();");
    }

    public void clearObject() {

        pendingObject = null;

        executeJavaScript(
                "clearObjectLocation();"
        );
    }

    public void reloadMap() {

        mapReady = false;
        webView.reload();
    }

    public boolean isMapReady() {

        return mapReady;
    }

    // ---------------------------------------
    // DISTANCE CALCULATION
    // ---------------------------------------

    public String getDistanceText(
            Location userLocation,
            StorageManager.TrackedObject object
    ) {

        if (userLocation == null ||
                object == null ||
                !object.hasLocation ||
                !validCoordinates(
                        object.lastLatitude,
                        object.lastLongitude
                )) {

            return "Distance unavailable";
        }

        float[] result = new float[1];

        Location.distanceBetween(
                userLocation.getLatitude(),
                userLocation.getLongitude(),
                object.lastLatitude,
                object.lastLongitude,
                result
        );

        float distance = result[0];

        if (distance >= 1000) {

            return String.format(
                    Locale.US,
                    "%.2f km",
                    distance / 1000
            );
        }

        return Math.round(distance) + " m";
    }

    // ---------------------------------------
    // GOOGLE MAPS DIRECTIONS
    // ---------------------------------------

    public String getDirectionsUrl(
            StorageManager.TrackedObject object
    ) {

        if (object == null ||
                !object.hasLocation ||
                !validCoordinates(
                        object.lastLatitude,
                        object.lastLongitude
                )) {

            return null;
        }

        return String.format(
                Locale.US,
                "https://www.google.com/maps/dir/" +
                        "?api=1&destination=%f,%f",
                object.lastLatitude,
                object.lastLongitude
        );
    }

    // ---------------------------------------
    // STATUS CONVERSION
    // ---------------------------------------

    public static String readableStatus(String status) {

        if (status == null) {
            return "Unknown";
        }

        switch (status) {

            case "SAFE":
                return "Nearby";

            case "WEAK SIGNAL":
                return "Weak signal";

            case "OUT OF SAFE RANGE":
                return "Too far away";

            case "LOST":
                return "Missing";

            case "LOSS UNCONFIRMED":
                return "Location unconfirmed";

            case "NOT DETECTED":
                return "Not detected";

            case "SEARCHING":
                return "Searching";

            case "SCANNER UNAVAILABLE":
                return "Scanner unavailable";

            case "GATEWAY UNAVAILABLE":
                return "Gateway unavailable";

            case "STOPPED":
                return "Tracking paused";

            default:
                return status;
        }
    }

    // ---------------------------------------
    // VALIDATION AND TIME
    // ---------------------------------------

    private boolean validCoordinates(
            double latitude,
            double longitude
    ) {

        return Double.isFinite(latitude) &&
                Double.isFinite(longitude) &&
                latitude >= -90 &&
                latitude <= 90 &&
                longitude >= -180 &&
                longitude <= 180;
    }

    private String formatTime(long timestamp) {

        if (timestamp <= 0) {
            return "Unavailable";
        }

        SimpleDateFormat formatter =
                new SimpleDateFormat(
                        "dd MMM yyyy, hh:mm a",
                        Locale.getDefault()
                );

        return formatter.format(
                new Date(timestamp)
        );
    }

    public void release() {

        mapReady = false;

        pendingLocation = null;
        pendingObject = null;

        webView.stopLoading();
    }
}

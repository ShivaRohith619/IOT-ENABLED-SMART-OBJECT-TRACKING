package com.example.smartobjecttracking;

import android.content.Context;
import android.content.SharedPreferences;
import android.bluetooth.BluetoothAdapter;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class StorageManager {

    private static final String PREF_NAME =
            "SmartTrackerStorage";

    private static final String OBJECTS_KEY =
            "trackedObjects";

    private static final String HISTORY_KEY =
            "lossHistory";

    private static final int MAX_HISTORY = 500;

    private final SharedPreferences preferences;

    private final List<TrackedObject> objects =
            new ArrayList<>();

    private final List<HistoryEvent> history =
            new ArrayList<>();

    // Registered object model

    public static class TrackedObject {

        public String name;
        public String mac;

        public String status = "NOT DETECTED";

        public double lastRssi = Double.NaN;

        public double lastLatitude = Double.NaN;
        public double lastLongitude = Double.NaN;

        public float locationAccuracy = -1;

        public long lastSeenTime = 0;
        public long locationTime = 0;

        public String lastGateway = "Unknown";
        public String locationGateway = "Unknown";

        public boolean hasLocation = false;

        public TrackedObject(String name, String mac) {

            this.name = name;
            this.mac = mac;
        }
    }

    // History event model

    public static class HistoryEvent {

        public String objectName;
        public String mac;
        public String status;
        public String gateway;

        public long timestamp;

        public double latitude = Double.NaN;
        public double longitude = Double.NaN;

        public long locationTime = 0;

        public boolean hasLocation = false;
    }

    public StorageManager(Context context) {

        preferences = context.getSharedPreferences(
                PREF_NAME,
                Context.MODE_PRIVATE
        );

        loadObjects();
        loadHistory();
    }

    // Register a new BLE object

    public synchronized boolean addObject(
            String name,
            String mac) {

        if (name == null || name.trim().isEmpty()
                || mac == null) {

            return false;
        }

        mac = mac.trim().toUpperCase(Locale.ROOT);

        if (!BluetoothAdapter.checkBluetoothAddress(mac)) {
            return false;
        }

        if (findObject(mac) != null) {
            return false;
        }

        objects.add(
                new TrackedObject(name.trim(), mac)
        );

        saveObjects();

        return true;
    }

    // Rename a registered object

    public synchronized boolean renameObject(
            String mac,
            String newName) {

        TrackedObject object = findObject(mac);

        if (object == null ||
                newName == null ||
                newName.trim().isEmpty()) {

            return false;
        }

        object.name = newName.trim();

        saveObjects();

        return true;
    }

    // Delete a registered object

    public synchronized boolean deleteObject(String mac) {

        TrackedObject object = findObject(mac);

        if (object == null) {
            return false;
        }

        objects.remove(object);

        saveObjects();

        return true;
    }

    private TrackedObject findObject(String mac) {

        if (mac == null) return null;

        for (TrackedObject object : objects) {

            if (object.mac.equalsIgnoreCase(mac)) {
                return object;
            }
        }

        return null;
    }

    // Retrieve a registered object

    public synchronized TrackedObject getObject(String mac) {

        TrackedObject object = findObject(mac);

        return object == null ?
                null : copyObject(object);
    }

    // Retrieve all registered objects

    public synchronized List<TrackedObject> getObjects() {

        List<TrackedObject> result = new ArrayList<>();

        for (TrackedObject object : objects) {
            result.add(copyObject(object));
        }

        return result;
    }

    // Update information when a tag is detected

    public synchronized void updateDetection(
            String mac,
            double rssi,
            long timestamp,
            String gateway,
            boolean validLocation,
            double latitude,
            double longitude,
            float accuracy,
            long locationTimestamp) {

        TrackedObject object = findObject(mac);

        if (object == null || timestamp <= 0) {
            return;
        }

        // Ignore older detection records

        if (timestamp >= object.lastSeenTime) {

            object.lastRssi = rssi;
            object.lastSeenTime = timestamp;
            object.lastGateway = gateway;
        }

        // Store valid location separately

        if (validLocation &&
                isValidCoordinates(latitude, longitude) &&
                locationTimestamp > 0 &&
                locationTimestamp <= timestamp &&
                timestamp - locationTimestamp <= 30000 &&
                locationTimestamp >= object.locationTime) {

            object.lastLatitude = latitude;
            object.lastLongitude = longitude;
            object.locationAccuracy = accuracy;
            object.locationTime = locationTimestamp;
            object.locationGateway = gateway;
            object.hasLocation = true;
        }

        // Tracking service will periodically save changes
    }

    // Update object status and record important events

    public synchronized void updateStatus(
            String mac,
            String status,
            String gateway) {

        TrackedObject object = findObject(mac);

        if (object == null || status == null) {
            return;
        }

        String previous = object.status;

        if (status.equals(previous)) {
            return;
        }

        object.status = status;

        if ("LOST".equals(status) ||
                "OUT OF SAFE RANGE".equals(status)) {

            addHistoryEvent(object, status, gateway);

        } else if ("SAFE".equals(status) &&
                ("LOST".equals(previous) ||
                        "OUT OF SAFE RANGE".equals(previous))) {

            addHistoryEvent(
                    object,
                    "RECOVERED",
                    gateway
            );
        }

        saveObjects();
    }

    // Record loss or recovery event

    private void addHistoryEvent(
            TrackedObject object,
            String status,
            String gateway) {

        HistoryEvent event = new HistoryEvent();

        event.objectName = object.name;
        event.mac = object.mac;
        event.status = status;
        event.gateway = gateway;

        event.timestamp = System.currentTimeMillis();

        event.hasLocation = object.hasLocation;
        event.latitude = object.lastLatitude;
        event.longitude = object.lastLongitude;
        event.locationTime = object.locationTime;

        history.add(0, event);

        while (history.size() > MAX_HISTORY) {
            history.remove(history.size() - 1);
        }

        saveHistory();
    }

    // Retrieve event history

    public synchronized List<HistoryEvent> getHistory() {

        List<HistoryEvent> result = new ArrayList<>();

        for (HistoryEvent event : history) {

            HistoryEvent copy = new HistoryEvent();

            copy.objectName = event.objectName;
            copy.mac = event.mac;
            copy.status = event.status;
            copy.gateway = event.gateway;
            copy.timestamp = event.timestamp;
            copy.latitude = event.latitude;
            copy.longitude = event.longitude;
            copy.locationTime = event.locationTime;
            copy.hasLocation = event.hasLocation;

            result.add(copy);
        }

        return result;
    }

    // Clear loss history

    public synchronized void clearHistory() {

        history.clear();

        saveHistory();
    }

    // Save preferred gateway mode

    public void setGatewayMode(String mode) {

        if (!"PHONE".equals(mode) &&
                !"ESP32".equals(mode) &&
                !"DUAL".equals(mode)) {

            return;
        }

        preferences.edit()
                .putString("gatewayMode", mode)
                .apply();
    }

    public String getGatewayMode() {

        return preferences.getString(
                "gatewayMode", "DUAL");
    }

    // Save ESP32 gateway address

    public void setGatewayUrl(String url) {

        if (url == null || url.trim().isEmpty()) {
            return;
        }

        preferences.edit()
                .putString("gatewayUrl", url.trim())
                .apply();
    }

    public String getGatewayUrl() {

        return preferences.getString(
                "gatewayUrl",
                "http://192.168.4.1"
        );
    }

    // Save all registered objects

    public synchronized void saveObjects() {

        JSONArray array = new JSONArray();

        try {

            for (TrackedObject object : objects) {

                JSONObject json = new JSONObject();

                json.put("name", object.name);
                json.put("mac", object.mac);
                json.put("status", object.status);

                if (isFinite(object.lastRssi)) {
                    json.put("lastRssi", object.lastRssi);
                }

                json.put("lastSeenTime", object.lastSeenTime);
                json.put("lastGateway", object.lastGateway);

                json.put("hasLocation", object.hasLocation);

                if (object.hasLocation) {

                    json.put("latitude", object.lastLatitude);
                    json.put("longitude", object.lastLongitude);
                    json.put("accuracy", object.locationAccuracy);
                    json.put("locationTime", object.locationTime);
                    json.put("locationGateway",
                            object.locationGateway);
                }

                array.put(json);
            }

            preferences.edit()
                    .putString(OBJECTS_KEY, array.toString())
                    .apply();

        } catch (Exception e) {

            android.util.Log.e(
                    "StorageManager",
                    "Unable to save objects", e
            );
        }
    }

    // Restore objects after restarting application

    private synchronized void loadObjects() {

        objects.clear();

        String saved = preferences.getString(
                OBJECTS_KEY, "[]");

        try {

            JSONArray array = new JSONArray(saved);

            for (int i = 0; i < array.length(); i++) {

                JSONObject json = array.getJSONObject(i);

                TrackedObject object = new TrackedObject(
                        json.getString("name"),
                        json.getString("mac")
                );

                // Require a fresh scan after restarting
                object.status = "NOT DETECTED";

                object.lastRssi =
                        json.optDouble("lastRssi", Double.NaN);

                object.lastSeenTime =
                        json.optLong("lastSeenTime", 0);

                object.lastGateway =
                        json.optString("lastGateway", "Unknown");

                object.lastLatitude =
                        json.optDouble("latitude", Double.NaN);

                object.lastLongitude =
                        json.optDouble("longitude", Double.NaN);

                object.hasLocation =
                        json.optBoolean("hasLocation", false)
                                && isValidCoordinates(
                                object.lastLatitude,
                                object.lastLongitude);

                object.locationAccuracy =
                        (float) json.optDouble("accuracy", -1);

                object.locationTime =
                        json.optLong("locationTime", 0);

                object.locationGateway =
                        json.optString(
                                "locationGateway", "Unknown");

                objects.add(object);
            }

        } catch (Exception e) {

            android.util.Log.e(
                    "StorageManager",
                    "Unable to load objects", e
            );
        }
    }

    // Save loss history

    private synchronized void saveHistory() {

        JSONArray array = new JSONArray();

        try {

            for (HistoryEvent event : history) {

                JSONObject json = new JSONObject();

                json.put("objectName", event.objectName);
                json.put("mac", event.mac);
                json.put("status", event.status);
                json.put("gateway", event.gateway);
                json.put("timestamp", event.timestamp);
                json.put("hasLocation", event.hasLocation);

                if (event.hasLocation) {

                    json.put("latitude", event.latitude);
                    json.put("longitude", event.longitude);
                    json.put("locationTime", event.locationTime);
                }

                array.put(json);
            }

            preferences.edit()
                    .putString(HISTORY_KEY, array.toString())
                    .apply();

        } catch (Exception e) {

            android.util.Log.e(
                    "StorageManager",
                    "Unable to save history", e
            );
        }
    }

    // Restore loss history

    private synchronized void loadHistory() {

        history.clear();

        String saved = preferences.getString(
                HISTORY_KEY, "[]");

        try {

            JSONArray array = new JSONArray(saved);

            for (int i = 0;
                 i < array.length() && i < MAX_HISTORY;
                 i++) {

                JSONObject json = array.getJSONObject(i);

                HistoryEvent event = new HistoryEvent();

                event.objectName =
                        json.optString("objectName", "Unknown");

                event.mac = json.optString("mac");

                event.status =
                        json.optString("status");

                event.gateway =
                        json.optString("gateway", "Unknown");

                event.timestamp =
                        json.optLong("timestamp", 0);

                event.latitude =
                        json.optDouble("latitude", Double.NaN);

                event.longitude =
                        json.optDouble("longitude", Double.NaN);

                event.locationTime =
                        json.optLong("locationTime", 0);

                event.hasLocation =
                        json.optBoolean("hasLocation", false)
                                && isValidCoordinates(
                                event.latitude,
                                event.longitude);

                history.add(event);
            }

        } catch (Exception e) {

            android.util.Log.e(
                    "StorageManager",
                    "Unable to load history", e
            );
        }
    }

    private boolean isFinite(double value) {

        return !Double.isNaN(value) &&
                !Double.isInfinite(value);
    }

    private boolean isValidCoordinates(
            double latitude,
            double longitude) {

        return isFinite(latitude) &&
                isFinite(longitude) &&
                latitude >= -90 &&
                latitude <= 90 &&
                longitude >= -180 &&
                longitude <= 180;
    }

    private TrackedObject copyObject(
            TrackedObject source) {

        TrackedObject copy = new TrackedObject(
                source.name, source.mac);

        copy.status = source.status;
        copy.lastRssi = source.lastRssi;

        copy.lastLatitude = source.lastLatitude;
        copy.lastLongitude = source.lastLongitude;

        copy.locationAccuracy = source.locationAccuracy;
        copy.lastSeenTime = source.lastSeenTime;
        copy.locationTime = source.locationTime;

        copy.lastGateway = source.lastGateway;
        copy.locationGateway = source.locationGateway;

        copy.hasLocation = source.hasLocation;

        return copy;
    }
}


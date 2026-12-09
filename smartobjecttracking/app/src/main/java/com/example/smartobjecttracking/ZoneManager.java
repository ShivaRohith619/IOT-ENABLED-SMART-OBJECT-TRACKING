package com.example.smartobjecttracking;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.Location;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class ZoneManager {

    private static final String PREF_NAME = "SmartTrackerZones";
    private static final String ZONES_KEY = "zones";

    private final SharedPreferences preferences;
    private final List<Zone> zones = new ArrayList<>();

    private int outsideThreshold = -65;

    public static class Zone {

        public String id;
        public String name;

        public double latitude;
        public double longitude;

        public float radius;
        public int threshold;

        public Zone(
                String id,
                String name,
                double latitude,
                double longitude,
                float radius,
                int threshold) {

            this.id = id;
            this.name = name;
            this.latitude = latitude;
            this.longitude = longitude;
            this.radius = radius;
            this.threshold = threshold;
        }
    }

    public ZoneManager(Context context) {

        preferences = context.getSharedPreferences(
                PREF_NAME,
                Context.MODE_PRIVATE
        );

        loadZones();
    }

    // Explicit import: validate all records before replacing local configuration.
    public synchronized void importGatewayZones(String snapshot) throws Exception {
        JSONObject root = new JSONObject(snapshot);
        JSONArray array = root.getJSONArray("zones");
        List<Zone> imported = new ArrayList<>();
        int outside = root.getInt("defaultThreshold");
        if (outside < -100 || outside > -20 || array.length() > 5)
            throw new IllegalArgumentException("Invalid gateway configuration");
        for (int i=0; i<array.length(); i++) {
            JSONObject z = array.getJSONObject(i);
            String name=z.getString("name");
            double lat=z.getDouble("latitude"), lng=z.getDouble("longitude");
            float radius=(float)z.getDouble("radius");
            int threshold=z.getInt("threshold");
            if (name.trim().isEmpty() || !Double.isFinite(lat) || !Double.isFinite(lng)
                || Math.abs(lat)>90 || Math.abs(lng)>180 || !Float.isFinite(radius)
                || radius<1 || radius>100000 || threshold< -100 || threshold> -20)
                throw new IllegalArgumentException("Invalid gateway zone");
            imported.add(new Zone("esp32-"+i,name,lat,lng,radius,threshold));
        }
        zones.clear(); zones.addAll(imported); outsideThreshold=outside;
        preferences.edit().putInt("outsideThreshold",outside).apply();
        saveZones();
    }

    // Create a new geographical zone

    public synchronized Zone addZone(
            String name,
            double latitude,
            double longitude,
            float radius,
            int threshold) {

        validateZone(
                name, latitude, longitude,
                radius, threshold
        );

        Zone zone = new Zone(
                UUID.randomUUID().toString(),
                name.trim(),
                latitude,
                longitude,
                radius,
                threshold
        );

        zones.add(zone);

        saveZones();

        return copyZone(zone);
    }

    // Edit an existing zone

    public synchronized boolean updateZone(
            String id,
            String name,
            double latitude,
            double longitude,
            float radius,
            int threshold) {

        validateZone(
                name, latitude, longitude,
                radius, threshold
        );

        for (Zone zone : zones) {

            if (zone.id.equals(id)) {

                zone.name = name.trim();
                zone.latitude = latitude;
                zone.longitude = longitude;
                zone.radius = radius;
                zone.threshold = threshold;

                saveZones();

                return true;
            }
        }

        return false;
    }

    // Delete a zone

    public synchronized boolean deleteZone(String id) {

        for (int i = 0; i < zones.size(); i++) {

            if (zones.get(i).id.equals(id)) {

                zones.remove(i);
                saveZones();

                return true;
            }
        }

        return false;
    }

    // Retrieve all saved zones

    public synchronized List<Zone> getZones() {

        List<Zone> result = new ArrayList<>();

        for (Zone zone : zones) {
            result.add(copyZone(zone));
        }

        return result;
    }

    // Identify the current geographical zone

    public synchronized Zone getCurrentZone(
            Location location) {

        if (location == null) return null;

        Zone selectedZone = null;

        for (Zone zone : zones) {

            float distance =
                    LocationHelper.calculateDistance(
                            location.getLatitude(),
                            location.getLongitude(),
                            zone.latitude,
                            zone.longitude
                    );

            if (distance <= zone.radius) {

                // Prefer the smaller zone when zones overlap

                if (selectedZone == null ||
                        zone.radius < selectedZone.radius) {

                    selectedZone = zone;
                }
            }
        }

        return selectedZone == null ?
                null : copyZone(selectedZone);
    }

    // Return the current zone name

    public synchronized String getCurrentZoneName(
            Location location) {

        if (location == null) {
            return "Location unavailable";
        }

        Zone zone = getCurrentZone(location);

        return zone == null ?
                "Outside" : zone.name;
    }

    // Automatically select BLE signal threshold

    public synchronized int getActiveThreshold(
            Location location) {

        if (location == null) {
            return -75;
        }

        Zone zone = getCurrentZone(location);

        return zone == null ?
                outsideThreshold : zone.threshold;
    }

    // Configure default outside threshold

    public synchronized void setOutsideThreshold(
            int threshold) {

        validateThreshold(threshold);

        outsideThreshold = threshold;

        preferences.edit()
                .putInt("outsideThreshold", threshold)
                .apply();
    }

    public synchronized int getOutsideThreshold() {
        return outsideThreshold;
    }

    // Distance from user to zone centre

    public float distanceToZone(
            Location location,
            Zone zone) {

        if (location == null || zone == null) {
            return -1;
        }

        return LocationHelper.calculateDistance(
                location.getLatitude(),
                location.getLongitude(),
                zone.latitude,
                zone.longitude
        );
    }

    // Validate user inputs

    private void validateZone(
            String name,
            double latitude,
            double longitude,
            float radius,
            int threshold) {

        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Enter a zone name");
        }

        if (Double.isNaN(latitude) ||
                Double.isInfinite(latitude) ||
                latitude < -90 || latitude > 90) {

            throw new IllegalArgumentException(
                    "Invalid latitude");
        }

        if (Double.isNaN(longitude) ||
                Double.isInfinite(longitude) ||
                longitude < -180 || longitude > 180) {

            throw new IllegalArgumentException(
                    "Invalid longitude");
        }

        if (Float.isNaN(radius) ||
                Float.isInfinite(radius) ||
                radius < 10 || radius > 10000) {

            throw new IllegalArgumentException(
                    "Radius must be 10 to 10000 metres");
        }

        validateThreshold(threshold);
    }

    private void validateThreshold(int threshold) {

        if (threshold < -100 || threshold > -30) {

            throw new IllegalArgumentException(
                    "RSSI threshold must be -100 to -30 dBm");
        }
    }

    // Save zones permanently on the smartphone

    private synchronized void saveZones() {

        JSONArray array = new JSONArray();

        try {

            for (Zone zone : zones) {

                JSONObject object = new JSONObject();

                object.put("id", zone.id);
                object.put("name", zone.name);
                object.put("latitude", zone.latitude);
                object.put("longitude", zone.longitude);
                object.put("radius", zone.radius);
                object.put("threshold", zone.threshold);

                array.put(object);
            }

            preferences.edit()
                    .putString(ZONES_KEY, array.toString())
                    .apply();

        } catch (Exception e) {

            android.util.Log.e(
                    "ZoneManager",
                    "Unable to save zones", e
            );
        }
    }

    // Restore zones when application starts

    private synchronized void loadZones() {

        zones.clear();

        outsideThreshold = preferences.getInt(
                "outsideThreshold", -65);

        String saved = preferences.getString(
                ZONES_KEY, "[]");

        try {

            JSONArray array = new JSONArray(saved);

            for (int i = 0; i < array.length(); i++) {

                JSONObject object =
                        array.getJSONObject(i);

                Zone zone = new Zone(
                        object.getString("id"),
                        object.getString("name"),
                        object.getDouble("latitude"),
                        object.getDouble("longitude"),
                        (float) object.getDouble("radius"),
                        object.getInt("threshold")
                );

                zones.add(zone);
            }

        } catch (Exception e) {

            android.util.Log.e(
                    "ZoneManager",
                    "Unable to load zones", e
            );
        }
    }

    private Zone copyZone(Zone zone) {

        return new Zone(
                zone.id,
                zone.name,
                zone.latitude,
                zone.longitude,
                zone.radius,
                zone.threshold
        );
    }
}

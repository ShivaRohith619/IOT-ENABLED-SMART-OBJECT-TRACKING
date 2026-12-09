package com.example.smartobjecttracking;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;

public class LocationHelper {

    private final Context context;
    private final LocationManager locationManager;

    private Location currentLocation;
    private boolean tracking = false;

    private static final long UPDATE_INTERVAL = 2000;
    private static final float MIN_DISTANCE = 1.0f;
    private static final long MAX_LOCATION_AGE = 30000;

    public LocationHelper(Context context) {

        this.context = context.getApplicationContext();

        locationManager = (LocationManager)
                context.getSystemService(
                        Context.LOCATION_SERVICE);
    }

    private final LocationListener listener =
            new LocationListener() {

                @Override
                public void onLocationChanged(Location location) {
                    updateLocation(location);
                }

                @Override
                public void onProviderEnabled(String provider) {
                }

                @Override
                public void onProviderDisabled(String provider) {
                }

                @Override
                public void onStatusChanged(
                        String provider,
                        int status,
                        Bundle extras) {
                }
            };

    public boolean hasFinePermission() {

        return context.checkSelfPermission(
                Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    public boolean hasLocationPermission() {

        return hasFinePermission() ||
                context.checkSelfPermission(
                        Manifest.permission.ACCESS_COARSE_LOCATION)
                        == PackageManager.PERMISSION_GRANTED;
    }

    public boolean isLocationEnabled() {

        if (locationManager == null) return false;

        return isProviderEnabled(
                LocationManager.GPS_PROVIDER) ||
                isProviderEnabled(
                        LocationManager.NETWORK_PROVIDER);
    }

    private boolean isProviderEnabled(String provider) {

        try {
            return locationManager.isProviderEnabled(provider);
        } catch (Exception e) {
            return false;
        }
    }

    @SuppressLint("MissingPermission")
    public boolean startTracking() {

        if (tracking) return true;

        if (!hasLocationPermission() ||
                locationManager == null) {
            return false;
        }

        boolean started = false;

        String[] providers = {
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER
        };

        for (String provider : providers) {

            if (provider.equals(LocationManager.GPS_PROVIDER)
                    && !hasFinePermission()) {
                continue;
            }

            if (!isProviderEnabled(provider)) {
                continue;
            }

            try {

                Location lastKnown =
                        locationManager.getLastKnownLocation(
                                provider);

                if (lastKnown != null) {
                    updateLocation(lastKnown);
                }

                locationManager.requestLocationUpdates(
                        provider,
                        UPDATE_INTERVAL,
                        MIN_DISTANCE,
                        listener,
                        Looper.getMainLooper()
                );

                started = true;

            } catch (RuntimeException ignored) {
            }
        }

        tracking = started;
        return started;
    }

    private synchronized void updateLocation(
            Location newLocation) {

        if (newLocation == null) return;

        if (currentLocation == null) {

            currentLocation = new Location(newLocation);
            return;
        }

        long timeDifference =
                (newLocation.getElapsedRealtimeNanos() -
                        currentLocation.getElapsedRealtimeNanos())
                        / 1000000L;

        if (timeDifference < -10000) {
            return;
        }

        boolean moreAccurate =
                newLocation.hasAccuracy() &&
                        (!currentLocation.hasAccuracy() ||
                                newLocation.getAccuracy() <
                                        currentLocation.getAccuracy());

        if (timeDifference > 10000 ||
                moreAccurate ||
                (timeDifference >= 0 &&
                        newLocation.hasAccuracy() &&
                        newLocation.getAccuracy() <=
                                currentLocation.getAccuracy() + 20)) {

            currentLocation = new Location(newLocation);
        }
    }

    public synchronized Location getCurrentLocation() {

        if (currentLocation == null) {
            return null;
        }

        return new Location(currentLocation);
    }

    public synchronized long getLocationAge() {

        if (currentLocation == null) {
            return Long.MAX_VALUE;
        }

        return Math.max(0,
                (SystemClock.elapsedRealtimeNanos() -
                        currentLocation.getElapsedRealtimeNanos())
                        / 1000000L);
    }

    public synchronized boolean hasValidLocation() {

        return currentLocation != null &&
                getLocationAge() <= MAX_LOCATION_AGE;
    }

    public synchronized double getLatitude() {

        return currentLocation == null ?
                Double.NaN :
                currentLocation.getLatitude();
    }

    public synchronized double getLongitude() {

        return currentLocation == null ?
                Double.NaN :
                currentLocation.getLongitude();
    }

    public synchronized float getAccuracy() {

        if (currentLocation == null ||
                !currentLocation.hasAccuracy()) {
            return -1;
        }

        return currentLocation.getAccuracy();
    }

    public synchronized String getLocationSource() {

        if (currentLocation == null) {
            return "Unavailable";
        }

        if (getLocationAge() > MAX_LOCATION_AGE) {
            return "Last known location (stale)";
        }

        String provider = currentLocation.getProvider();

        if (LocationManager.GPS_PROVIDER.equals(provider)) {
            return "GPS";
        }

        if (LocationManager.NETWORK_PROVIDER.equals(provider)) {
            return "Network Location";
        }

        return "Device Location";
    }

    public static float calculateDistance(
            double lat1,
            double lon1,
            double lat2,
            double lon2) {

        float[] results = new float[1];

        Location.distanceBetween(
                lat1,
                lon1,
                lat2,
                lon2,
                results
        );

        return results[0];
    }

    public synchronized float distanceTo(
            double latitude,
            double longitude) {

        if (!hasValidLocation()) {
            return -1;
        }

        return calculateDistance(
                currentLocation.getLatitude(),
                currentLocation.getLongitude(),
                latitude,
                longitude
        );
    }

    public static String formatDistance(float distance) {

        if (distance < 0) {
            return "Unavailable";
        }

        if (distance < 1000) {

            return String.format(
                    java.util.Locale.getDefault(),
                    "%.1f m",
                    distance
            );
        }

        return String.format(
                java.util.Locale.getDefault(),
                "%.2f km",
                distance / 1000.0
        );
    }

    public static String getMapsUrl(
            double latitude,
            double longitude) {

        return "https://www.google.com/maps/search/?api=1&query="
                + latitude + "," + longitude;
    }

    public void stopTracking() {

        if (locationManager != null) {

            try {
                locationManager.removeUpdates(listener);
            } catch (RuntimeException ignored) {
            }
        }

        tracking = false;
    }

    public boolean isTracking() {
        return tracking;
    }
}

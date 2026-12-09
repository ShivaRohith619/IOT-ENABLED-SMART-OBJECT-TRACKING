
package com.example.smartobjecttracking;

import android.app.Service;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import java.util.List;

public class TrackingService extends Service {

    private static final String CHANNEL_ID =
            "smarttracker_service";

    private static final int NOTIFICATION_ID = 1001;

    private static final long UPDATE_INTERVAL = 1000;
    private static final long SAVE_INTERVAL = 15000;
    private static final long ESP_POLL_INTERVAL = 3000;

    private BleManager bleManager;
    private LocationHelper locationHelper;
    private ZoneManager zoneManager;
    private AlertManager alertManager;
    private StorageManager storageManager;
    private GatewayManager gatewayManager;

    private final Handler handler =
            new Handler(Looper.getMainLooper());

    private final IBinder binder = new LocalBinder();

    private boolean tracking = false;

    private long lastSave = 0;
    private long lastEspPoll = 0;

    private String currentZone =
            "Location unavailable";

    private int activeThreshold = -75;

    // Allow MainActivity to access the service

    public class LocalBinder extends Binder {

        public TrackingService getService() {
            return TrackingService.this;
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onCreate() {

        super.onCreate();

        BluetoothManager bluetoothManager =
                (BluetoothManager)
                        getSystemService(
                                Context.BLUETOOTH_SERVICE);

        bleManager = new BleManager(
                bluetoothManager == null ?
                        null : bluetoothManager.getAdapter()
        );

        locationHelper = new LocationHelper(this);
        zoneManager = new ZoneManager(this);
        alertManager = new AlertManager(this);
        storageManager = new StorageManager(this);

        gatewayManager = new GatewayManager(
                this,
                storageManager
        );

        createNotificationChannel();
    }

    @Override
    public int onStartCommand(
            Intent intent,
            int flags,
            int startId) {

        if (intent != null &&
                "STOP_TRACKING".equals(intent.getAction())) {

            stopTracking();
            stopSelf();

            return START_NOT_STICKY;
        }

        startTracking();

        return START_NOT_STICKY;
    }

    // Start continuous tracking

    public void startTracking() {

        if (tracking) return;

        Notification notification =
                buildNotification(
                        "Starting object tracking");

        try {

            if (Build.VERSION.SDK_INT >= 29) {

                int types =
                        ServiceInfo
                                .FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;

                if (locationHelper.hasLocationPermission()
                        && locationHelper.isLocationEnabled()) {

                    types |= ServiceInfo
                            .FOREGROUND_SERVICE_TYPE_LOCATION;
                }

                startForeground(
                        NOTIFICATION_ID,
                        notification,
                        types
                );

            } else {

                startForeground(
                        NOTIFICATION_ID,
                        notification
                );
            }

        } catch (RuntimeException e) {

            android.util.Log.e(
                    "TrackingService",
                    "Unable to start foreground service",
                    e
            );

            stopSelf();
            return;
        }

        tracking = true;

        if (gatewayManager.shouldUsePhone()) {

            bleManager.startScanning();
        }

        locationHelper.startTracking();

        lastSave = SystemClock.elapsedRealtime();
        lastEspPoll = 0;

        handler.removeCallbacks(trackingLoop);
        handler.post(trackingLoop);
    }

    // Main tracking loop

    private final Runnable trackingLoop =
            new Runnable() {

                @Override
                public void run() {

                    if (!tracking) return;

                    try {

                        updateTracking();

                    } catch (Exception e) {

                        android.util.Log.e(
                                "TrackingService",
                                "Tracking update failed",
                                e
                        );
                    }

                    if (tracking) {

                        handler.postDelayed(
                                this,
                                UPDATE_INTERVAL
                        );
                    }
                }
            };

    private void updateTracking() {

        long now = SystemClock.elapsedRealtime();

        // Use only sufficiently fresh location data

        Location location = null;

        if (locationHelper.hasValidLocation()) {

            location = locationHelper.getCurrentLocation();

            // Avoid unreliable zone switching
            // when positioning accuracy is poor

            if (location != null &&
                    (!location.hasAccuracy() ||
                            location.getAccuracy() > 100)) {

                location = null;
            }
        }

        // Select geographical zone

        currentZone =
                zoneManager.getCurrentZoneName(location);

        activeThreshold =
                zoneManager.getActiveThreshold(location);

        // Request ESP32 tracking information

        if (gatewayManager.shouldUseESP32() &&
                now - lastEspPoll >= ESP_POLL_INTERVAL) {

            gatewayManager.pollESP32();

            lastEspPoll = now;
        }

        List<StorageManager.TrackedObject> objects =
                storageManager.getObjects();

        int safeCount = 0;
        int alertCount = 0;

        for (StorageManager.TrackedObject object :
                objects) {

            String phoneStatus = null;
            String espStatus = null;

            // Smartphone gateway

            if (gatewayManager.shouldUsePhone()) {

                phoneStatus = bleManager.updateStatus(
                        object.mac,
                        activeThreshold
                );

                BleManager.BleDevice device =
                        bleManager.getDevice(object.mac);

                if (bleManager.isScanning() &&
                        device != null &&
                        device.initialized &&
                        now - device.lastSeen < 10000) {

                    savePhoneDetection(
                            object,
                            device,
                            location
                    );
                }
            }

            // ESP32 gateway

            if (gatewayManager.shouldUseESP32()) {

                GatewayManager.GatewayObject espObject =
                        gatewayManager.getESPObject(
                                object.mac);

                if (espObject != null) {

                    espStatus = espObject.status;

                    long age =
                            System.currentTimeMillis() -
                                    espObject.lastSeenTime;

                    boolean freshDetection =
                            espObject.lastSeenTime > 0 &&
                                    age >= -5000 &&
                                    age <= 10000;

                    if (freshDetection) {

                        saveESPDetection(
                                object,
                                espObject
                        );

                    } else if (
                            "SAFE".equals(espStatus) ||
                                    "WEAK SIGNAL".equals(espStatus) ||
                                    "OUT OF SAFE RANGE".equals(espStatus)) {

                        espStatus = null;
                    }
                }
            }

            // Combine both gateway observations

            String finalStatus =
                    gatewayManager.combineStatus(
                            phoneStatus,
                            espStatus
                    );

            String source = determineSource(
                    phoneStatus,
                    espStatus
            );

            storageManager.updateStatus(
                    object.mac,
                    finalStatus,
                    source
            );

            // Loss unconfirmed still requires
            // the user's attention

            String alertStatus = finalStatus;

            if ("LOSS UNCONFIRMED".equals(finalStatus)) {

                alertStatus = "LOSS UNCONFIRMED";
            }

            alertManager.processStatus(
                    object.mac,
                    object.name,
                    alertStatus
            );

            if ("SAFE".equals(finalStatus)) {

                safeCount++;

            } else if (
                    "LOST".equals(finalStatus) ||
                            "OUT OF SAFE RANGE".equals(finalStatus) ||
                            "LOSS UNCONFIRMED".equals(finalStatus)) {

                alertCount++;
            }
        }

        // Periodic persistent storage

        if (now - lastSave >= SAVE_INTERVAL) {

            storageManager.saveObjects();

            lastSave = now;
        }

        updateNotification(
                objects.size(),
                safeCount,
                alertCount
        );
    }

    // Save smartphone detection

    private void savePhoneDetection(
            StorageManager.TrackedObject object,
            BleManager.BleDevice device,
            Location location) {

        boolean validLocation =
                location != null &&
                        location.getTime() <=
                                device.lastSeenTimestamp &&
                        device.lastSeenTimestamp -
                                location.getTime() <= 30000;

        storageManager.updateDetection(
                object.mac,
                device.filteredRssi,
                device.lastSeenTimestamp,
                "Smartphone",
                validLocation,
                validLocation ?
                        location.getLatitude() : Double.NaN,
                validLocation ?
                        location.getLongitude() : Double.NaN,
                validLocation ?
                        location.getAccuracy() : -1,
                validLocation ?
                        location.getTime() : 0
        );
    }

    // Save ESP32 detection

    private void saveESPDetection(
            StorageManager.TrackedObject object,
            GatewayManager.GatewayObject espObject) {

        storageManager.updateDetection(
                object.mac,
                espObject.rssi,
                espObject.lastSeenTime,
                "ESP32",
                espObject.gpsValid,
                espObject.latitude,
                espObject.longitude,
                espObject.accuracy,
                espObject.locationTime
        );
    }

    // Identify which gateway detected the object

    private boolean isDetected(String status) {

        return "SAFE".equals(status) ||
                "WEAK SIGNAL".equals(status) ||
                "OUT OF SAFE RANGE".equals(status);
    }

    private String determineSource(
            String phoneStatus,
            String espStatus) {

        boolean phone = isDetected(phoneStatus);
        boolean esp = isDetected(espStatus);

        if (phone && esp) {
            return "Both gateways";
        }

        if (phone) {
            return "Smartphone";
        }

        if (esp) {
            return "ESP32";
        }

        return gatewayManager.getGatewayMode();
    }

    // Change gateway operating mode

    public void setGatewayMode(String mode) {

        gatewayManager.setGatewayMode(mode);

        if (!tracking) return;

        if (gatewayManager.shouldUsePhone()) {

            bleManager.startScanning();

        } else {

            bleManager.stopScanning();
        }

        if (gatewayManager.shouldUseESP32()) {

            gatewayManager.pollESP32();

        } else {

            gatewayManager.disconnectHotspot();
        }

        alertManager.resetAlerts();
    }

    // Request local ESP32 Wi-Fi connection

    public void connectToESP32(
            String ssid,
            String password) {

        gatewayManager.connectToESP32Hotspot(
                ssid,
                password
        );
    }

    // Register a tracked object

    public boolean addObject(
            String name,
            String mac) {

        return storageManager.addObject(
                name,
                mac
        );
    }

    public boolean renameObject(
            String mac,
            String name) {

        return storageManager.renameObject(
                mac,
                name
        );
    }

    public boolean deleteObject(String mac) {

        alertManager.removeObject(mac);

        return storageManager.deleteObject(mac);
    }

    // Foreground service notification

    private void createNotificationChannel() {

        if (Build.VERSION.SDK_INT >= 26) {

            NotificationManager manager =
                    (NotificationManager)
                            getSystemService(
                                    NOTIFICATION_SERVICE);

            NotificationChannel channel =
                    new NotificationChannel(
                            CHANNEL_ID,
                            "Background Tracking",
                            NotificationManager.IMPORTANCE_LOW
                    );

            channel.setDescription(
                    "Keeps object tracking active");

            channel.setSound(null, null);
            channel.enableVibration(false);

            if (manager != null) {

                manager.createNotificationChannel(
                        channel);
            }
        }
    }

    private Notification buildNotification(
            String message) {

        Intent openIntent = new Intent(
                this,
                MainActivity.class
        );

        PendingIntent openApp =
                PendingIntent.getActivity(
                        this,
                        100,
                        openIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT |
                                PendingIntent.FLAG_IMMUTABLE
                );

        Intent stopIntent = new Intent(
                this,
                TrackingService.class
        );

        stopIntent.setAction("STOP_TRACKING");

        PendingIntent stopAction =
                PendingIntent.getService(
                        this,
                        101,
                        stopIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT |
                                PendingIntent.FLAG_IMMUTABLE
                );

        Notification.Builder builder;

        if (Build.VERSION.SDK_INT >= 26) {

            builder = new Notification.Builder(
                    this,
                    CHANNEL_ID
            );

        } else {

            builder = new Notification.Builder(this);
        }

        return builder
                .setSmallIcon(
                        android.R.drawable.ic_menu_mylocation)
                .setContentTitle("SmartTracker Active")
                .setContentText(message)
                .setContentIntent(openApp)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(
                        android.R.drawable.ic_menu_close_clear_cancel,
                        "Stop Tracking",
                        stopAction
                )
                .build();
    }

    private void updateNotification(
            int total,
            int safe,
            int alerts) {

        NotificationManager manager =
                (NotificationManager)
                        getSystemService(
                                NOTIFICATION_SERVICE);

        String message =
                safe + "/" + total + " safe"
                        + " | Alerts: " + alerts
                        + " | " + currentZone;

        if (manager != null) {

            try {

                manager.notify(
                        NOTIFICATION_ID,
                        buildNotification(message)
                );

            } catch (SecurityException ignored) {
            }
        }
    }

    // Stop tracking safely

    public void stopTracking() {

        tracking = false;

        handler.removeCallbacks(trackingLoop);

        bleManager.stopScanning();
        locationHelper.stopTracking();

        alertManager.resetAlerts();

        gatewayManager.disconnectHotspot();

        storageManager.saveObjects();

        if (Build.VERSION.SDK_INT >= 24) {

            stopForeground(STOP_FOREGROUND_REMOVE);

        } else {

            stopForeground(true);
        }
    }

    // Access methods for MainActivity

    public boolean isTracking() {
        return tracking;
    }

    public String getCurrentZone() {
        return currentZone;
    }

    public int getActiveThreshold() {
        return activeThreshold;
    }

    public BleManager getBleManager() {
        return bleManager;
    }

    public LocationHelper getLocationHelper() {
        return locationHelper;
    }

    public ZoneManager getZoneManager() {
        return zoneManager;
    }

    public AlertManager getAlertManager() {
        return alertManager;
    }

    public StorageManager getStorageManager() {
        return storageManager;
    }

    public GatewayManager getGatewayManager() {
        return gatewayManager;
    }

    @Override
    public void onDestroy() {

        stopTracking();

        gatewayManager.release();
        alertManager.release();

        handler.removeCallbacksAndMessages(null);

        super.onDestroy();
    }
}

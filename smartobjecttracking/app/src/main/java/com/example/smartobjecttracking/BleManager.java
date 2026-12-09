package com.example.smartobjecttracking;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class BleManager {

    private static final double ALPHA = 0.2;
    private static final long LOSS_TIMEOUT = 10000;
    private static final long WEAK_TIMEOUT = 5000;
    private static final int HYSTERESIS = 5;

    private final BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private boolean scanning = false;

    private final Map<String, BleDevice> devices =
            new HashMap<>();

    public static class BleDevice {

        public String name;
        public String mac;

        public int rawRssi;
        public double filteredRssi;

        public long lastSeen;
        public long weakSince = 0;

        public long lastSeenTimestamp;

        public String status = "SEARCHING";
        public boolean initialized = false;

        public BleDevice(String name, String mac) {
            this.name = name;
            this.mac = mac;
        }
    }

    public BleManager(BluetoothAdapter adapter) {
        this.adapter = adapter;
    }

    private final ScanCallback scanCallback =
            new ScanCallback() {

                @SuppressLint("MissingPermission")
                @Override
                public void onScanResult(
                        int callbackType,
                        ScanResult result) {

                    String mac = result.getDevice()
                            .getAddress()
                            .toUpperCase(Locale.ROOT);

                    String name = null;

                    if (result.getScanRecord() != null) {
                        name = result.getScanRecord()
                                .getDeviceName();
                    }

                    if (name == null) {
                        name = result.getDevice().getName();
                    }

                    if (name == null) {
                        name = "Unknown Device";
                    }

                    int rssi = result.getRssi();

                    synchronized (BleManager.this) {

                        if (!scanning) return;

                        BleDevice device = devices.get(mac);

                        if (device == null) {
                            device = new BleDevice(name, mac);
                            devices.put(mac, device);
                        }

                        if (!name.equals("Unknown Device")) {
                            device.name = name;
                        }

                        device.rawRssi = rssi;

                        long now = SystemClock.elapsedRealtime();

                        // Reset filter after a long signal gap
                        if (!device.initialized ||
                                now - device.lastSeen > LOSS_TIMEOUT) {

                            device.filteredRssi = rssi;
                            device.initialized = true;
                            device.weakSince = 0;

                        } else {

                            device.filteredRssi =
                                    ALPHA * rssi +
                                            (1 - ALPHA) *
                                                    device.filteredRssi;
                        }

                        device.lastSeen = now;

                        device.lastSeenTimestamp =
                                System.currentTimeMillis();
                    }
                }

                @Override
                public void onScanFailed(int errorCode) {
                    synchronized (BleManager.this) {
                        scanning = false;
                    }
                }
            };

    @SuppressLint("MissingPermission")
    public synchronized boolean startScanning() {

        if (scanning) return true;

        if (adapter == null ||
                !adapter.isEnabled()) {
            return false;
        }

        scanner = adapter.getBluetoothLeScanner();

        if (scanner == null) return false;

        ScanSettings settings =
                new ScanSettings.Builder()
                        .setScanMode(
                                ScanSettings.SCAN_MODE_LOW_LATENCY)
                        .build();

        try {

            scanning = true;

            scanner.startScan(
                    null,
                    settings,
                    scanCallback
            );

            return true;

        } catch (RuntimeException e) {

            scanning = false;
            return false;
        }
    }

    @SuppressLint("MissingPermission")
    public synchronized void stopScanning() {

        boolean wasScanning = scanning;
        scanning = false;

        if (scanner != null && wasScanning) {
            try {
                scanner.stopScan(scanCallback);
            } catch (RuntimeException ignored) {
            }
        }

        for (BleDevice device : devices.values()) {
            device.status = "STOPPED";
            device.weakSince = 0;
            device.initialized = false;
        }
    }

    public synchronized boolean isScanning() {
        return scanning;
    }

    public synchronized List<BleDevice> getDevices() {

        List<BleDevice> result = new ArrayList<>();

        long now = SystemClock.elapsedRealtime();

        for (BleDevice device : devices.values()) {

            if (now - device.lastSeen < LOSS_TIMEOUT) {
                result.add(copyDevice(device));
            }
        }

        return result;
    }

    public synchronized BleDevice getDevice(String mac) {

        if (mac == null) return null;

        BleDevice device = devices.get(
                mac.toUpperCase(Locale.ROOT));

        return device == null ?
                null : copyDevice(device);
    }

    public synchronized String updateStatus(
            String mac,
            int threshold) {

        if (!scanning) {
            return "SCANNER UNAVAILABLE";
        }

        if (mac == null) return "NOT DETECTED";

        BleDevice device = devices.get(
                mac.toUpperCase(Locale.ROOT));

        if (device == null ||
                !device.initialized) {
            return "NOT DETECTED";
        }

        long now = SystemClock.elapsedRealtime();

        // Complete signal loss
        if (now - device.lastSeen >= LOSS_TIMEOUT) {

            device.status = "LOST";
            device.weakSince = 0;

            return device.status;
        }

        // Hysteresis-based recovery
        if (device.status.equals("OUT OF SAFE RANGE")) {

            if (device.filteredRssi >=
                    threshold + HYSTERESIS) {

                device.status = "SAFE";
                device.weakSince = 0;
            }

            return device.status;
        }

        // Weak signal confirmation
        if (device.filteredRssi < threshold) {

            if (device.weakSince == 0) {
                device.weakSince = now;
            }

            if (now - device.weakSince >= WEAK_TIMEOUT) {

                device.status = "OUT OF SAFE RANGE";

            } else {

                device.status = "WEAK SIGNAL";
            }

        } else {

            device.weakSince = 0;
            device.status = "SAFE";
        }

        return device.status;
    }

    private BleDevice copyDevice(BleDevice source) {

        BleDevice copy =
                new BleDevice(source.name, source.mac);

        copy.rawRssi = source.rawRssi;
        copy.filteredRssi = source.filteredRssi;
        copy.lastSeen = source.lastSeen;
        copy.lastSeenTimestamp = source.lastSeenTimestamp;
        copy.weakSince = source.weakSince;
        copy.status = source.status;
        copy.initialized = source.initialized;

        return copy;
    }
}

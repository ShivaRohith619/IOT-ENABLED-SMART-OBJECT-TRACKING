package com.example.smartobjecttracking;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiNetworkSpecifier;
import android.os.Build;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class GatewayManager {

    public static final String PHONE = "PHONE";
    public static final String ESP32 = "ESP32";
    public static final String DUAL = "DUAL";

    private static final long GATEWAY_TIMEOUT = 10000;

    private final ConnectivityManager connectivityManager;
    private final StorageManager storageManager;

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    private volatile Network localNetwork;

    private ConnectivityManager.NetworkCallback
            wifiCallback;

    private volatile boolean espConnected = false;
    private volatile boolean polling = false;

    private volatile long lastGatewayResponse = 0;

    private volatile String connectionStatus =
            "Not connected";

    private volatile String gatewayMode;

    private volatile List<GatewayObject> espObjects =
            new ArrayList<>();

    // ESP32 tracking data model

    public static class GatewayObject {

        public String name;
        public String mac;

        public String status = "NOT DETECTED";

        public double rssi = Double.NaN;

        public double latitude = Double.NaN;
        public double longitude = Double.NaN;

        public boolean gpsValid = false;

        public float accuracy = -1;

        public long lastSeenTime = 0;
        public long locationTime = 0;

        public String zone = "Unknown";

        public int threshold = -75;
    }

    public GatewayManager(
            Context context,
            StorageManager storageManager) {

        this.storageManager = storageManager;

        connectivityManager =
                (ConnectivityManager)
                        context.getSystemService(
                                Context.CONNECTIVITY_SERVICE);

        gatewayMode = storageManager.getGatewayMode();
    }

    // Gateway selection

    public void setGatewayMode(String mode) {

        if (!PHONE.equals(mode) &&
                !ESP32.equals(mode) &&
                !DUAL.equals(mode)) {

            return;
        }

        gatewayMode = mode;

        storageManager.setGatewayMode(mode);
    }

    public String getGatewayMode() {
        return gatewayMode;
    }

    public boolean shouldUsePhone() {

        return PHONE.equals(gatewayMode) ||
                DUAL.equals(gatewayMode);
    }

    public boolean shouldUseESP32() {

        return ESP32.equals(gatewayMode) ||
                DUAL.equals(gatewayMode);
    }

    // Check validated internet connection

    public boolean isInternetAvailable() {

        if (connectivityManager == null) {
            return false;
        }

        for (Network network :
                connectivityManager.getAllNetworks()) {

            NetworkCapabilities capabilities =
                    connectivityManager
                            .getNetworkCapabilities(network);

            if (capabilities != null &&
                    capabilities.hasCapability(
                            NetworkCapabilities
                                    .NET_CAPABILITY_INTERNET)
                    &&
                    capabilities.hasCapability(
                            NetworkCapabilities
                                    .NET_CAPABILITY_VALIDATED)) {

                return true;
            }
        }

        return false;
    }

    // Check ESP32 response freshness

    public boolean isESP32Connected() {

        return espConnected &&
                SystemClock.elapsedRealtime() -
                        lastGatewayResponse
                        < GATEWAY_TIMEOUT;
    }

    public String getConnectionStatus() {
        return connectionStatus;
    }

    // Configure ESP32 address

    public void setGatewayUrl(String address) {

        if (address == null) return;

        address = address.trim();

        if (!address.startsWith("http://") &&
                !address.startsWith("https://")) {

            address = "http://" + address;
        }

        while (address.endsWith("/")) {

            address = address.substring(
                    0, address.length() - 1);
        }

        try {

            URL url = new URL(address);

            if (url.getHost().isEmpty()) {
                return;
            }

            storageManager.setGatewayUrl(address);

        } catch (Exception ignored) {
        }
    }

    public String getGatewayUrl() {

        return storageManager.getGatewayUrl();
    }

    // Request connection to ESP32 hotspot
    // Android may display a connection approval dialog

    @SuppressLint("MissingPermission")
    public synchronized void connectToESP32Hotspot(
            String ssid,
            String password) {

        if (Build.VERSION.SDK_INT < 29) {

            connectionStatus =
                    "Connect through Android Wi-Fi settings";

            return;
        }

        if (connectivityManager == null) {
            return;
        }

        disconnectHotspot();

        try {

            WifiNetworkSpecifier specifier =
                    new WifiNetworkSpecifier.Builder()
                            .setSsid(ssid)
                            .setWpa2Passphrase(password)
                            .build();

            NetworkRequest request =
                    new NetworkRequest.Builder()
                            .addTransportType(
                                    NetworkCapabilities
                                            .TRANSPORT_WIFI)
                            .removeCapability(
                                    NetworkCapabilities
                                            .NET_CAPABILITY_INTERNET)
                            .setNetworkSpecifier(specifier)
                            .build();

            wifiCallback =
                    new ConnectivityManager.NetworkCallback() {

                        @Override
                        public void onAvailable(Network network) {

                            localNetwork = network;

                            connectionStatus =
                                    "ESP32 Wi-Fi connected";

                            pollESP32();
                        }

                        @Override
                        public void onLost(Network network) {

                            if (network.equals(localNetwork)) {

                                localNetwork = null;
                                espConnected = false;

                                connectionStatus =
                                        "ESP32 Wi-Fi disconnected";
                            }
                        }

                        @Override
                        public void onUnavailable() {

                            localNetwork = null;
                            espConnected = false;

                            connectionStatus =
                                    "ESP32 hotspot unavailable";
                        }
                    };

            connectionStatus =
                    "Connecting to ESP32 hotspot";

            connectivityManager.requestNetwork(
                    request,
                    wifiCallback,
                    30000
            );

        } catch (RuntimeException e) {

            connectionStatus =
                    "Wi-Fi connection failed: " +
                            e.getMessage();

            disconnectHotspot();
        }
    }

    // Disconnect local hotspot request

    public synchronized void disconnectHotspot() {

        if (wifiCallback != null &&
                connectivityManager != null) {

            try {

                connectivityManager
                        .unregisterNetworkCallback(
                                wifiCallback);

            } catch (Exception ignored) {
            }
        }

        wifiCallback = null;
        localNetwork = null;
        espConnected = false;

        connectionStatus = "Not connected";
    }

    // Retrieve ESP32 tracking data asynchronously

    public synchronized void pollESP32() {

        if (!shouldUseESP32() || polling ||
                executor.isShutdown()) {
            return;
        }

        polling = true;

        executor.execute(() -> {

            HttpURLConnection connection = null;

            try {

                String address =
                        storageManager.getGatewayUrl();

                while (address.endsWith("/")) {

                    address = address.substring(
                            0, address.length() - 1);
                }

                URL url = new URL(
                        address + "/api/status");

                Network network = localNetwork;

                if (network != null) {

                    connection = (HttpURLConnection)
                            network.openConnection(url);

                } else {

                    connection = (HttpURLConnection)
                            url.openConnection();
                }

                connection.setRequestMethod("GET");

                connection.setConnectTimeout(3000);
                connection.setReadTimeout(3000);

                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);

                connection.setRequestProperty(
                        "Accept",
                        "application/json"
                );

                int responseCode =
                        connection.getResponseCode();

                if (responseCode != 200) {

                    throw new Exception(
                            "HTTP " + responseCode);
                }

                StringBuilder response =
                        new StringBuilder();

                try (BufferedReader reader =
                             new BufferedReader(
                                     new InputStreamReader(
                                             connection
                                                     .getInputStream()))) {

                    String line;

                    while ((line = reader.readLine())
                            != null) {

                        response.append(line);

                        if (response.length() > 262144) {
                            throw new Exception(
                                    "Response too large");
                        }
                    }
                }

                parseGatewayResponse(
                        response.toString());

                lastGatewayResponse =
                        SystemClock.elapsedRealtime();

                espConnected = true;

                connectionStatus =
                        "ESP32 gateway online";

            } catch (Exception e) {

                espConnected = false;

                connectionStatus =
                        "ESP32 unavailable: " +
                                e.getMessage();

            } finally {

                if (connection != null) {
                    connection.disconnect();
                }

                polling = false;
            }
        });
    }

    // Convert ESP32 JSON response into object records

    private volatile String zoneSnapshot = null;
    public String getZoneSnapshot() { return isESP32Connected() ? zoneSnapshot : null; }

    private void parseGatewayResponse(
            String response) throws Exception {

        JSONObject root = new JSONObject(response);

        if (!"ESP32".equalsIgnoreCase(
                root.optString("gateway"))) {

            throw new Exception(
                    "Invalid gateway response");
        }

        List<GatewayObject> result =
                new ArrayList<>();

        JSONArray array = root.optJSONArray("objects");

        if (array != null) {

            for (int i = 0; i < array.length(); i++) {

                GatewayObject object =
                        parseObject(array.getJSONObject(i));

                if (!object.mac.isEmpty()) {
                    result.add(object);
                }
            }

        } else {

            // Also support single-object ESP32 firmware

            GatewayObject object = parseObject(root);

            if (!object.mac.isEmpty()) {
                result.add(object);
            }
        }

        espObjects = result;
        zoneSnapshot = root.has("zones") ? root.toString() : null;
    }

    private GatewayObject parseObject(JSONObject json) {

        GatewayObject object = new GatewayObject();

        object.name = json.optString(
                "name",
                json.optString("object", "Unknown"));

        object.mac = json.optString("mac", "")
                .toUpperCase(Locale.ROOT);

        object.status = json.optString(
                "status", "NOT DETECTED");

        object.rssi = json.optDouble(
                "rssi", Double.NaN);

        object.latitude = json.optDouble(
                "latitude", Double.NaN);

        object.longitude = json.optDouble(
                "longitude", Double.NaN);

        object.accuracy =
                (float) json.optDouble("accuracy", -1);

        object.gpsValid =
                json.optBoolean("gpsValid", false)
                        && object.latitude >= -90
                        && object.latitude <= 90
                        && object.longitude >= -180
                        && object.longitude <= 180;

        object.lastSeenTime = json.optLong(
                "lastSeenTime", 0);

        object.locationTime = json.optLong(
                "locationTime", 0);

        object.zone = json.optString(
                "zone", "Unknown");

        object.threshold = json.optInt(
                "threshold", -75);

        return object;
    }

    // Retrieve fresh ESP32 object data

    public List<GatewayObject> getESPObjects() {

        if (!isESP32Connected()) {
            return new ArrayList<>();
        }

        return new ArrayList<>(espObjects);
    }

    public GatewayObject getESPObject(String mac) {

        if (mac == null || !isESP32Connected()) {
            return null;
        }

        for (GatewayObject object : espObjects) {

            if (object.mac.equalsIgnoreCase(mac)) {
                return object;
            }
        }

        return null;
    }

    // Determine current network operating mode

    public String getNetworkMode() {

        if (isInternetAvailable()) {

            return "ONLINE";

        } else if (isESP32Connected()) {

            return "LOCAL GATEWAY";

        } else {

            return "OFFLINE";
        }
    }

    // Combine observations from both gateways

    public String combineStatus(
            String phoneStatus,
            String espStatus) {

        if (PHONE.equals(gatewayMode)) {

            return phoneStatus == null ?
                    "SCANNER UNAVAILABLE" : phoneStatus;
        }

        if (ESP32.equals(gatewayMode)) {

            return espStatus == null ?
                    "GATEWAY UNAVAILABLE" : espStatus;
        }

        // Dual gateway mode

        if ("SAFE".equals(phoneStatus) ||
                "SAFE".equals(espStatus)) {

            return "SAFE";
        }

        if ("WEAK SIGNAL".equals(phoneStatus) ||
                "WEAK SIGNAL".equals(espStatus)) {

            return "WEAK SIGNAL";
        }

        if ("OUT OF SAFE RANGE".equals(phoneStatus) ||
                "OUT OF SAFE RANGE".equals(espStatus)) {

            return "OUT OF SAFE RANGE";
        }

        if ("LOST".equals(phoneStatus) &&
                "LOST".equals(espStatus)) {

            return "LOST";
        }

        if ("LOST".equals(phoneStatus) ||
                "LOST".equals(espStatus)) {

            return "LOSS UNCONFIRMED";
        }

        if ("NOT DETECTED".equals(phoneStatus) ||
                "NOT DETECTED".equals(espStatus)) {

            return "NOT DETECTED";
        }

        return "GATEWAY UNAVAILABLE";
    }

    // Release network resources

    public void release() {

        disconnectHotspot();

        executor.shutdownNow();

        espConnected = false;
    }
}


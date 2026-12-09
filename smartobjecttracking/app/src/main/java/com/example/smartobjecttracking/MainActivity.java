package com.example.smartobjecttracking;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.WebView;
import android.widget.*;

import androidx.appcompat.app.AppCompatActivity;

import java.text.SimpleDateFormat;
import java.util.*;

public class MainActivity extends AppCompatActivity {

    private static final int PERMISSION_REQUEST = 101;
    private static final int WIFI_PERMISSION = 102;

    private static final int WHITE = Color.WHITE;
    private static final int MUTED = Color.parseColor("#94A3B8");
    private static final int BLUE = Color.parseColor("#60A5FA");
    private static final int GREEN = Color.parseColor("#4ADE80");
    private static final int RED = Color.parseColor("#F87171");
    private static final int YELLOW = Color.parseColor("#FBBF24");
    private static final int CARD = Color.parseColor("#182334");

    private TrackingService service;
    private boolean bound = false;

    private final Handler handler =
            new Handler(Looper.getMainLooper());

    private MapHelper mapHelper;
    private WebView trackerMap;

    private View[] screens;
    private View[] navigation;
    private ImageView[] navIcons;
    private TextView[] navTexts;

    private int currentPage = 0;

    private TextView pageTitle, pageSubtitle;
    private TextView trackingStatus, summaryText;
    private TextView zoneText, thresholdText;
    private TextView totalCount, nearbyCount, missingCount;
    private TextView activeZoneText;
    private TextView gatewayText, networkText, locationText;

    private TextView mapObjectStatus;
    private TextView mapDistanceText;
    private TextView mapLastSeenText;
    private TextView mapGatewayText;

    private LinearLayout homeObjectsContainer;
    private LinearLayout objectsContainer;
    private LinearLayout zonesContainer;

    private Button startButton, stopButton;
    private Button directionsButton;

    private Spinner mapObjectSpinner;

    private String selectedMac = "";
    private String objectSignature = "";
    private String zoneSignature = "";
    private String spinnerSignature = "";

    private final List<String> spinnerMacs =
            new ArrayList<>();

    private final ServiceConnection connection =
            new ServiceConnection() {

                @Override
                public void onServiceConnected(
                        ComponentName name,
                        IBinder binder
                ) {

                    TrackingService.LocalBinder localBinder =
                            (TrackingService.LocalBinder) binder;

                    service = localBinder.getService();
                    bound = true;

                    invalidateCards();
                    refreshDashboard();
                }

                @Override
                public void onServiceDisconnected(
                        ComponentName name
                ) {
                    service = null;
                    bound = false;
                }
            };

    private final Runnable refreshTask = new Runnable() {

        @Override
        public void run() {
            refreshDashboard();
            handler.postDelayed(this, 1000);
        }
    };

    // ==========================================
    // ACTIVITY LIFECYCLE
    // ==========================================

    @Override
    protected void onCreate(Bundle savedInstanceState) {

        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        initializeViews();
        styleCards();
        setupNavigation();
        setupButtons();

        mapHelper = new MapHelper(trackerMap);

        showPage(0);
    }

    @Override
    protected void onStart() {

        super.onStart();

        Intent intent =
                new Intent(this, TrackingService.class);

        bindService(
                intent,
                connection,
                Context.BIND_AUTO_CREATE
        );

        handler.removeCallbacks(refreshTask);
        handler.post(refreshTask);
    }

    @Override
    protected void onStop() {

        handler.removeCallbacks(refreshTask);

        if (bound) {
            unbindService(connection);
            bound = false;
            service = null;
        }

        super.onStop();
    }

    @Override
    protected void onDestroy() {

        handler.removeCallbacksAndMessages(null);

        if (mapHelper != null) {
            mapHelper.release();
        }

        if (trackerMap != null) {

            ViewParent parent = trackerMap.getParent();

            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).removeView(trackerMap);
            }

            trackerMap.destroy();
        }

        super.onDestroy();
    }

    // ==========================================
    // INITIALIZE INTERFACE
    // ==========================================

    private void initializeViews() {

        pageTitle = findViewById(R.id.pageTitle);
        pageSubtitle = findViewById(R.id.pageSubtitle);

        trackingStatus = findViewById(R.id.trackingStatus);
        summaryText = findViewById(R.id.summaryText);
        zoneText = findViewById(R.id.zoneText);
        thresholdText = findViewById(R.id.thresholdText);

        totalCount = findViewById(R.id.totalCount);
        nearbyCount = findViewById(R.id.nearbyCount);
        missingCount = findViewById(R.id.missingCount);

        activeZoneText = findViewById(R.id.activeZoneText);

        gatewayText = findViewById(R.id.gatewayText);
        networkText = findViewById(R.id.networkText);
        locationText = findViewById(R.id.locationText);

        mapObjectStatus = findViewById(R.id.mapObjectStatus);
        mapDistanceText = findViewById(R.id.mapDistanceText);
        mapLastSeenText = findViewById(R.id.mapLastSeenText);
        mapGatewayText = findViewById(R.id.mapGatewayText);

        homeObjectsContainer =
                findViewById(R.id.homeObjectsContainer);

        objectsContainer =
                findViewById(R.id.objectsContainer);

        zonesContainer =
                findViewById(R.id.zonesContainer);

        startButton = findViewById(R.id.startButton);
        stopButton = findViewById(R.id.stopButton);

        directionsButton =
                findViewById(R.id.directionsButton);

        trackerMap = findViewById(R.id.trackerMap);

        mapObjectSpinner =
                findViewById(R.id.mapObjectSpinner);

        screens = new View[] {
                findViewById(R.id.homeScreen),
                findViewById(R.id.objectsScreen),
                findViewById(R.id.mapScreen),
                findViewById(R.id.zonesScreen),
                findViewById(R.id.settingsScreen)
        };

        navigation = new View[] {
                findViewById(R.id.navHome),
                findViewById(R.id.navObjects),
                findViewById(R.id.navMap),
                findViewById(R.id.navZones),
                findViewById(R.id.navSettings)
        };

        navIcons = new ImageView[] {
                findViewById(R.id.navHomeIcon),
                findViewById(R.id.navObjectsIcon),
                findViewById(R.id.navMapIcon),
                findViewById(R.id.navZonesIcon),
                findViewById(R.id.navSettingsIcon)
        };

        navTexts = new TextView[] {
                findViewById(R.id.navHomeText),
                findViewById(R.id.navObjectsText),
                findViewById(R.id.navMapText),
                findViewById(R.id.navZonesText),
                findViewById(R.id.navSettingsText)
        };
    }

    // ==========================================
    // VISUAL STYLING
    // ==========================================

    private int dp(float value) {

        return Math.round(
                value * getResources()
                        .getDisplayMetrics().density
        );
    }

    private GradientDrawable rounded(
            int color,
            int radius
    ) {

        GradientDrawable drawable =
                new GradientDrawable();

        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));

        return drawable;
    }

    private void styleCards() {

        int[] cards = {
                R.id.totalCard,
                R.id.nearbyCard,
                R.id.missingCard,
                R.id.mapInfoCard,
                R.id.gatewayInfoCard
        };

        for (int id : cards) {

            View view = findViewById(id);
            view.setBackground(rounded(CARD, 18));
        }

        findViewById(R.id.protectionCard)
                .setBackground(rounded(
                        Color.parseColor("#142C29"), 22
                ));

        findViewById(R.id.zoneInfoCard)
                .setBackground(rounded(
                        Color.parseColor("#142C29"), 18
                ));

        trackerMap.setBackground(
                rounded(Color.parseColor("#E2E8F0"), 16)
        );

        trackerMap.setClipToOutline(true);
    }

    private TextView makeText(
            String text,
            int size,
            int color,
            boolean bold
    ) {

        TextView view = new TextView(this);

        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);

        if (bold) {
            view.setTypeface(
                    Typeface.DEFAULT,
                    Typeface.BOLD
            );
        }

        return view;
    }

    private LinearLayout makeCard() {

        LinearLayout card = new LinearLayout(this);

        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(rounded(CARD, 18));

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        -1, -2
                );

        params.bottomMargin = dp(12);

        card.setLayoutParams(params);

        return card;
    }

    private void addText(
            LinearLayout parent,
            String text,
            int size,
            int color,
            boolean bold
    ) {

        TextView view =
                makeText(text, size, color, bold);

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(-1, -2);

        params.topMargin = dp(5);

        parent.addView(view, params);
    }

    // ==========================================
    // NAVIGATION
    // ==========================================

    private void setupNavigation() {

        for (int i = 0; i < navigation.length; i++) {

            final int page = i;

            navigation[i].setOnClickListener(
                    v -> showPage(page)
            );
        }

        mapObjectSpinner.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {

                    @Override
                    public void onItemSelected(
                            AdapterView<?> parent,
                            View view,
                            int position,
                            long id
                    ) {

                        if (position >= 0 &&
                                position < spinnerMacs.size()) {

                            selectedMac =
                                    spinnerMacs.get(position);

                            refreshMapScreen();
                        }
                    }

                    @Override
                    public void onNothingSelected(
                            AdapterView<?> parent
                    ) {}
                });
    }

    private void showPage(int page) {

        currentPage = page;

        String[] titles = {
                "SmartTracker",
                "My objects",
                "Find my object",
                "Smart zones",
                "Settings"
        };

        String[] subtitles = {
                "Keep what matters close.",
                "Manage your belongings",
                "Locate the last detected position",
                "Location-based adaptive protection",
                "Personalize your experience"
        };

        pageTitle.setText(titles[page]);
        pageSubtitle.setText(subtitles[page]);

        for (int i = 0; i < screens.length; i++) {

            screens[i].setVisibility(
                    i == page ? View.VISIBLE : View.GONE
            );

            int color = i == page ? BLUE : MUTED;

            navIcons[i].setColorFilter(color);
            navTexts[i].setTextColor(color);

            navigation[i].setBackground(
                    rounded(
                            i == page
                                    ? Color.parseColor("#1E304B")
                                    : Color.TRANSPARENT,
                            12
                    )
            );
        }

        invalidateCards();
        refreshDashboard();

        if (page == 2 && mapHelper != null) {

            trackerMap.postDelayed(() -> {
                mapHelper.refreshMap();
                mapHelper.showBoth();
            }, 300);
        }
    }

    // ==========================================
    // BUTTON ACTIONS
    // ==========================================

    private void setupButtons() {

        startButton.setOnClickListener(
                v -> requestTrackingPermissions()
        );

        stopButton.setOnClickListener(
                v -> stopTracking()
        );

        findViewById(R.id.viewAllObjectsButton)
                .setOnClickListener(v -> showPage(1));

        findViewById(R.id.addObjectButton)
                .setOnClickListener(v -> showAddObject());

        findViewById(R.id.addZoneButton)
                .setOnClickListener(v -> showZoneDialog(null));

        findViewById(R.id.gatewayButton)
                .setOnClickListener(v -> showGatewayDialog());

        findViewById(R.id.connectEspButton)
                .setOnClickListener(v -> requestWifiPermission());

        findViewById(R.id.alertButton)
                .setOnClickListener(v -> showAlertSettings());

        findViewById(R.id.historyButton)
                .setOnClickListener(v -> showHistory());

        findViewById(R.id.headerHistoryButton)
                .setOnClickListener(v -> showHistory());

        findViewById(R.id.advancedButton)
                .setOnClickListener(v -> showAdvanced());

        findViewById(R.id.reloadMapButton)
                .setOnClickListener(v -> {

                    if (mapHelper != null) {
                        mapHelper.reloadMap();
                        showPage(2);
                    }
                });

        findViewById(R.id.myLocationButton)
                .setOnClickListener(v -> {

                    if (mapHelper != null) {
                        mapHelper.centerUser();
                    }
                });

        directionsButton.setOnClickListener(
                v -> openDirections()
        );
    }

    // ==========================================
    // PERMISSIONS
    // ==========================================

    private boolean hasPermission(String permission) {

        return checkSelfPermission(permission)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestTrackingPermissions() {

        List<String> permissions = new ArrayList<>();

        if (Build.VERSION.SDK_INT >= 31) {

            if (!hasPermission(
                    Manifest.permission.BLUETOOTH_SCAN
            )) {
                permissions.add(
                        Manifest.permission.BLUETOOTH_SCAN
                );
            }

            if (!hasPermission(
                    Manifest.permission.BLUETOOTH_CONNECT
            )) {
                permissions.add(
                        Manifest.permission.BLUETOOTH_CONNECT
                );
            }
        }

        if (!hasPermission(
                Manifest.permission.ACCESS_FINE_LOCATION
        )) {

            permissions.add(
                    Manifest.permission.ACCESS_FINE_LOCATION
            );

            permissions.add(
                    Manifest.permission.ACCESS_COARSE_LOCATION
            );
        }

        if (Build.VERSION.SDK_INT >= 33 &&
                !hasPermission(
                        Manifest.permission.POST_NOTIFICATIONS
                )) {

            permissions.add(
                    Manifest.permission.POST_NOTIFICATIONS
            );
        }

        if (!permissions.isEmpty()) {

            requestPermissions(
                    permissions.toArray(new String[0]),
                    PERMISSION_REQUEST
            );

        } else {
            startTracking();
        }
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults
    ) {

        super.onRequestPermissionsResult(
                requestCode,
                permissions,
                grantResults
        );

        if (requestCode == PERMISSION_REQUEST) {

            if (Build.VERSION.SDK_INT >= 31 &&
                    (!hasPermission(
                            Manifest.permission.BLUETOOTH_SCAN
                    ) ||
                            !hasPermission(
                                    Manifest.permission.BLUETOOTH_CONNECT
                            ))) {

                toast("Bluetooth permission is required");
                return;
            }

            if (Build.VERSION.SDK_INT < 31 &&
                    !hasPermission(
                            Manifest.permission.ACCESS_FINE_LOCATION
                    )) {

                toast("Location permission is required for BLE");
                return;
            }

            startTracking();

        } else if (requestCode == WIFI_PERMISSION) {

            if (grantResults.length > 0 &&
                    grantResults[0] ==
                            PackageManager.PERMISSION_GRANTED) {

                showEspConnectionDialog();

            } else {
                toast("Wi-Fi permission is required");
            }
        }
    }

    // ==========================================
    // START AND STOP PROTECTION
    // ==========================================

    @SuppressLint("MissingPermission")
    private void startTracking() {

        BluetoothManager manager =
                (BluetoothManager)
                        getSystemService(BLUETOOTH_SERVICE);

        BluetoothAdapter adapter =
                manager == null
                        ? null : manager.getAdapter();

        if (adapter == null) {

            toast("Bluetooth is unavailable");
            return;
        }

        if (!adapter.isEnabled()) {

            startActivity(
                    new Intent(
                            BluetoothAdapter.ACTION_REQUEST_ENABLE
                    )
            );

            toast("Enable Bluetooth and press Start again");
            return;
        }

        Intent intent =
                new Intent(this, TrackingService.class);

        try {

            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }

            toast("Starting protection");

        } catch (Exception e) {

            toast("Unable to start protection: " +
                    e.getMessage());
        }
    }

    private void stopTracking() {

        if (service != null) {
            service.stopTracking();
        }

        stopService(
                new Intent(this, TrackingService.class)
        );

        invalidateCards();
        refreshDashboard();

        toast("Protection paused");
    }

    // ==========================================
    // DASHBOARD
    // ==========================================

    private void refreshDashboard() {

        if (service == null) return;

        boolean tracking = service.isTracking();

        List<StorageManager.TrackedObject> objects =
                service.getStorageManager().getObjects();

        int nearby = 0;
        int alerts = 0;

        if (tracking) {

            for (StorageManager.TrackedObject object : objects) {

                if ("SAFE".equals(object.status)) {
                    nearby++;
                }

                if ("LOST".equals(object.status) ||
                        "OUT OF SAFE RANGE".equals(object.status) ||
                        "LOSS UNCONFIRMED".equals(object.status)) {

                    alerts++;
                }
            }
        }

        trackingStatus.setText(
                tracking
                        ? "Protection active"
                        : "Protection paused"
        );

        trackingStatus.setTextColor(
                tracking ? GREEN : YELLOW
        );

        summaryText.setText(
                !tracking
                        ? "Start protection to monitor your objects"
                        : objects.isEmpty()
                        ? "Add an object to begin monitoring"
                        : nearby + " of " + objects.size() +
                        " objects within safe range"
        );

        totalCount.setText(
                String.valueOf(objects.size())
        );

        nearbyCount.setText(
                tracking ? String.valueOf(nearby) : "—"
        );

        missingCount.setText(
                tracking ? String.valueOf(alerts) : "—"
        );

        String zone = service.getCurrentZone();

        zoneText.setText("Current zone: " + zone);
        activeZoneText.setText("Active zone: " + zone);

        thresholdText.setText(
                "Protection: " +
                        sensitivityName(service.getActiveThreshold())
        );

        startButton.setVisibility(
                tracking ? View.GONE : View.VISIBLE
        );

        stopButton.setVisibility(
                tracking ? View.VISIBLE : View.GONE
        );

        refreshGatewayInformation();

        if (currentPage == 0 || currentPage == 1) {
            renderObjectCards(objects);
        }

        if (currentPage == 3) {
            renderZones();
        }

        if (currentPage == 2) {

            updateObjectSpinner(objects);
            refreshMapScreen();
        }
    }

    private void invalidateCards() {

        objectSignature = "";
        zoneSignature = "";
        spinnerSignature = "";
    }

    private String sensitivityName(int threshold) {

        if (threshold >= -68) {
            return "Strict";
        }

        if (threshold >= -80) {
            return "Balanced";
        }

        return "Relaxed";
    }

    private int statusColor(String status) {

        if ("SAFE".equals(status)) {
            return GREEN;
        }

        if ("LOST".equals(status) ||
                "OUT OF SAFE RANGE".equals(status)) {
            return RED;
        }

        if ("WEAK SIGNAL".equals(status) ||
                "LOSS UNCONFIRMED".equals(status)) {
            return YELLOW;
        }

        return MUTED;
    }

    private String signalDescription(double rssi) {

        if (!Double.isFinite(rssi)) {
            return "Signal unavailable";
        }

        if (rssi >= -55) {
            return "Strong signal";
        }

        if (rssi >= -70) {
            return "Moderate signal";
        }

        return "Weak signal";
    }

    // ==========================================
    // OBJECT CARDS
    // ==========================================

    private void renderObjectCards(
            List<StorageManager.TrackedObject> objects
    ) {

        StringBuilder signature = new StringBuilder();

        signature.append(service.isTracking());

        for (StorageManager.TrackedObject object : objects) {

            signature.append(object.mac)
                    .append(object.name)
                    .append(object.status)
                    .append(signalDescription(object.lastRssi))
                    .append(object.lastGateway);
        }

        String key = signature.toString();

        if (key.equals(objectSignature)) return;

        objectSignature = key;

        homeObjectsContainer.removeAllViews();
        objectsContainer.removeAllViews();

        if (objects.isEmpty()) {

            addText(
                    homeObjectsContainer,
                    "No objects registered yet",
                    15, MUTED, false
            );

            addText(
                    objectsContainer,
                    "Add your first Bluetooth tag to get started.",
                    15, MUTED, false
            );

            return;
        }

        for (int i = 0; i < objects.size(); i++) {

            StorageManager.TrackedObject object =
                    objects.get(i);

            if (i < 4) {

                homeObjectsContainer.addView(
                        createObjectCard(object, false)
                );
            }

            objectsContainer.addView(
                    createObjectCard(object, true)
            );
        }
    }

    private LinearLayout createObjectCard(
            StorageManager.TrackedObject object,
            boolean detailed
    ) {

        LinearLayout card = makeCard();

        String status = service.isTracking()
                ? object.status : "STOPPED";

        LinearLayout row = new LinearLayout(this);

        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView icon = makeText(
                objectIcon(object.name),
                30, BLUE, false
        );

        row.addView(
                icon,
                new LinearLayout.LayoutParams(
                        dp(52), -2
                )
        );

        LinearLayout details = new LinearLayout(this);

        details.setOrientation(LinearLayout.VERTICAL);

        row.addView(
                details,
                new LinearLayout.LayoutParams(
                        0, -2, 1
                )
        );

        addText(details, object.name, 18, WHITE, true);

        String signal =
                ("SAFE".equals(status) ||
                        "WEAK SIGNAL".equals(status) ||
                        "OUT OF SAFE RANGE".equals(status))
                        ? signalDescription(object.lastRssi)
                        : "Last recorded information";

        addText(details, signal, 12, MUTED, false);

        TextView state = makeText(
                MapHelper.readableStatus(status),
                13,
                statusColor(status),
                true
        );

        state.setMaxWidth(dp(105));
        row.addView(state);

        card.addView(row);

        if (detailed) {

            addText(
                    card,
                    "Gateway: " + object.lastGateway,
                    12, MUTED, false
            );

            Button mapButton = new Button(this);

            mapButton.setText("View last seen location");
            mapButton.setAllCaps(false);
            mapButton.setTextColor(WHITE);

            mapButton.setBackgroundTintList(
                    android.content.res.ColorStateList.valueOf(
                            Color.parseColor("#2563EB")
                    )
            );

            card.addView(mapButton);

            mapButton.setOnClickListener(
                    v -> openObjectMap(object.mac)
            );
        }

        card.setOnClickListener(
                v -> showObjectDetails(object.mac)
        );

        return card;
    }

    private String objectIcon(String name) {

        String value = name.toLowerCase(Locale.ROOT);

        if (value.contains("key")) return "🔑";
        if (value.contains("wallet")) return "👛";
        if (value.contains("bag")) return "🎒";
        if (value.contains("phone")) return "📱";
        if (value.contains("bike")) return "🚲";

        return "📦";
    }

    private void showObjectDetails(String mac) {

        if (service == null) return;

        StorageManager.TrackedObject object =
                service.getStorageManager().getObject(mac);

        if (object == null) return;

        String rssi = Double.isFinite(object.lastRssi)
                ? String.format(
                Locale.US,
                "%.1f dBm",
                object.lastRssi
        )
                : "Unavailable";

        String message =
                "Status: " +
                        MapHelper.readableStatus(
                                service.isTracking()
                                        ? object.status : "STOPPED"
                        ) +
                        "\n\nSignal: " + rssi +
                        "\n\nLast detected: " +
                        formatTime(object.lastSeenTime) +
                        "\n\nGateway: " + object.lastGateway +
                        "\n\nDevice MAC: " + object.mac;

        String[] actions = {
                "View last seen location",
                "Rename object",
                "Remove object"
        };

        new AlertDialog.Builder(this)
                .setTitle(object.name)
                .setMessage(message)
                .setPositiveButton("Actions", (d, w) -> {

                    new AlertDialog.Builder(this)
                            .setTitle(object.name)
                            .setItems(actions, (dialog, index) -> {

                                if (index == 0) {
                                    openObjectMap(mac);
                                } else if (index == 1) {
                                    renameObject(object);
                                } else {
                                    removeObject(object);
                                }
                            })
                            .show();
                })
                .setNegativeButton("Close", null)
                .show();
    }

    // ==========================================
    // REGISTER OBJECT
    // ==========================================

    private void showAddObject() {

        if (service == null) return;

        if (!service.isTracking() ||
                !service.getBleManager().isScanning()) {

            new AlertDialog.Builder(this)
                    .setTitle("Bluetooth discovery")
                    .setMessage(
                            "Start protection in Phone or Smart mode " +
                                    "to discover nearby Bluetooth tags."
                    )
                    .setPositiveButton(
                            "Manual entry",
                            (d, w) -> manualObject()
                    )
                    .setNegativeButton("Close", null)
                    .show();

            return;
        }

        List<BleManager.BleDevice> discovered =
                service.getBleManager().getDevices();

        List<BleManager.BleDevice> available =
                new ArrayList<>();

        List<String> labels = new ArrayList<>();

        for (BleManager.BleDevice device : discovered) {

            if (service.getStorageManager()
                    .getObject(device.mac) != null) {

                continue;
            }

            available.add(device);

            labels.add(
                    device.name + "\n" +
                            device.mac + "  •  " +
                            device.rawRssi + " dBm"
            );
        }

        if (available.isEmpty()) {

            new AlertDialog.Builder(this)
                    .setTitle("No new tags found")
                    .setMessage(
                            "Power on your BT05 tag, wait a few " +
                                    "seconds and try again."
                    )
                    .setPositiveButton(
                            "Refresh",
                            (d, w) -> showAddObject()
                    )
                    .setNeutralButton(
                            "Manual entry",
                            (d, w) -> manualObject()
                    )
                    .setNegativeButton("Cancel", null)
                    .show();

            return;
        }

        new AlertDialog.Builder(this)
                .setTitle("Select Bluetooth tag")
                .setItems(
                        labels.toArray(new String[0]),
                        (d, position) -> {

                            BleManager.BleDevice device =
                                    available.get(position);

                            showObjectNameDialog(
                                    device.mac,
                                    device.name
                            );
                        }
                )
                .setNeutralButton(
                        "Manual entry",
                        (d, w) -> manualObject()
                )
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void manualObject() {

        EditText input = new EditText(this);

        input.setSingleLine(true);
        input.setHint("B4:10:7B:34:C3:64");

        new AlertDialog.Builder(this)
                .setTitle("Enter device MAC")
                .setView(input)
                .setPositiveButton("Next", (d, w) -> {

                    String mac = input.getText()
                            .toString()
                            .trim()
                            .toUpperCase(Locale.ROOT);

                    if (!BluetoothAdapter
                            .checkBluetoothAddress(mac)) {

                        toast("Invalid MAC address");
                        return;
                    }

                    showObjectNameDialog(mac, "Wallet");
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showObjectNameDialog(
            String mac,
            String defaultName
    ) {

        EditText input = new EditText(this);

        input.setSingleLine(true);
        input.setText(defaultName);
        input.selectAll();

        new AlertDialog.Builder(this)
                .setTitle("Name your object")
                .setView(input)
                .setPositiveButton("Add object", (d, w) -> {

                    if (service == null) return;

                    String name =
                            input.getText().toString().trim();

                    if (name.isEmpty()) {

                        toast("Enter an object name");
                        return;
                    }

                    service.addObject(name, mac);

                    invalidateCards();
                    refreshDashboard();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void renameObject(
            StorageManager.TrackedObject object
    ) {

        EditText input = new EditText(this);

        input.setText(object.name);
        input.selectAll();

        new AlertDialog.Builder(this)
                .setTitle("Rename object")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {

                    String name =
                            input.getText().toString().trim();

                    if (service != null && !name.isEmpty()) {

                        service.renameObject(
                                object.mac, name
                        );

                        invalidateCards();
                        refreshDashboard();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void removeObject(
            StorageManager.TrackedObject object
    ) {

        new AlertDialog.Builder(this)
                .setTitle("Remove " + object.name + "?")
                .setMessage(
                        "This object will no longer be monitored."
                )
                .setPositiveButton("Remove", (d, w) -> {

                    if (service != null) {

                        service.deleteObject(object.mac);

                        invalidateCards();
                        refreshDashboard();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ==========================================
    // MAP SCREEN
    // ==========================================

    private void openObjectMap(String mac) {

        selectedMac = mac;
        spinnerSignature = "";

        showPage(2);
    }

    private void updateObjectSpinner(
            List<StorageManager.TrackedObject> objects
    ) {

        StringBuilder signature = new StringBuilder();

        for (StorageManager.TrackedObject object : objects) {

            signature.append(object.mac)
                    .append(object.name);
        }

        String key = signature.toString();

        if (key.equals(spinnerSignature) &&
                mapObjectSpinner.getAdapter() != null) {

            return;
        }

        spinnerSignature = key;

        spinnerMacs.clear();

        List<String> names = new ArrayList<>();

        for (StorageManager.TrackedObject object : objects) {

            names.add(object.name);
            spinnerMacs.add(object.mac);
        }

        if (names.isEmpty()) {

            names.add("No objects registered");
            spinnerMacs.add("");
        }

        ArrayAdapter<String> adapter =
                new ArrayAdapter<String>(
                        this,
                        android.R.layout.simple_spinner_item,
                        names
                ) {

                    @Override
                    public View getView(
                            int position,
                            View convertView,
                            ViewGroup parent
                    ) {

                        View view = super.getView(
                                position, convertView, parent
                        );

                        if (view instanceof TextView) {
                            ((TextView) view).setTextColor(WHITE);
                        }

                        return view;
                    }

                    @Override
                    public View getDropDownView(
                            int position,
                            View convertView,
                            ViewGroup parent
                    ) {

                        View view = super.getDropDownView(
                                position, convertView, parent
                        );

                        view.setBackgroundColor(CARD);

                        if (view instanceof TextView) {
                            ((TextView) view).setTextColor(WHITE);
                        }

                        return view;
                    }
                };

        adapter.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item
        );

        int index = spinnerMacs.indexOf(selectedMac);

        if (index < 0) index = 0;

        selectedMac = spinnerMacs.get(index);

        mapObjectSpinner.setAdapter(adapter);
        mapObjectSpinner.setSelection(index);
    }

    private Location freshLocation() {

        if (service == null) return null;

        LocationHelper helper =
                service.getLocationHelper();

        if (!helper.hasValidLocation()) {
            return null;
        }

        return helper.getCurrentLocation();
    }

    private void refreshMapScreen() {

        if (service == null || mapHelper == null) {
            return;
        }

        Location location = freshLocation();

        StorageManager.TrackedObject object =
                selectedMac.isEmpty()
                        ? null
                        : service.getStorageManager()
                        .getObject(selectedMac);

        mapHelper.updateUserLocation(location);
        mapHelper.updateObjectLocation(object);

        mapHelper.updateZones(
                service.getZoneManager().getZones()
        );

        if (object == null) {

            mapObjectStatus.setText("No object selected");
            mapDistanceText.setText("Unavailable");
            mapLastSeenText.setText("No recorded location");
            mapGatewayText.setText("Gateway: Unavailable");

            directionsButton.setEnabled(false);
            return;
        }

        String status = service.isTracking()
                ? object.status : "STOPPED";

        mapObjectStatus.setText(
                MapHelper.readableStatus(status)
        );

        mapObjectStatus.setTextColor(
                statusColor(status)
        );

        mapDistanceText.setText(
                mapHelper.getDistanceText(location, object)
        );

        mapLastSeenText.setText(
                object.hasLocation
                        ? "Location recorded: " +
                        formatTime(object.locationTime)
                        : "No recorded location yet"
        );

        mapGatewayText.setText(
                "Location gateway: " +
                        object.locationGateway
        );

        directionsButton.setEnabled(
                mapHelper.getDirectionsUrl(object) != null
        );
    }

    private void openDirections() {

        if (service == null || mapHelper == null) {
            return;
        }

        StorageManager.TrackedObject object =
                service.getStorageManager()
                        .getObject(selectedMac);

        String url = mapHelper.getDirectionsUrl(object);

        if (url == null) {

            toast("No recorded location available");
            return;
        }

        openUrl(url);
    }

    // ==========================================
    // SMART ZONES
    // ==========================================

    private void renderZones() {

        if (service == null) return;

        List<ZoneManager.Zone> zones =
                service.getZoneManager().getZones();

        Location location = freshLocation();

        ZoneManager.Zone active =
                service.getZoneManager()
                        .getCurrentZone(location);

        String activeId =
                active == null ? "" : active.id;

        StringBuilder signature =
                new StringBuilder(activeId);

        for (ZoneManager.Zone zone : zones) {

            signature.append(zone.id)
                    .append(zone.name)
                    .append(zone.radius)
                    .append(zone.threshold)
                    .append(zone.latitude)
                    .append(zone.longitude);
        }

        if (signature.toString().equals(zoneSignature)) {
            return;
        }

        zoneSignature = signature.toString();

        zonesContainer.removeAllViews();

        if (zones.isEmpty()) {

            addText(
                    zonesContainer,
                    "No saved zones. Create Home or Office.",
                    14, MUTED, false
            );
        }

        for (ZoneManager.Zone zone : zones) {

            LinearLayout card = makeCard();

            addText(
                    card,
                    zone.name +
                            (zone.id.equals(activeId)
                                    ? "  •  Active" : ""),
                    19,
                    zone.id.equals(activeId)
                            ? GREEN : WHITE,
                    true
            );

            addText(
                    card,
                    "Geographical radius: " +
                            Math.round(zone.radius) + " m",
                    14, MUTED, false
            );

            addText(
                    card,
                    "Protection: " +
                            sensitivityName(zone.threshold),
                    14, BLUE, false
            );

            addText(
                    card,
                    "Tap to edit or remove",
                    12, MUTED, false
            );

            card.setOnClickListener(v -> {

                new AlertDialog.Builder(this)
                        .setTitle(zone.name)
                        .setItems(
                                new String[] {
                                        "Edit zone",
                                        "View on Google Maps",
                                        "Delete zone"
                                },
                                (d, index) -> {

                                    if (index == 0) {
                                        showZoneDialog(zone);
                                    } else if (index == 1) {

                                        openUrl(
                                                LocationHelper.getMapsUrl(
                                                        zone.latitude,
                                                        zone.longitude
                                                )
                                        );

                                    } else {

                                        new AlertDialog.Builder(this)
                                                .setTitle("Delete zone?")
                                                .setPositiveButton(
                                                        "Delete",
                                                        (a, b) -> {

                                                            service.getZoneManager()
                                                                    .deleteZone(zone.id);

                                                            invalidateCards();
                                                            refreshDashboard();
                                                        }
                                                )
                                                .setNegativeButton(
                                                        "Cancel", null
                                                )
                                                .show();
                                    }
                                }
                        )
                        .show();
            });

            zonesContainer.addView(card);
        }

        LinearLayout outside = makeCard();

        addText(outside, "Outside", 19, WHITE, true);

        addText(
                outside,
                "Default protection outside saved zones",
                13, MUTED, false
        );

        addText(
                outside,
                sensitivityName(
                        service.getZoneManager()
                                .getOutsideThreshold()
                ),
                14, BLUE, true
        );

        outside.setOnClickListener(
                v -> editOutsideProtection()
        );

        zonesContainer.addView(outside);
    }

    private EditText field(
            LinearLayout parent,
            String label,
            String value,
            int inputType
    ) {

        TextView title = new TextView(this);
        title.setText(label);

        parent.addView(title);

        EditText input = new EditText(this);

        input.setSingleLine(true);
        input.setInputType(inputType);
        input.setText(value);

        parent.addView(input);

        return input;
    }

    private void showZoneDialog(ZoneManager.Zone zone) {

        if (service == null) return;

        LinearLayout layout = new LinearLayout(this);

        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(22), dp(10), dp(22), dp(10));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(layout);

        EditText name = field(
                layout,
                "Zone name",
                zone == null ? "Home" : zone.name,
                1
        );

        int decimalType =
                android.text.InputType.TYPE_CLASS_NUMBER |
                        android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL |
                        android.text.InputType.TYPE_NUMBER_FLAG_SIGNED;

        EditText latitude = field(
                layout,
                "Latitude",
                zone == null ? "" :
                        String.valueOf(zone.latitude),
                decimalType
        );

        EditText longitude = field(
                layout,
                "Longitude",
                zone == null ? "" :
                        String.valueOf(zone.longitude),
                decimalType
        );

        Button currentLocation = new Button(this);

        currentLocation.setText("Use my current location");
        currentLocation.setAllCaps(false);

        layout.addView(currentLocation);

        currentLocation.setOnClickListener(v -> {

            Location location = freshLocation();

            if (location == null) {

                toast(
                        "Start protection and wait for location"
                );

                return;
            }

            latitude.setText(
                    String.valueOf(location.getLatitude())
            );

            longitude.setText(
                    String.valueOf(location.getLongitude())
            );
        });

        EditText radius = field(
                layout,
                "Geographical radius in metres",
                zone == null ? "50" :
                        String.valueOf(zone.radius),
                decimalType
        );

        TextView sensitivityLabel = new TextView(this);

        sensitivityLabel.setText("Protection sensitivity");
        layout.addView(sensitivityLabel);

        Spinner sensitivity = new Spinner(this);

        String[] options = {
                "Relaxed — Home",
                "Balanced — Office",
                "Strict — Outside",
                "Custom RSSI threshold"
        };

        ArrayAdapter<String> adapter =
                new ArrayAdapter<>(
                        this,
                        android.R.layout.simple_spinner_dropdown_item,
                        options
                );

        sensitivity.setAdapter(adapter);
        layout.addView(sensitivity);

        EditText customThreshold = field(
                layout,
                "Custom threshold (dBm)",
                zone == null ? "-85" :
                        String.valueOf(zone.threshold),
                decimalType
        );

        if (zone != null) {
            sensitivity.setSelection(3);
        }

        TextView explanation = new TextView(this);

        explanation.setText(
                "Relaxed allows a weaker Bluetooth signal. " +
                        "Strict triggers alerts earlier. " +
                        "The actual distance depends on calibration."
        );

        layout.addView(explanation);

        AlertDialog dialog =
                new AlertDialog.Builder(this)
                        .setTitle(
                                zone == null
                                        ? "Create zone"
                                        : "Edit zone"
                        )
                        .setView(scroll)
                        .setPositiveButton("Save", null)
                        .setNegativeButton("Cancel", null)
                        .create();

        dialog.setOnShowListener(v -> {

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                    .setOnClickListener(button -> {

                        try {

                            String zoneName =
                                    name.getText()
                                            .toString().trim();

                            double lat = Double.parseDouble(
                                    latitude.getText().toString()
                            );

                            double lng = Double.parseDouble(
                                    longitude.getText().toString()
                            );

                            float rad = Float.parseFloat(
                                    radius.getText().toString()
                            );

                            int threshold;

                            switch (
                                    sensitivity
                                            .getSelectedItemPosition()
                            ) {

                                case 0:
                                    threshold = -85;
                                    break;

                                case 1:
                                    threshold = -75;
                                    break;

                                case 2:
                                    threshold = -65;
                                    break;

                                default:
                                    threshold = Integer.parseInt(
                                            customThreshold
                                                    .getText()
                                                    .toString()
                                    );
                            }

                            if (zoneName.isEmpty() ||
                                    !Double.isFinite(lat) ||
                                    !Double.isFinite(lng) ||
                                    !Float.isFinite(rad) ||
                                    lat < -90 || lat > 90 ||
                                    lng < -180 || lng > 180 ||
                                    rad < 10 || rad > 10000 ||
                                    threshold < -100 ||
                                    threshold > -30) {

                                toast("Check the entered zone values");
                                return;
                            }

                            if (zone == null) {

                                service.getZoneManager().addZone(
                                        zoneName, lat, lng,
                                        rad, threshold
                                );

                            } else {

                                service.getZoneManager().updateZone(
                                        zone.id, zoneName,
                                        lat, lng, rad, threshold
                                );
                            }

                            invalidateCards();
                            refreshDashboard();

                            dialog.dismiss();

                        } catch (Exception e) {

                            toast("Enter valid zone information");
                        }
                    });
        });

        dialog.show();
    }

    private void editOutsideProtection() {

        String[] choices = {
                "Relaxed (-85 dBm)",
                "Balanced (-75 dBm)",
                "Strict (-65 dBm)"
        };

        int[] thresholds = {-85, -75, -65};

        new AlertDialog.Builder(this)
                .setTitle("Outside protection")
                .setItems(choices, (d, index) -> {

                    if (service != null) {

                        service.getZoneManager()
                                .setOutsideThreshold(
                                        thresholds[index]
                                );

                        invalidateCards();
                        refreshDashboard();
                    }
                })
                .show();
    }

    // ==========================================
    // GATEWAY SETTINGS
    // ==========================================

    private String gatewayName(String mode) {

        if ("PHONE".equals(mode)) {
            return "Smartphone";
        }

        if ("ESP32".equals(mode)) {
            return "ESP32";
        }

        return "Smart Dual Gateway";
    }

    private void refreshGatewayInformation() {

        if (service == null) return;

        GatewayManager gateway =
                service.getGatewayManager();

        gatewayText.setText(
                "Gateway: " +
                        gatewayName(gateway.getGatewayMode())
        );

        networkText.setText(
                "Network: " + gateway.getNetworkMode() +
                        "\nESP32: " + gateway.getConnectionStatus()
        );

        Location location = freshLocation();

        if (location == null) {

            locationText.setText(
                    "Current location unavailable"
            );

        } else {

            locationText.setText(
                    service.getLocationHelper()
                            .getLocationSource() +
                            "\nAccuracy: " +
                            Math.round(location.getAccuracy()) + " m"
            );
        }
    }

    private void showGatewayDialog() {

        if (service == null) return;

        String[] labels = {
                "Smartphone Gateway",
                "ESP32 Gateway",
                "Smart Dual Gateway"
        };

        String[] modes = {
                "PHONE", "ESP32", "DUAL"
        };

        String mode =
                service.getGatewayManager().getGatewayMode();

        int selected = Arrays.asList(modes).indexOf(mode);

        new AlertDialog.Builder(this)
                .setTitle("Select gateway")
                .setSingleChoiceItems(
                        labels, selected,
                        (d, index) -> {

                            service.setGatewayMode(modes[index]);

                            invalidateCards();
                            refreshDashboard();

                            d.dismiss();
                        }
                )
                .setNeutralButton(
                        "ESP32 address",
                        (d, w) -> editGatewayAddress()
                )
                .setNegativeButton("Import ESP32 data", (d,w) -> importGatewayData())
                .show();
    }

    private void importGatewayData() {
        if (service == null) return;
        final String snapshot = service.getGatewayManager().getZoneSnapshot();
        if (snapshot == null) { toast("Connect to ESP32 and wait for status first"); return; }
        new AlertDialog.Builder(this).setTitle("Import gateway configuration")
            .setMessage("Replace phone zones and outside threshold with ESP32 settings? The gateway tag will be added or renamed. Other phone objects remain unchanged.")
            .setPositiveButton("Import", (d,w) -> {
                if (service == null) return;
                try {
                    service.getZoneManager().importGatewayZones(snapshot);
                    org.json.JSONArray a = new org.json.JSONObject(snapshot).getJSONArray("objects");
                    for(int i=0;i<a.length();i++) {
                        org.json.JSONObject o=a.getJSONObject(i);
                        String mac=o.getString("mac"), name=o.getString("name");
                        if (!service.getStorageManager().addObject(name,mac))
                            service.getStorageManager().renameObject(mac,name);
                    }
                    invalidateCards(); refreshDashboard(); toast("Gateway data imported");
                } catch(Exception e) { toast("Import failed: "+e.getMessage()); }
            }).setNegativeButton("Cancel",null).show();
    }

    private void editGatewayAddress() {

        if (service == null) return;

        EditText input = new EditText(this);

        input.setSingleLine(true);

        input.setText(
                service.getGatewayManager().getGatewayUrl()
        );

        new AlertDialog.Builder(this)
                .setTitle("ESP32 gateway address")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {

                    try {

                        service.getGatewayManager()
                                .setGatewayUrl(
                                        input.getText()
                                                .toString().trim()
                                );

                        toast("Gateway address updated");

                    } catch (Exception e) {
                        toast("Invalid gateway address");
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void requestWifiPermission() {

        String permission =
                Build.VERSION.SDK_INT >= 33
                        ? Manifest.permission.NEARBY_WIFI_DEVICES
                        : Manifest.permission.ACCESS_FINE_LOCATION;

        if (!hasPermission(permission)) {

            requestPermissions(
                    new String[] {permission},
                    WIFI_PERMISSION
            );

        } else {
            showEspConnectionDialog();
        }
    }

    private void showEspConnectionDialog() {

        if (service == null) return;

        LinearLayout layout = new LinearLayout(this);

        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(22), dp(10), dp(22), dp(10));

        EditText ssid = field(
                layout,
                "ESP32 Wi-Fi name",
                "SmartTracker_Gateway",
                1
        );

        EditText password = field(
                layout,
                "Wi-Fi password",
                "12345678",
                android.text.InputType.TYPE_CLASS_TEXT |
                        android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        );

        new AlertDialog.Builder(this)
                .setTitle("Connect to ESP32 hotspot")
                .setView(layout)
                .setPositiveButton("Connect", (d, w) -> {

                    if ("PHONE".equals(
                            service.getGatewayManager()
                                    .getGatewayMode()
                    )) {

                        service.setGatewayMode("DUAL");
                    }

                    service.getGatewayManager()
                            .setGatewayUrl("http://192.168.4.1");

                    service.connectToESP32(
                            ssid.getText().toString(),
                            password.getText().toString()
                    );

                    toast("Requesting ESP32 connection");
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ==========================================
    // ALERT PREFERENCES
    // ==========================================

    private void showAlertSettings() {

        if (service == null) return;

        AlertManager alerts =
                service.getAlertManager();

        String[] options = {
                "Alarm sound",
                "Vibration",
                "Notifications",
                "Mute alerts temporarily"
        };

        boolean[] checked = {
                alerts.isSoundEnabled(),
                alerts.isVibrationEnabled(),
                alerts.isNotificationEnabled(),
                alerts.isMuted()
        };

        new AlertDialog.Builder(this)
                .setTitle("Alert preferences")
                .setMultiChoiceItems(
                        options,
                        checked,
                        (d, index, value) -> {

                            switch (index) {

                                case 0:
                                    alerts.setSoundEnabled(value);
                                    break;

                                case 1:
                                    alerts.setVibrationEnabled(value);
                                    break;

                                case 2:
                                    alerts.setNotificationEnabled(value);
                                    break;

                                case 3:
                                    alerts.setMuted(value);
                                    break;
                            }
                        }
                )
                .setNeutralButton(
                        "Test alert",
                        (d, w) -> alerts.testAlert()
                )
                .setPositiveButton("Done", null)
                .show();
    }

    // ==========================================
    // TRACKING HISTORY
    // ==========================================

    private void showHistory() {

        if (service == null) return;

        List<StorageManager.HistoryEvent> events =
                new ArrayList<>(
                        service.getStorageManager().getHistory()
                );

        events.sort(
                (a, b) -> Long.compare(
                        b.timestamp, a.timestamp
                )
        );

        if (events.isEmpty()) {

            new AlertDialog.Builder(this)
                    .setTitle("Tracking history")
                    .setMessage("No tracking events recorded yet.")
                    .setPositiveButton("Close", null)
                    .show();

            return;
        }

        List<String> labels = new ArrayList<>();

        for (StorageManager.HistoryEvent event : events) {

            labels.add(
                    event.objectName + " • " +
                            MapHelper.readableStatus(event.status) +
                            "\n" + formatTime(event.timestamp) +
                            "\nGateway: " + event.gateway
            );
        }

        new AlertDialog.Builder(this)
                .setTitle("Tracking history")
                .setItems(
                        labels.toArray(new String[0]),
                        (d, index) -> {

                            StorageManager.HistoryEvent event =
                                    events.get(index);

                            if (event.hasLocation) {

                                openUrl(
                                        LocationHelper.getMapsUrl(
                                                event.latitude,
                                                event.longitude
                                        )
                                );

                            } else {
                                toast("No location for this event");
                            }
                        }
                )
                .setNeutralButton("Clear", (d, w) -> {

                    new AlertDialog.Builder(this)
                            .setTitle("Clear tracking history?")
                            .setPositiveButton("Clear", (a, b) -> {

                                if (service != null) {

                                    service.getStorageManager()
                                            .clearHistory();
                                }
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                })
                .setPositiveButton("Close", null)
                .show();
    }

    // ==========================================
    // ADVANCED DIAGNOSTICS
    // ==========================================

    private void showAdvanced() {

        if (service == null) return;

        StringBuilder text = new StringBuilder();

        text.append("Active RSSI threshold: ")
                .append(service.getActiveThreshold())
                .append(" dBm\n\n");

        text.append("BLE scanner: ")
                .append(
                        service.getBleManager().isScanning()
                                ? "Running" : "Stopped"
                )
                .append("\n\n");

        text.append("ESP32 address: ")
                .append(
                        service.getGatewayManager()
                                .getGatewayUrl()
                )
                .append("\n\n");

        Location location = freshLocation();

        if (location != null) {

            text.append("Latitude: ")
                    .append(location.getLatitude())
                    .append("\n");

            text.append("Longitude: ")
                    .append(location.getLongitude())
                    .append("\n\n");
        }

        for (StorageManager.TrackedObject object :
                service.getStorageManager().getObjects()) {

            text.append(object.name)
                    .append("\n")
                    .append(object.mac)
                    .append("\nRSSI: ")
                    .append(
                            Double.isFinite(object.lastRssi)
                                    ? String.format(
                                    Locale.US,
                                    "%.1f dBm",
                                    object.lastRssi
                            )
                                    : "Unavailable"
                    )
                    .append("\n\n");
        }

        new AlertDialog.Builder(this)
                .setTitle("Advanced diagnostics")
                .setMessage(text.toString())
                .setPositiveButton("Close", null)
                .show();
    }

    // ==========================================
    // UTILITIES
    // ==========================================

    private String formatTime(long timestamp) {

        if (timestamp <= 0) {
            return "Unavailable";
        }

        return new SimpleDateFormat(
                "dd MMM, hh:mm a",
                Locale.getDefault()
        ).format(new Date(timestamp));
    }

    private void openUrl(String url) {

        try {

            startActivity(
                    new Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse(url)
                    )
            );

        } catch (Exception e) {

            toast("No application available to open map");
        }
    }

    private void toast(String message) {

        Toast.makeText(
                this,
                message,
                Toast.LENGTH_SHORT
        ).show();
    }
}

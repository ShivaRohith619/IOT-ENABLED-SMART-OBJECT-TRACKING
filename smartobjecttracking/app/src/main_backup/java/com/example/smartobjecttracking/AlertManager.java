package com.example.smartobjecttracking;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;

import java.util.HashMap;
import java.util.Map;

public class AlertManager {

    private static final String CHANNEL_ID =
            "smarttracker_alerts";

    private final Context context;
    private final NotificationManager notificationManager;
    private final SharedPreferences preferences;
    private final Vibrator vibrator;

    private final Handler handler =
            new Handler(Looper.getMainLooper());

    private final Map<String, String> previousStatus =
            new HashMap<>();

    private Ringtone ringtone;

    private boolean soundEnabled;
    private boolean vibrationEnabled;
    private boolean notificationEnabled;
    private boolean muted = false;

    public AlertManager(Context context) {

        this.context = context.getApplicationContext();

        notificationManager = (NotificationManager)
                context.getSystemService(
                        Context.NOTIFICATION_SERVICE);

        vibrator = (Vibrator)
                context.getSystemService(
                        Context.VIBRATOR_SERVICE);

        preferences = context.getSharedPreferences(
                "SmartTrackerAlerts",
                Context.MODE_PRIVATE
        );

        soundEnabled = preferences.getBoolean(
                "sound", true);

        vibrationEnabled = preferences.getBoolean(
                "vibration", true);

        notificationEnabled = preferences.getBoolean(
                "notification", true);

        createNotificationChannel();
    }

    // Create notification channel

    private void createNotificationChannel() {

        if (Build.VERSION.SDK_INT >= 26 &&
                notificationManager != null) {

            NotificationChannel channel =
                    new NotificationChannel(
                            CHANNEL_ID,
                            "Object Tracking Alerts",
                            NotificationManager.IMPORTANCE_HIGH
                    );

            channel.setDescription(
                    "Lost object and safe range alerts");

            // Sound and vibration are managed separately
            channel.setSound(null, null);
            channel.enableVibration(false);

            notificationManager.createNotificationChannel(
                    channel);
        }
    }

    // Process object status changes

    public synchronized void processStatus(
            String mac,
            String objectName,
            String status) {

        if (mac == null || status == null) return;

        String previous = previousStatus.get(mac);

        if (status.equals(previous)) {
            return;
        }

        previousStatus.put(mac, status);

        switch (status) {

            case "OUT OF SAFE RANGE":

                triggerAlert(
                        mac,
                        "Object out of safe range",
                        objectName +
                                " has moved beyond the safe range."
                );

                break;

            case "LOST":

                triggerAlert(
                        mac,
                        "Object lost",
                        objectName +
                                " is no longer being detected."
                );

                break;

            case "SAFE":

                if ("LOST".equals(previous) ||
                        "OUT OF SAFE RANGE".equals(previous)) {

                    sendNotification(
                            mac,
                            "Object recovered",
                            objectName +
                                    " is back within safe range."
                    );

                    if (!hasActiveAlert()) {
                        stopAlarm();
                    }
                }

                break;
        }
    }

    private boolean hasActiveAlert() {

        for (String status : previousStatus.values()) {

            if ("LOST".equals(status) ||
                    "OUT OF SAFE RANGE".equals(status)) {
                return true;
            }
        }

        return false;
    }

    // Trigger all enabled alert methods

    private void triggerAlert(
            String mac,
            String title,
            String message) {

        sendNotification(mac, title, message);

        if (muted) return;

        if (soundEnabled) {
            playAlarm();
        }

        if (vibrationEnabled) {
            vibrate();
        }
    }

    // Notification alert

    public void sendNotification(
            String mac,
            String title,
            String message) {

        if (!notificationEnabled ||
                notificationManager == null) {
            return;
        }

        if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(
                        Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {

            return;
        }

        Intent intent = new Intent(
                context,
                MainActivity.class
        );

        intent.setFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TOP |
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
        );

        PendingIntent pendingIntent =
                PendingIntent.getActivity(
                        context,
                        mac.hashCode(),
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT |
                                PendingIntent.FLAG_IMMUTABLE
                );

        Notification.Builder builder;

        if (Build.VERSION.SDK_INT >= 26) {

            builder = new Notification.Builder(
                    context,
                    CHANNEL_ID
            );

        } else {

            builder = new Notification.Builder(context);

            builder.setPriority(
                    Notification.PRIORITY_HIGH);
        }

        builder.setSmallIcon(
                        android.R.drawable.ic_dialog_alert)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(
                        new Notification.BigTextStyle()
                                .bigText(message))
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true);

        try {

            notificationManager.notify(
                    mac.hashCode(),
                    builder.build()
            );

        } catch (SecurityException ignored) {
        }
    }

    // Audible alarm

    private final Runnable stopSoundTask = () -> {

        if (ringtone != null) {

            try {
                ringtone.stop();
            } catch (Exception ignored) {
            }
        }
    };

    private void playAlarm() {

        try {

            handler.removeCallbacks(stopSoundTask);

            if (ringtone != null) {
                ringtone.stop();
            }

            Uri soundUri =
                    RingtoneManager.getDefaultUri(
                            RingtoneManager.TYPE_ALARM);

            if (soundUri == null) {

                soundUri =
                        RingtoneManager.getDefaultUri(
                                RingtoneManager.TYPE_NOTIFICATION);
            }

            if (soundUri == null) return;

            ringtone = RingtoneManager.getRingtone(
                    context,
                    soundUri
            );

            if (ringtone == null) return;

            ringtone.setAudioAttributes(
                    new AudioAttributes.Builder()
                            .setUsage(
                                    AudioAttributes.USAGE_ALARM)
                            .setContentType(
                                    AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
            );

            if (Build.VERSION.SDK_INT >= 28) {
                ringtone.setLooping(true);
            }

            ringtone.play();

            // Stop sound after 8 seconds
            handler.postDelayed(
                    stopSoundTask,
                    8000
            );

        } catch (Exception e) {

            android.util.Log.e(
                    "AlertManager",
                    "Unable to play alarm",
                    e
            );
        }
    }

    // Vibration pattern

    private void vibrate() {

        if (vibrator == null ||
                !vibrator.hasVibrator()) {
            return;
        }

        long[] pattern = {
                0,
                500,
                250,
                500,
                250,
                1000
        };

        try {

            if (Build.VERSION.SDK_INT >= 26) {

                vibrator.vibrate(
                        VibrationEffect.createWaveform(
                                pattern, -1)
                );

            } else {

                vibrator.vibrate(pattern, -1);
            }

        } catch (Exception ignored) {
        }
    }

    // Stop active sound and vibration

    public void stopAlarm() {

        handler.removeCallbacks(stopSoundTask);

        if (ringtone != null) {

            try {
                ringtone.stop();
            } catch (Exception ignored) {
            }
        }

        if (vibrator != null) {

            try {
                vibrator.cancel();
            } catch (Exception ignored) {
            }
        }
    }

    // Mute or unmute alerts

    public void setMuted(boolean muted) {

        this.muted = muted;

        if (muted) {
            stopAlarm();
        }
    }

    public boolean isMuted() {
        return muted;
    }

    // User-configurable alert settings

    public void setSoundEnabled(boolean enabled) {

        soundEnabled = enabled;

        preferences.edit()
                .putBoolean("sound", enabled)
                .apply();

        if (!enabled) {

            handler.removeCallbacks(stopSoundTask);
            stopSoundTask.run();
        }
    }

    public void setVibrationEnabled(boolean enabled) {

        vibrationEnabled = enabled;

        preferences.edit()
                .putBoolean("vibration", enabled)
                .apply();

        if (!enabled && vibrator != null) {
            vibrator.cancel();
        }
    }

    public void setNotificationEnabled(boolean enabled) {

        notificationEnabled = enabled;

        preferences.edit()
                .putBoolean("notification", enabled)
                .apply();
    }

    public boolean isSoundEnabled() {
        return soundEnabled;
    }

    public boolean isVibrationEnabled() {
        return vibrationEnabled;
    }

    public boolean isNotificationEnabled() {
        return notificationEnabled;
    }

    // Test all enabled alert methods

    public void testAlert() {

        triggerAlert(
                "TEST",
                "SmartTracker test",
                "Your alert system is working."
        );
    }

    // Remove an object from alert monitoring

    public synchronized void removeObject(String mac) {

        previousStatus.remove(mac);

        if (notificationManager != null) {
            notificationManager.cancel(mac.hashCode());
        }

        if (!hasActiveAlert()) {
            stopAlarm();
        }
    }

    public synchronized void resetAlerts() {

        previousStatus.clear();
        stopAlarm();
    }

    public void release() {

        resetAlerts();
        handler.removeCallbacksAndMessages(null);
    }
}


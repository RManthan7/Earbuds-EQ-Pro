package com.neogamerz.eq;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.media.audiofx.Virtualizer;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import androidx.core.app.NotificationCompat;
import java.lang.reflect.Method;
import java.util.Set;

public class AudioService extends Service {
    public static final String CHANNEL_ID = "EarbudsEQChannel";
    private static final String PREFS_NAME = "EarbudsEQPrefs";

    public static Equalizer equalizer;
    public static BassBoost bassBoost;
    public static LoudnessEnhancer loudnessEnhancer;
    public static Virtualizer virtualizer;
    public static boolean isEnabled = true;

    public static float leftBalance = 1.0f;
    public static float rightBalance = 1.0f;
    public static String channelMode = "stereo";

    public static String currentPresetName = "Heavy Bass";
    public static int[] bandLevelsMb = new int[] { 600, 400, 0, 200, 300 };
    public static int bassStrength = 650;
    public static int loudnessGainMb = 1000;
    public static int virtualizerStrength = 500;
    public static int boostPercent = 125;

    private static Context appContext;
    private static AudioService instance;
    private final StereoMixerPlayer mixerPlayer = new StereoMixerPlayer();

    private final BroadcastReceiver audioRouteReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)
                    || BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)
                    || "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED".equals(action)
                    || Intent.ACTION_HEADSET_PLUG.equals(action)
                    || AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(action)) {
                applyPresetForCurrentDevice();
                updateNotification();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        appContext = getApplicationContext();
        createNotificationChannel();
        initAudioEffects();
        loadAudioPreferences();
        applyPresetForCurrentDevice();

        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        filter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        filter.addAction("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED");
        filter.addAction(Intent.ACTION_HEADSET_PLUG);
        filter.addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(audioRouteReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(audioRouteReceiver, filter);
        }

        startForeground(101, buildNotification());
    }

    private void loadAudioPreferences() {
        try {
            if (appContext == null) return;
            SharedPreferences sp = appContext.getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            leftBalance = sp.getFloat("left_balance", 1.0f);
            rightBalance = sp.getFloat("right_balance", 1.0f);
            channelMode = sanitizeMode(sp.getString("channel_mode", "stereo"));
        } catch (Exception ignored) {
        }
    }

    private static String sanitizeMode(String mode) {
        if (mode == null) return "stereo";
        String clean = mode.trim().toLowerCase();
        if ("mono".equals(clean) || "reverse".equals(clean) || "stereo".equals(clean)) {
            return clean;
        }
        return "stereo";
    }

    public static String getActiveDeviceKey() {
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter != null && adapter.isEnabled()) {
                Set<BluetoothDevice> devices = adapter.getBondedDevices();
                for (BluetoothDevice device : devices) {
                    Method isConnectedMethod = BluetoothDevice.class.getMethod("isConnected");
                    boolean connected = (boolean) isConnectedMethod.invoke(device);
                    if (connected) {
                        String addr = device.getAddress();
                        if (addr != null && !addr.isEmpty()) {
                            return "bt_" + addr;
                        }
                        String name = device.getName();
                        return "bt_" + (name != null ? name : "earbuds");
                    }
                }
            }
        } catch (SecurityException ignored) {
            return "bt_generic";
        } catch (Exception ignored) {
        }

        try {
            if (appContext != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                AudioManager am = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    AudioDeviceInfo[] outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
                    for (AudioDeviceInfo info : outputs) {
                        int type = info.getType();
                        if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET
                                || type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                                || type == AudioDeviceInfo.TYPE_USB_HEADSET) {
                            return "wired_headset";
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "phone_speaker";
    }

    public static void savePresetForCurrentDevice(
            String presetName,
            int b0, int b1, int b2, int b3, int b4,
            int bass, int loudness, int surround, int boostPct
    ) {
        currentPresetName = (presetName != null && !presetName.isEmpty()) ? presetName : "Custom";
        bandLevelsMb = new int[] { b0, b1, b2, b3, b4 };
        bassStrength = clamp(bass, 0, 1000);
        loudnessGainMb = loudness;
        virtualizerStrength = clamp(surround, 0, 1000);
        boostPercent = clamp(boostPct, 100, 175);

        applyEffectsNow();

        if (appContext == null) return;
        String key = getActiveDeviceKey();
        SharedPreferences.Editor ed = appContext.getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit();
        ed.putString("dev_" + key + "_preset", currentPresetName);
        ed.putString("dev_" + key + "_bands", b0 + "," + b1 + "," + b2 + "," + b3 + "," + b4);
        ed.putInt("dev_" + key + "_bass", bassStrength);
        ed.putInt("dev_" + key + "_loudness", loudnessGainMb);
        ed.putInt("dev_" + key + "_surround", virtualizerStrength);
        ed.putInt("dev_" + key + "_boost", boostPercent);
        ed.putFloat("dev_" + key + "_left", leftBalance);
        ed.putFloat("dev_" + key + "_right", rightBalance);
        ed.putString("dev_" + key + "_mode", channelMode);
        ed.apply();
    }

    public static void applyPresetForDevice(String key) {
        if (appContext == null || key == null) return;
        SharedPreferences sp = appContext.getSharedPreferences(PREFS_NAME, MODE_PRIVATE);

        String savedPreset = sp.getString("dev_" + key + "_preset", null);
        if (savedPreset == null) {
            currentPresetName = "Heavy Bass";
            bandLevelsMb = new int[] { 600, 400, 0, 200, 300 };
            bassStrength = 650;
            loudnessGainMb = 1000;
            virtualizerStrength = 500;
            boostPercent = 125;
        } else {
            currentPresetName = savedPreset;
            String bandsRaw = sp.getString("dev_" + key + "_bands", "600,400,0,200,300");
            String[] parts = bandsRaw.split(",");
            for (int i = 0; i < 5 && i < parts.length; i++) {
                try {
                    bandLevelsMb[i] = Integer.parseInt(parts[i].trim());
                } catch (Exception ignored) {
                }
            }
            bassStrength = sp.getInt("dev_" + key + "_bass", 650);
            loudnessGainMb = sp.getInt("dev_" + key + "_loudness", 1000);
            virtualizerStrength = sp.getInt("dev_" + key + "_surround", 500);
            boostPercent = sp.getInt("dev_" + key + "_boost", 125);
            leftBalance = sp.getFloat("dev_" + key + "_left", leftBalance);
            rightBalance = sp.getFloat("dev_" + key + "_right", rightBalance);
            channelMode = sanitizeMode(sp.getString("dev_" + key + "_mode", channelMode));
        }

        applyEffectsNow();
    }

    public static void applyPresetForCurrentDevice() {
        applyPresetForDevice(getActiveDeviceKey());
    }

    public static String getDeviceStateJson() {
        String key = getActiveDeviceKey();
        String bands = bandLevelsMb[0] + "," + bandLevelsMb[1] + "," + bandLevelsMb[2]
                + "," + bandLevelsMb[3] + "," + bandLevelsMb[4];
        return "{\"key\":\"" + escapeJson(key) + "\""
                + ",\"preset\":\"" + escapeJson(currentPresetName) + "\""
                + ",\"bands\":[" + bands + "]"
                + ",\"bass\":" + bassStrength
                + ",\"loudness\":" + loudnessGainMb
                + ",\"surround\":" + virtualizerStrength
                + ",\"boost\":" + boostPercent
                + ",\"left\":" + leftBalance
                + ",\"right\":" + rightBalance
                + ",\"mode\":\"" + escapeJson(channelMode) + "\"}";
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static void applyEffectsNow() {
        try {
            if (equalizer != null) {
                short numBands = equalizer.getNumberOfBands();
                for (short i = 0; i < numBands && i < 5; i++) {
                    equalizer.setBandLevel(i, (short) bandLevelsMb[i]);
                }
            }
            if (bassBoost != null && bassBoost.getStrengthSupported()) {
                bassBoost.setStrength((short) clamp(bassStrength, 0, 1000));
            }
            if (loudnessEnhancer != null) {
                loudnessEnhancer.setTargetGain(loudnessGainMb);
            }
            if (virtualizer != null && virtualizer.getStrengthSupported()) {
                virtualizer.setStrength((short) clamp(virtualizerStrength, 0, 1000));
            }
        } catch (Exception ignored) {
        }
    }

    public static void setBalance(float left, float right) {
        leftBalance = Math.max(0f, Math.min(1f, left));
        rightBalance = Math.max(0f, Math.min(1f, right));
        try {
            if (appContext != null) {
                String key = getActiveDeviceKey();
                appContext.getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                        .edit()
                        .putFloat("left_balance", leftBalance)
                        .putFloat("right_balance", rightBalance)
                        .putFloat("dev_" + key + "_left", leftBalance)
                        .putFloat("dev_" + key + "_right", rightBalance)
                        .apply();
            }
        } catch (Exception ignored) {
        }
    }

    public static void setChannelMode(String mode) {
        channelMode = sanitizeMode(mode);
        try {
            if (appContext != null) {
                String key = getActiveDeviceKey();
                appContext.getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                        .edit()
                        .putString("channel_mode", channelMode)
                        .putString("dev_" + key + "_mode", channelMode)
                        .apply();
            }
        } catch (Exception ignored) {
        }
    }

    public static void playMixedAudio(Uri uri) {
        if (instance != null && appContext != null && uri != null) {
            instance.mixerPlayer.playUri(appContext, uri);
        }
    }

    public static void stopMixedAudio() {
        if (instance != null) {
            instance.mixerPlayer.stop();
        }
    }

    private void initAudioEffects() {
        try {
            equalizer = new Equalizer(100, 0);
            equalizer.setEnabled(isEnabled);

            bassBoost = new BassBoost(100, 0);
            bassBoost.setEnabled(isEnabled);

            virtualizer = new Virtualizer(100, 0);
            virtualizer.setEnabled(isEnabled);

            loudnessEnhancer = new LoudnessEnhancer(0);
            loudnessEnhancer.setEnabled(isEnabled);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "TOGGLE_EQ".equals(intent.getAction())) {
            isEnabled = !isEnabled;
            setAllEnabled(isEnabled);
            updateNotification();
        }
        return START_STICKY;
    }

    public static void setAllEnabled(boolean enable) {
        isEnabled = enable;
        try {
            if (equalizer != null) equalizer.setEnabled(enable);
            if (bassBoost != null) bassBoost.setEnabled(enable);
            if (virtualizer != null) virtualizer.setEnabled(enable);
            if (loudnessEnhancer != null) loudnessEnhancer.setEnabled(enable);
        } catch (Exception ignored) {
        }
    }

    public static String getConnectedEarbudsInfo() {
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter != null && adapter.isEnabled()) {
                Set<BluetoothDevice> devices = adapter.getBondedDevices();
                for (BluetoothDevice device : devices) {
                    Method isConnectedMethod = BluetoothDevice.class.getMethod("isConnected");
                    boolean connected = (boolean) isConnectedMethod.invoke(device);
                    if (connected) {
                        Method getBatteryMethod = BluetoothDevice.class.getMethod("getBatteryLevel");
                        int battery = (int) getBatteryMethod.invoke(device);
                        String batStr = (battery >= 0) ? (" • Battery: " + battery + "%") : "";
                        return device.getName() + batStr;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        String key = getActiveDeviceKey();
        if ("wired_headset".equals(key)) return "Wired Earphones Connected";
        return "Phone Speaker / No BT";
    }

    private Notification buildNotification() {
        String info = getConnectedEarbudsInfo();
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingOpen = PendingIntent.getActivity(this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE);

        Intent toggleIntent = new Intent(this, AudioService.class);
        toggleIntent.setAction("TOGGLE_EQ");
        PendingIntent pendingToggle = PendingIntent.getService(this, 1, toggleIntent, PendingIntent.FLAG_IMMUTABLE);

        String status = isEnabled ? "EQ Active" : "EQ Paused";
        String btnText = isEnabled ? "Turn OFF" : "Turn ON";

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(status + " | " + info)
                .setContentText("Preset: " + currentPresetName)
                .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
                .setContentIntent(pendingOpen)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_play, btnText, pendingToggle)
                .build();
    }

    private void updateNotification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(101, buildNotification());
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Earbuds Equalizer Service", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    @Override
    public void onDestroy() {
        mixerPlayer.stop();
        if (instance == this) instance = null;
        try {
            unregisterReceiver(audioRouteReceiver);
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

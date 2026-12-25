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

    private static Context appContext;
    private static AudioService instance;
    private final StereoMixerPlayer mixerPlayer = new StereoMixerPlayer();

    private final BroadcastReceiver btReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateNotification();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        appContext = getApplicationContext();
        loadAudioPreferences();
        createNotificationChannel();
        initAudioEffects();

        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        filter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        filter.addAction("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(btReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(btReceiver, filter);
        }

        startForeground(101, buildNotification());
    }

    private void loadAudioPreferences() {
        try {
            if (appContext == null)
                return;
            SharedPreferences sp = appContext.getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            leftBalance = sp.getFloat("left_balance", 1.0f);
            rightBalance = sp.getFloat("right_balance", 1.0f);
            channelMode = sanitizeMode(sp.getString("channel_mode", "stereo"));
        } catch (Exception ignored) {
        }
    }

    private static String sanitizeMode(String mode) {
        if (mode == null)
            return "stereo";
        String clean = mode.trim().toLowerCase();
        if ("mono".equals(clean) || "reverse".equals(clean) || "stereo".equals(clean)) {
            return clean;
        }
        return "stereo";
    }

    public static void setBalance(float left, float right) {
        leftBalance = Math.max(0f, Math.min(1f, left));
        rightBalance = Math.max(0f, Math.min(1f, right));
        try {
            if (appContext != null) {
                appContext.getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                        .edit()
                        .putFloat("left_balance", leftBalance)
                        .putFloat("right_balance", rightBalance)
                        .apply();
            }
        } catch (Exception ignored) {
        }
    }

    public static void setChannelMode(String mode) {
        channelMode = sanitizeMode(mode);
        try {
            if (appContext != null) {
                appContext.getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                        .edit()
                        .putString("channel_mode", channelMode)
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
            if (equalizer != null)
                equalizer.setEnabled(enable);
            if (bassBoost != null)
                bassBoost.setEnabled(enable);
            if (virtualizer != null)
                virtualizer.setEnabled(enable);
            if (loudnessEnhancer != null)
                loudnessEnhancer.setEnabled(enable);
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
        return "No Earbuds Connected";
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
                .setContentText("Tap to adjust Bass, Vocals & 3D Surround")
                .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
                .setContentIntent(pendingOpen)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_play, btnText, pendingToggle)
                .build();
    }

    private void updateNotification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null)
            manager.notify(101, buildNotification());
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Earbuds Equalizer Service", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null)
                manager.createNotificationChannel(channel);
        }
    }

    @Override
    public void onDestroy() {
        mixerPlayer.stop();
        if (instance == this) {
            instance = null;
        }
        try {
            unregisterReceiver(btReceiver);
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

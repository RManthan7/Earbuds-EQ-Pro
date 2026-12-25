package com.neogamerz.eq;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

public class MainActivity extends Activity {
    private static final int REQ_PICK_AUDIO = 42;
    private WebView webView;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        requestAppPermissions();
        startBackgroundAudioService();

        webView = new WebView(this);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);

        webView.addJavascriptInterface(new AudioBridge(), "AndroidEQ");
        webView.setWebViewClient(new WebViewClient());
        webView.loadUrl("file:///android_asset/index.html");

        setContentView(webView);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_AUDIO && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null) {
                try {
                    getContentResolver().takePersistableUriPermission(
                            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) {
                }
                AudioService.playMixedAudio(uri);
            }
        }
    }

    private void requestAppPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[] {
                        Manifest.permission.POST_NOTIFICATIONS,
                        Manifest.permission.BLUETOOTH_CONNECT
                }, 10);
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[] { Manifest.permission.BLUETOOTH_CONNECT }, 10);
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && !pm.isIgnoringBatteryOptimizations(getPackageName())) {
                Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            }
        }
    }

    private void startBackgroundAudioService() {
        Intent serviceIntent = new Intent(this, AudioService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
    }

    public class AudioBridge {
        @JavascriptInterface
        public void setBandLevel(int bandIndex, int levelMb) {
            if (bandIndex >= 0 && bandIndex < 5) {
                AudioService.bandLevelsMb[bandIndex] = levelMb;
            }
            if (AudioService.equalizer != null) {
                short bands = AudioService.equalizer.getNumberOfBands();
                if (bandIndex >= 0 && bandIndex < bands) {
                    AudioService.equalizer.setBandLevel((short) bandIndex, (short) levelMb);
                }
            }
        }

        @JavascriptInterface
        public void setBassBoost(int strength) {
            AudioService.bassStrength = Math.min(1000, Math.max(0, strength));
            if (AudioService.bassBoost != null && AudioService.bassBoost.getStrengthSupported()) {
                AudioService.bassBoost.setStrength((short) AudioService.bassStrength);
            }
        }

        @JavascriptInterface
        public void setLoudness(int gainMb) {
            AudioService.loudnessGainMb = gainMb;
            if (AudioService.loudnessEnhancer != null) {
                AudioService.loudnessEnhancer.setTargetGain(gainMb);
            }
        }

        @JavascriptInterface
        public void setVirtualizer(int strength) {
            AudioService.virtualizerStrength = Math.min(1000, Math.max(0, strength));
            if (AudioService.virtualizer != null && AudioService.virtualizer.getStrengthSupported()) {
                AudioService.virtualizer.setStrength((short) AudioService.virtualizerStrength);
            }
        }

        @JavascriptInterface
        public void toggleMaster(boolean enabled) {
            AudioService.setAllEnabled(enabled);
        }

        @JavascriptInterface
        public String getBatteryInfo() {
            return AudioService.getConnectedEarbudsInfo();
        }

        @JavascriptInterface
        public String getDeviceStateJson() {
            return AudioService.getDeviceStateJson();
        }

        @JavascriptInterface
        public void saveDevicePreset(
                String presetName,
                int b0, int b1, int b2, int b3, int b4,
                int bass, int loudness, int surround, int boostPct
        ) {
            AudioService.savePresetForCurrentDevice(
                    presetName, b0, b1, b2, b3, b4, bass, loudness, surround, boostPct);
        }

        @JavascriptInterface
        public void setBalance(float left, float right) {
            AudioService.setBalance(left, right);
        }

        @JavascriptInterface
        public void setChannelMode(String mode) {
            AudioService.setChannelMode(mode);
        }

        @JavascriptInterface
        public void pickTestAudio() {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("audio/*");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(intent, REQ_PICK_AUDIO);
        }

        @JavascriptInterface
        public void stopTestAudio() {
            AudioService.stopMixedAudio();
        }

        @JavascriptInterface
        public void openSystemAudioSettings() {
            try {
                Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } catch (Exception ignored) {
            }
        }
    }
}

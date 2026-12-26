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
            if (AudioService.equalizer != null) {
                short bands = AudioService.equalizer.getNumberOfBands();
                if (bandIndex >= 0 && bandIndex < bands) {
                    short[] range = AudioService.equalizer.getBandLevelRange();
                    int min = range != null ? range[0] : -1200;
                    int max = range != null ? range[1] : 1200;
                    int clamped = Math.min(max, Math.max(min, levelMb));
                    AudioService.equalizer.setBandLevel((short) bandIndex, (short) clamped);
                }
            }
        }

        @JavascriptInterface
        public void setBassBoost(int strength) {
            if (AudioService.bassBoost != null && AudioService.bassBoost.getStrengthSupported()) {
                // Safe cap taaki local earbuds rattle/clip na karein
                int safe = Math.min(750, Math.max(0, strength));
                AudioService.bassBoost.setStrength((short) safe);
            }
        }

        @JavascriptInterface
        public void setLoudness(int gainMb) {
            if (AudioService.loudnessEnhancer != null) {
                // Safe gain cap (~15 dB max) taaki distortion kam rahe
                int safe = Math.min(1500, Math.max(0, gainMb));
                AudioService.loudnessEnhancer.setTargetGain(safe);
            }
        }

        @JavascriptInterface
        public void setVirtualizer(int strength) {
            if (AudioService.virtualizer != null && AudioService.virtualizer.getStrengthSupported()) {
                int safe = Math.min(650, Math.max(0, strength));
                AudioService.virtualizer.setStrength((short) safe);
            }
        }

        @JavascriptInterface
        public void toggleMaster(boolean enabled) {
            AudioService.setAllEnabled(enabled);
        }

        @JavascriptInterface
        public void setBalance(float left, float right) {
            // Standard AudioEffect mein direct L/R balance nahi hota;
            // AudioService mein apna custom mixer/routing ho toh yahin hook karo.
        }

        @JavascriptInterface
        public void setChannelMode(String mode) {
            // "stereo" | "mono" | "reverse" — native routing ke liye placeholder
        }

        @JavascriptInterface
        public String getBatteryInfo() {
            return AudioService.getConnectedEarbudsInfo();
        }
    }
}

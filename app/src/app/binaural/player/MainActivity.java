package app.binaural.player;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.lang.reflect.Method;

public class MainActivity extends Activity {
    private WebView web;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(0xFF0F2E2C);
        getWindow().setNavigationBarColor(isNight() ? 0xFF0A1918 : 0xFFFFFFFF);
        web = new WebView(this);
        web.setBackgroundColor(isNight() ? 0xFF0A1918 : 0xFFFFFFFF);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.setWebViewClient(new WebViewClient());
        web.addJavascriptInterface(new Bridge(), "Native");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    private boolean isNight() {
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    @Override protected void onResume() { super.onResume(); if (web != null) web.onResume(); }
    @Override protected void onPause() { if (web != null) web.onPause(); super.onPause(); }

    @Override public void onBackPressed() {
        if (Engine.isRunning()) moveTaskToBack(true); else super.onBackPressed();
    }

    private void startPlayerService(String action) {
        Intent i = new Intent(this, PlayerService.class).setAction(action);
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                Method m = Context.class.getMethod("startForegroundService", Intent.class);
                m.invoke(this, i);
                return;
            } catch (Exception ignored) {}
        }
        startService(i);
    }

    private void askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            final String p = "android.permission.POST_NOTIFICATIONS";
            runOnUiThread(new Runnable() { public void run() {
                if (checkSelfPermission(p) != 0) requestPermissions(new String[]{p}, 7);
            } });
        }
    }

    public class Bridge {
        @JavascriptInterface public void play(String json) {
            Engine.start(json);
            askNotificationPermission();
            runOnUiThread(new Runnable() { public void run() { startPlayerService(PlayerService.ACTION_PLAY); } });
        }
        @JavascriptInterface public void update(String json) { Engine.apply(json, false); }
        @JavascriptInterface public void stop(double fade) { Engine.stop(fade); }
        @JavascriptInterface public void earTest() { Engine.earTest(); }
        @JavascriptInterface public String state() { return Engine.stateJson(); }
        @JavascriptInterface public boolean night() { return isNight(); }
    }
}

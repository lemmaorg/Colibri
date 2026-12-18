package app.binaural.player;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/** Foreground service that keeps the audio running with the screen off or the app in the background. */
public class PlayerService extends Service {
    static final String ACTION_PLAY = "app.binaural.player.PLAY";
    static final String ACTION_STOP = "app.binaural.player.STOP";
    private static final String CHANNEL = "playback";
    private static final int NOTIF_ID = 1;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wakeLock;
    private boolean foreground = false;
    private int ticks = 0;

    private final Runnable tick = new Runnable() {
        public void run() {
            if (!Engine.isRunning()) { finish(); return; }
            if (++ticks % 5 == 0) {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                nm.notify(NOTIF_ID, build());
            }
            handler.postDelayed(this, 1000);
        }
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(a)) {
            Engine.stop(Math.min(2, Math.max(0.2, Engine.fadeOut)));
            if (!foreground) goForeground();
            return START_NOT_STICKY;
        }
        goForeground();
        if (wakeLock == null) {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "binaural:playback");
            wakeLock.setReferenceCounted(false);
        }
        if (!wakeLock.isHeld()) wakeLock.acquire(6 * 60 * 60 * 1000L);
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, 1000);
        return START_NOT_STICKY;
    }

    private void goForeground() {
        ensureChannel();
        startForeground(NOTIF_ID, build());
        foreground = true;
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, 1000);
    }

    private void finish() {
        handler.removeCallbacks(tick);
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        stopForeground(true);
        foreground = false;
        stopSelf();
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(tick);
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        super.onDestroy();
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        // Keep playing when the app is swiped away from recents; the notification can stop it.
        super.onTaskRemoved(rootIntent);
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            Class<?> cc = Class.forName("android.app.NotificationChannel");
            Object ch = cc.getConstructor(String.class, CharSequence.class, int.class)
                .newInstance(CHANNEL, "Playback", 2 /* IMPORTANCE_LOW */);
            cc.getMethod("setShowBadge", boolean.class).invoke(ch, false);
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            NotificationManager.class.getMethod("createNotificationChannel", cc).invoke(nm, ch);
        } catch (Exception ignored) {}
    }

    @SuppressWarnings("deprecation")
    private Notification build() {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                b = Notification.Builder.class.getConstructor(Context.class, String.class).newInstance(this, CHANNEL);
            } catch (Exception e) { b = new Notification.Builder(this); }
        } else {
            b = new Notification.Builder(this);
        }
        int imm = 0x04000000; // FLAG_IMMUTABLE
        Intent open = new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | imm);
        PendingIntent stopPi = PendingIntent.getService(this, 1, new Intent(this, PlayerService.class).setAction(ACTION_STOP), PendingIntent.FLAG_UPDATE_CURRENT | imm);

        double beat = Engine.shownBeat();
        String text = String.format(java.util.Locale.US, "%s Hz %s", trim(beat), band(beat));
        if (Engine.isFading()) text += " · fading out";
        else if (Engine.endAtMs > 0) {
            long left = Math.max(0, Engine.endAtMs - System.currentTimeMillis());
            long m = (left + 59999) / 60000;
            text += " · " + m + " min left";
        }
        b.setSmallIcon(android.R.drawable.ic_media_play)
         .setContentTitle(Engine.name)
         .setContentText(text)
         .setContentIntent(openPi)
         .setOngoing(true)
         .setOnlyAlertOnce(true)
         .setShowWhen(false)
         .setCategory(Notification.CATEGORY_TRANSPORT)
         .setVisibility(Notification.VISIBILITY_PUBLIC)
         .addAction(android.R.drawable.ic_media_pause, "Stop", stopPi)
         .setStyle(new Notification.MediaStyle().setShowActionsInCompactView(0));
        return b.build();
    }

    static String trim(double v) {
        String s = v < 10 ? String.format(java.util.Locale.US, "%.2f", v) : String.format(java.util.Locale.US, "%.1f", v);
        if (s.contains(".")) s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s;
    }

    static String band(double b) {
        if (b < 4) return "delta";
        if (b < 8) return "theta";
        if (b < 13) return "alpha";
        if (b < 30) return "beta";
        return "gamma";
    }
}

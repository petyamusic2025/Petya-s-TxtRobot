package hu.petya.txtrobot;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * Előtér-szolgáltatás: amíg a letöltés tart, ébren tartja a processzort és a Wi-Fit,
 * így lezárt képernyőnél is folytatódik.
 */
public class DownloadService extends Service {
    private static final String CHANNEL = "download";
    private static final int ID = 1;
    private static final int DONE_ID = 2;

    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private static NotificationManager manager(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Letöltés", NotificationManager.IMPORTANCE_LOW));
        return nm;
    }

    private static Notification build(Context c, String text, int done, int total, boolean running) {
        PendingIntent open = PendingIntent.getActivity(c, 0,
                new Intent(c, MainActivity.class).setAction(Intent.ACTION_MAIN)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(running ? android.R.drawable.stat_sys_download : android.R.drawable.stat_sys_download_done)
                .setContentTitle(running ? "Dalszövegek letöltése" : "Letöltés vége")
                .setContentText(text)
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
                .setOngoing(running)
                .setAutoCancel(!running);
        if (running && total > 0) b.setProgress(total, done, false);
        return b.build();
    }

    static void progress(Context c, String text, int done, int total) {
        manager(c).notify(ID, build(c, text, done, total, true));
    }

    static void finished(Context c, String text) {
        c.stopService(new Intent(c, DownloadService.class));
        manager(c).notify(DONE_ID, build(c, text, 0, 0, false));
    }

    @Override
    @SuppressWarnings("deprecation")
    public int onStartCommand(Intent intent, int flags, int startId) {
        manager(this).cancel(DONE_ID);
        Notification n = build(this, "Indítás…", 0, 0, true);
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(ID, n);

        if (wake == null) {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "txtrobot:download");
            wake.setReferenceCounted(false);
            wake.acquire(3 * 60 * 60 * 1000L);
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "txtrobot:wifi");
                wifi.setReferenceCounted(false);
                wifi.acquire();
            }
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (wake != null && wake.isHeld()) wake.release();
        if (wifi != null && wifi.isHeld()) wifi.release();
        super.onDestroy();
    }
}

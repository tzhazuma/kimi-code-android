package com.azuma.kimicode;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

import java.io.File;

/** Foreground service that owns the bundled Node process running Kimi Code web. */
public class KimiService extends Service {
    public static final String TAG = "KimiService";
    private static final String CHANNEL = "kimi-host";
    private static final int NOTIFICATION_ID = 1;

    private static volatile Process process;
    private static volatile boolean started;
    private Thread worker;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        BootLog.init(this);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIFICATION_ID, notification("starting Kimi Code host..."));
        if (!started) {
            started = true;
            worker = new Thread(this::boot, "kimi-boot");
            worker.start();
        }
        return START_STICKY;
    }

    private Notification notification(String text) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm.getNotificationChannel(CHANNEL) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, "Kimi Code host", NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("Keeps the Kimi Code Node host alive");
                nm.createNotificationChannel(ch);
            }
        }
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        return b.setContentTitle("Kimi Code").setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentIntent(pi).setOngoing(true).build();
    }

    private void note(String text) {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.notify(NOTIFICATION_ID, notification(text));
        } catch (Throwable ignored) { }
    }

    private void boot() {
        File files = getFilesDir();
        File nld = new File(getApplicationInfo().nativeLibraryDir);
        try {
            BootLog.init(this);
            BootLog.say("=== Kimi Code native APK boot ===");
            BootLog.say("targetSdk=" + getApplicationInfo().targetSdkVersion + " nativeLibraryDir=" + nld);

            File rt = KimiRuntime.rtDir(this);
            if (!rt.isDirectory()) {
                int n = LogFile.extractAssetDir(this, "rt", rt);
                BootLog.say("extracted rt libs: " + n);
            }
            chmodTree(rt);

            File node = new File(nld, "libnode.so");
            BootLog.say("node exists=" + node.exists() + " canExec=" + node.canExecute());
            Exec.Result probe = Exec.run(Exec.cmd(node.getAbsolutePath(), "-e",
                            "console.log('NODE_OK ' + process.version + ' ' + process.platform + '/' + process.arch)"),
                    files, env -> KimiRuntime.applyEnv(env, this), 30000);
            BootLog.say("node probe: " + probe.toString().trim());

            File kimi = KimiRuntime.kimiDir(this);
            File marker = new File(kimi, ".extracted-kimi-2111-v1");
            if (!marker.isFile()) {
                BootLog.say("extracting kimi bundle...");
                long t0 = System.currentTimeMillis();
                int n = ZipExtractor.extract(this, "kimi-bundle.zip", kimi);
                BootLog.say("extracted " + n + " files in " + (System.currentTimeMillis() - t0) + " ms");
                marker.createNewFile();
            } else {
                BootLog.say("kimi bundle already extracted");
            }

            try {
                BootLog.say("preparing bundled bash/prefix (first run only)...");
                TermuxBootstrap.ensurePackages(this);
                TermuxBootstrap.ensure(this);
                BootLog.say("bundled prefix ready");
            } catch (Throwable t) {
                BootLog.say("bundled prefix fallback to sh shim: " + t);
            }

            try {
                java.util.Map<String, String> env = new java.util.HashMap<>();
                KimiRuntime.applyEnv(env, this);
                BootLog.say("LD_LIBRARY_PATH=" + env.get("LD_LIBRARY_PATH"));
                String sh = new File(new File(files, "usr/bin"), "bash").isFile()
                        ? new File(files, "usr/bin/bash").getAbsolutePath()
                        : new File(files, "bin/bash").getAbsolutePath();
                Exec.Result r = Exec.run(java.util.Arrays.asList(sh, "-c", "echo BASH_OK; uname -m"),
                        files, e -> KimiRuntime.applyEnv(e, this), 15000);
                BootLog.say("bash selftest rc=" + r.rc + " out=" + r.out.trim() + " err=" + r.err.trim());
            } catch (Throwable t) {
                BootLog.say("bash selftest threw " + t);
            }

            try { SafBridge.installCli(this); } catch (Throwable ignored) { }

            BootLog.say("starting kimi web ...");
            process = KimiRuntime.startWeb(this, nld, new KimiRuntime.Listener() {
                @Override public void onUrl(String url) {
                    BootLog.say("KIMI_WEB ready (token redacted)");
                    BootLog.setUrl(url);
                    note("Kimi Code is running");
                }
                @Override public void onExit(int rc) {
                    BootLog.say("kimi web exited rc=" + rc);
                    BootLog.setDone(true);
                }
            });
            BootLog.say("=== boot sequence done ===");
        } catch (Throwable t) {
            BootLog.say("BOOT_EXCEPTION " + t);
        }
    }

    private void chmodTree(File dir) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) chmodTree(f);
            else { f.setExecutable(true, false); f.setReadable(true, false); }
        }
    }

    public static Process process() { return process; }

    @Override public void onDestroy() { super.onDestroy(); }

    @Override public void onTaskRemoved(Intent rootIntent) { super.onTaskRemoved(rootIntent); }
}

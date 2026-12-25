package dev.alge.jump.addon.mcp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;

import dev.alge.jump.addon.IJumpAddonService;
import dev.alge.jump.addon.IJumpBrowserControl;

/** Bound add-on service that exposes a localhost MCP endpoint controlling Jump Browser. */
public class McpAddonService extends Service {
    public static final String HOST_PACKAGE = "dev.alge.jump";
    public static final String ACTION_BROWSER_CONTROL = "dev.alge.jump.action.BROWSER_CONTROL";
    static final String ACTION_FOREGROUND = "dev.alge.jump.addon.mcp.FOREGROUND";
    static final String ACTION_STOP_FOREGROUND = "dev.alge.jump.addon.mcp.STOP_FOREGROUND";
    static final String PREFS = "mcp";
    static final String PREF_MODE = "automation_mode";

    private static final String CHANNEL = "mcp_automation";
    private static final int NOTIF_ID = 41;
    private static final int LOG_MAX = 60;

    private static volatile McpAddonService sInstance;
    private static String sUiToken;
    private static long sUiTokenTime;

    private final Deque<String> log = new ArrayDeque<>();
    private PowerManager.WakeLock wakeLock;

    static McpAddonService instance() {
        return sInstance;
    }

    static String createUiToken() {
        String token = UUID.randomUUID().toString().replace("-", "");
        sUiToken = token;
        sUiTokenTime = System.currentTimeMillis();
        return token;
    }

    static boolean consumeUiToken(String token) {
        if (token == null || sUiToken == null || !sUiToken.equals(token)) return false;
        if (System.currentTimeMillis() - sUiTokenTime > 60000L) return false;
        sUiToken = null;
        return true;
    }

    static void addLogLine(String line) {
        McpAddonService s = sInstance;
        if (s != null) s.addLog(line);
    }

    private synchronized void addLog(String line) {
        if (line == null || line.trim().isEmpty()) return;
        String stamp = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                .format(new java.util.Date());
        log.addFirst(stamp + "  " + line);
        while (log.size() > LOG_MAX) log.removeLast();
    }

    synchronized String logText() {
        if (log.isEmpty()) return "No activity yet.";
        StringBuilder sb = new StringBuilder();
        for (String line : log) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(line);
        }
        return sb.toString();
    }

    synchronized void clearLog() {
        log.clear();
    }

    String mode() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getString(PREF_MODE, "visible");
    }

    void setMode(String mode) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(PREF_MODE, "background".equals(mode) ? "background" : "visible").apply();
    }
    private final Handler main = new Handler(Looper.getMainLooper());
    private String manifestJson = "";
    private final Object controlLock = new Object();
    private IJumpBrowserControl control;
    private boolean controlBinding = false;
    private McpServer server;
    private String lastError = "";

    private final ServiceConnection controlConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            synchronized (controlLock) {
                control = IJumpBrowserControl.Stub.asInterface(binder);
                controlBinding = false;
                controlLock.notifyAll();
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            synchronized (controlLock) {
                control = null;
                controlLock.notifyAll();
            }
        }

        @Override
        public void onBindingDied(ComponentName name) {
            synchronized (controlLock) {
                control = null;
                controlBinding = false;
                controlLock.notifyAll();
            }
        }
    };

    private final IJumpAddonService.Stub stub = new IJumpAddonService.Stub() {
        @Override
        public String getManifest() {
            return callerIsJump() ? manifest() : "";
        }

        @Override
        public void start() {
            if (callerIsJump()) startAddon();
        }

        @Override
        public void stop() {
            if (callerIsJump()) stopAddon();
        }

        @Override
        public String getState() {
            return callerIsJump() ? stateJson() : "{}";
        }

        @Override
        public String createUiToken() {
            return callerIsJump() ? McpAddonService.createUiToken() : null;
        }

        @Override
        public String getPageScripts(String url) {
            return "";
        }
    };

    private String manifest() {
        if (!manifestJson.isEmpty()) return manifestJson;
        try (InputStream in = getResources().openRawResource(R.raw.addon_manifest)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            manifestJson = out.toString(StandardCharsets.UTF_8.name());
        } catch (Throwable ignored) {
            manifestJson = "";
        }
        return manifestJson;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
    }

    @Override
    public IBinder onBind(Intent intent) {
        if (intent == null || !"dev.alge.jump.action.ADDON_SERVICE".equals(intent.getAction())) return null;
        // Caller authorization happens in each AIDL method: onBind may run under the
        // system's binder identity, while method calls carry the actual host uid.
        return stub;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP_FOREGROUND.equals(action)) {
            stopForegroundNow();
            return START_NOT_STICKY;
        }
        if (ACTION_FOREGROUND.equals(action)) {
            startForegroundNow();
            return START_STICKY;
        }
        return START_STICKY;
    }

    static void startServerFromUi() {
        McpAddonService s = sInstance;
        if (s != null) s.startAddon();
    }

    static void stopServerFromUi() {
        McpAddonService s = sInstance;
        if (s != null) s.stopAddon();
    }

    static void startForegroundFromUi(Context c) {
        Intent i = new Intent(c, McpAddonService.class).setAction(ACTION_FOREGROUND);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    static void stopForegroundFromUi(Context c) {
        c.startService(new Intent(c, McpAddonService.class).setAction(ACTION_STOP_FOREGROUND));
    }

    private void startForegroundNow() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Browser automation",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Keeps an MCP-controlled Jump session running in the background");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, McpAddonService.class).setAction(ACTION_STOP_FOREGROUND),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_stat_mcp)
                .setContentTitle("Jump automation running")
                .setContentText("MCP server is controlling Jump in the background")
                .setOngoing(true)
                .addAction(0, "Stop", stop);
        startForeground(NOTIF_ID, b.build());
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && (wakeLock == null || !wakeLock.isHeld())) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jump:mcp-automation");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire();
            }
        } catch (Throwable ignored) {
        }
        addLog("Background automation service started");
    }

    private void stopForegroundNow() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Throwable ignored) {
        }
        wakeLock = null;
        try {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
            else stopForeground(true);
        } catch (Throwable ignored) {
        }
        addLog("Background automation service stopped");
    }

    private boolean callerIsJump() {
        try {
            int uid = Binder.getCallingUid();
            String[] pkgs = getPackageManager().getPackagesForUid(uid);
            if (pkgs != null) {
                for (String pkg : pkgs) if (HOST_PACKAGE.equals(pkg)) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private void startAddon() {
        synchronized (this) {
            if (server == null) {
                try {
                    McpServer s = new McpServer(this);
                    s.start();
                    server = s;
                    lastError = "";
                } catch (Throwable t) {
                    lastError = msg(t);
                }
            }
        }
        main.post(this::bindControl);
    }

    private void stopAddon() {
        McpServer s;
        synchronized (this) {
            s = server;
            server = null;
        }
        if (s != null) s.stop();
        main.post(this::unbindControl);
    }

    private void bindControl() {
        synchronized (controlLock) {
            if (control != null || controlBinding) return;
            controlBinding = true;
        }
        try {
            Intent i = new Intent(ACTION_BROWSER_CONTROL);
            i.setPackage(HOST_PACKAGE);
            boolean ok = bindService(i, controlConn, Context.BIND_AUTO_CREATE);
            if (!ok) {
                synchronized (controlLock) {
                    controlBinding = false;
                    controlLock.notifyAll();
                }
            }
        } catch (Throwable t) {
            synchronized (controlLock) {
                controlBinding = false;
                controlLock.notifyAll();
            }
        }
    }

    private void unbindControl() {
        synchronized (controlLock) {
            control = null;
            controlBinding = false;
            controlLock.notifyAll();
        }
        try {
            unbindService(controlConn);
        } catch (Throwable ignored) {
        }
    }

    IJumpBrowserControl control(long waitMs) {
        synchronized (controlLock) {
            if (control != null) return control;
            long deadline = System.currentTimeMillis() + Math.max(0, waitMs);
            while (control == null && System.currentTimeMillis() < deadline) {
                long left = deadline - System.currentTimeMillis();
                try {
                    controlLock.wait(Math.max(1, Math.min(200, left)));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return control;
        }
    }

    String stateJson() {
        McpServer s;
        synchronized (this) {
            s = server;
        }
        JSONObject o = new JSONObject();
        try {
            boolean running = s != null && s.isRunning();
            o.put("running", running);
            if (running) {
                o.put("port", s.port());
                o.put("url", s.url());
                o.put("lanUrl", s.lanUrl());
                o.put("token", s.token());
            }
            boolean ctl;
            synchronized (controlLock) {
                ctl = control != null;
            }
            o.put("controlBound", ctl);
            o.put("error", lastError == null ? "" : lastError);
            o.put("mode", mode());
            o.put("log", logText());
        } catch (Throwable ignored) {
        }
        return o.toString();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        stopAddon();
        return false;
    }

    @Override
    public void onDestroy() {
        stopAddon();
        stopForegroundNow();
        sInstance = null;
        super.onDestroy();
    }

    private static String msg(Throwable t) {
        if (t == null) return "Unknown error";
        String m = t.getMessage();
        return m == null || m.isEmpty() ? t.getClass().getSimpleName() : m;
    }
}

package dev.alge.jump.addon.mcp;

import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import dev.alge.jump.addon.IJumpAddonService;
import dev.alge.jump.addon.IJumpBrowserControl;

/** Bound add-on service that exposes a localhost MCP endpoint controlling Jump Browser. */
public class McpAddonService extends Service {
    public static final String HOST_PACKAGE = "dev.alge.jump";
    public static final String ACTION_BROWSER_CONTROL = "dev.alge.jump.action.BROWSER_CONTROL";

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
            return null;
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
    public IBinder onBind(Intent intent) {
        if (intent == null || !"dev.alge.jump.action.ADDON_SERVICE".equals(intent.getAction())) return null;
        // Caller authorization happens in each AIDL method: onBind may run under the
        // system's binder identity, while method calls carry the actual host uid.
        return stub;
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

    private String stateJson() {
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
                o.put("token", s.token());
            }
            boolean ctl;
            synchronized (controlLock) {
                ctl = control != null;
            }
            o.put("controlBound", ctl);
            o.put("error", lastError == null ? "" : lastError);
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
        super.onDestroy();
    }

    private static String msg(Throwable t) {
        if (t == null) return "Unknown error";
        String m = t.getMessage();
        return m == null || m.isEmpty() ? t.getClass().getSimpleName() : m;
    }
}

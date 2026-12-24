package dev.alge.jump.addon.scripts;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import dev.alge.jump.addon.IJumpAddonService;

/** Bound service exposing the native Userscripts UI and page script injection. */
public class ScriptsAddonService extends Service {
    public static final String HOST_PACKAGE = "dev.alge.jump";

    private static String sUiToken;
    private static long sUiTokenTime;

    private volatile boolean running;
    private String manifestJson = "";

    static String createUiToken() {
        String token = java.util.UUID.randomUUID().toString().replace("-", "");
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

    private final IJumpAddonService.Stub stub = new IJumpAddonService.Stub() {
        @Override
        public String getManifest() {
            return callerIsJump() ? manifest() : "";
        }

        @Override
        public void start() {
            if (callerIsJump()) running = true;
        }

        @Override
        public void stop() {
            if (callerIsJump()) running = false;
        }

        @Override
        public String getState() {
            return callerIsJump() ? "{\"running\":" + (running ? "true" : "false") + "}" : "{}";
        }

        @Override
        public String createUiToken() {
            return callerIsJump() ? ScriptsAddonService.createUiToken() : null;
        }

        @Override
        public String getPageScripts(String url) {
            if (!callerIsJump()) return "";
            if (url == null || (!url.startsWith("http://") && !url.startsWith("https://"))) return "";
            return ScriptInjector.buildPageScripts(new ScriptStore(ScriptsAddonService.this).load(), url);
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
}

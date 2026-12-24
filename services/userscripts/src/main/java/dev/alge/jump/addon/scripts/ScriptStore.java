package dev.alge.jump.addon.scripts;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/** Add-on-local userscript storage. */
final class ScriptStore {
    private final SharedPreferences sp;

    ScriptStore(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("userscripts", Context.MODE_PRIVATE);
    }

    List<UserScript> load() {
        List<UserScript> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString("scripts", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                UserScript s = UserScript.fromJson(arr.optJSONObject(i));
                if (!s.id.isEmpty() && s.code != null) out.add(s);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    void save(List<UserScript> scripts) {
        JSONArray arr = new JSONArray();
        if (scripts != null) {
            for (UserScript s : scripts) {
                if (s != null) arr.put(s.toJson());
            }
        }
        sp.edit().putString("scripts", arr.toString()).apply();
    }
}

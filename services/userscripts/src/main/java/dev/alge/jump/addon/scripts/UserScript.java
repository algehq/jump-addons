package dev.alge.jump.addon.scripts;

import org.json.JSONObject;

/** One stored userscript. */
final class UserScript {
    String id = "";
    boolean enabled = true;
    String code = "";
    long created;
    long updated;

    ScriptMeta meta() {
        return ScriptMeta.parse(code);
    }

    String displayName() {
        ScriptMeta m = meta();
        if (m != null && !m.name.isEmpty()) return m.name;
        return "Untitled script";
    }

    String description() {
        ScriptMeta m = meta();
        return m == null ? "" : m.description;
    }

    String version() {
        ScriptMeta m = meta();
        return m != null && !m.version.isEmpty() ? m.version : "0.1";
    }

    JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("enabled", enabled);
            o.put("code", code);
            o.put("created", created);
            o.put("updated", updated);
        } catch (Throwable ignored) {
        }
        return o;
    }

    static UserScript fromJson(JSONObject o) {
        UserScript s = new UserScript();
        s.id = o.optString("id", "");
        s.enabled = o.optBoolean("enabled", true);
        s.code = o.optString("code", "");
        s.created = o.optLong("created", 0);
        s.updated = o.optLong("updated", 0);
        return s;
    }
}

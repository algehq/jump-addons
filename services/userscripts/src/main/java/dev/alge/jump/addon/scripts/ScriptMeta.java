package dev.alge.jump.addon.scripts;

import android.net.Uri;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Userscript metadata block parser and URL matcher. */
final class ScriptMeta {
    static final String DEFAULT_TEMPLATE = "// ==UserScript==\n"
            + "// @name         New script\n"
            + "// @namespace    https://jump.local/\n"
            + "// @version      0.1\n"
            + "// @description  What this script does\n"
            + "// @match        *://*/*\n"
            + "// @run-at       document-end\n"
            + "// @grant        none\n"
            + "// ==/UserScript==\n\n"
            + "(function() {\n"
            + "    'use strict';\n\n"
            + "    // Your code here\n"
            + "})();\n";
    static final String DEFAULT_METADATA = "// ==UserScript==\n"
            + "// @name         New script\n"
            + "// @namespace    https://jump.local/\n"
            + "// @version      0.1\n"
            + "// @description  What this script does\n"
            + "// @match        *://*/*\n"
            + "// @run-at       document-end\n"
            + "// @grant        none\n"
            + "// ==/UserScript==\n\n";

    String name = "";
    String namespace = "";
    String version = "";
    String description = "";
    String author = "";
    String license = "";
    String icon = "";
    String runAt = "";
    boolean noframes;
    String downloadURL = "";
    String updateURL = "";
    String supportURL = "";
    String homepageURL = "";
    final List<String> matches = new ArrayList<>();
    final List<String> includes = new ArrayList<>();
    final List<String> excludes = new ArrayList<>();
    final List<String> excludesMatch = new ArrayList<>();
    final List<String> grants = new ArrayList<>();
    final List<String> requires = new ArrayList<>();
    final Map<String, String> resources = new HashMap<>();

    static ScriptMeta parse(String code) {
        if (code == null || code.isEmpty()) return null;
        String[] lines = code.split("\\r?\\n", -1);
        boolean inMeta = false;
        boolean seen = false;
        ScriptMeta m = new ScriptMeta();
        for (String raw : lines) {
            String line = raw.trim();
            if (!inMeta) {
                if ("// ==UserScript==".equals(line)) {
                    inMeta = true;
                    seen = true;
                }
                continue;
            }
            if ("// ==/UserScript==".equals(line)) break;
            if (!line.startsWith("//")) continue;
            String body = line.substring(2).trim();
            if (body.isEmpty() || body.charAt(0) != '@') continue;
            int sp = -1;
            for (int i = 0; i < body.length(); i++) {
                if (Character.isWhitespace(body.charAt(i))) {
                    sp = i;
                    break;
                }
            }
            String key = (sp < 0 ? body.substring(1) : body.substring(1, sp)).toLowerCase(Locale.ROOT);
            String val = sp < 0 ? "" : body.substring(sp + 1).trim();
            switch (key) {
                case "name": m.name = val; break;
                case "namespace": m.namespace = val; break;
                case "version": m.version = val; break;
                case "description": m.description = val; break;
                case "author": m.author = val; break;
                case "license": m.license = val; break;
                case "icon": m.icon = val; break;
                case "match": if (!val.isEmpty()) m.matches.add(val); break;
                case "include": if (!val.isEmpty()) m.includes.add(val); break;
                case "exclude": if (!val.isEmpty()) m.excludes.add(val); break;
                case "exclude-match": if (!val.isEmpty()) m.excludesMatch.add(val); break;
                case "run-at": m.runAt = val; break;
                case "noframes": m.noframes = true; break;
                case "grant": if (!val.isEmpty()) m.grants.add(val); break;
                case "require": if (!val.isEmpty()) m.requires.add(val); break;
                case "resource": {
                    String[] parts = val.split("\\s+", 2);
                    if (parts.length == 2) m.resources.put(parts[0], parts[1]);
                    break;
                }
                case "downloadurl": m.downloadURL = val; break;
                case "updateurl": m.updateURL = val; break;
                case "supporturl": m.supportURL = val; break;
                case "homepageurl": m.homepageURL = val; break;
                default: break;
            }
        }
        return seen ? m : null;
    }

    List<String> positives() {
        List<String> out = new ArrayList<>(matches);
        out.addAll(includes);
        return out;
    }

    List<String> negatives() {
        List<String> out = new ArrayList<>(excludes);
        out.addAll(excludesMatch);
        return out;
    }

    boolean matches(String url) {
        List<String> pos = positives();
        if (pos.isEmpty()) return false;
        boolean hit = false;
        for (String p : pos) {
            if (matchesPattern(p, url)) {
                hit = true;
                break;
            }
        }
        if (!hit) return false;
        for (String p : negatives()) {
            if (matchesPattern(p, url)) return false;
        }
        return true;
    }

    static boolean matchesPattern(String pattern, String url) {
        if (pattern == null || url == null) return false;
        String pat = pattern.trim();
        if (pat.isEmpty()) return false;
        if ("*".equals(pat) || "<all_urls>".equals(pat) || "*://*/*".equals(pat) || "*://*".equals(pat)
                || pat.matches("\\*://\\*/\\.?")) return true;
        if (pat.length() > 2 && pat.charAt(0) == '/') {
            int last = pat.lastIndexOf('/');
            if (last > 0) {
                try {
                    String flags = pat.substring(last + 1);
                    int f = 0;
                    if (flags.indexOf('i') >= 0) f |= Pattern.CASE_INSENSITIVE;
                    if (flags.indexOf('m') >= 0) f |= Pattern.MULTILINE;
                    if (flags.indexOf('s') >= 0) f |= Pattern.DOTALL;
                    return Pattern.compile(pat.substring(1, last), f).matcher(url).find();
                } catch (Throwable ignored) {
                }
            }
        }
        if (pat.contains("://")) {
            int idx = pat.indexOf("://");
            String pscheme = pat.substring(0, idx).toLowerCase(Locale.ROOT);
            String rest = pat.substring(idx + 3);
            int slash = rest.indexOf('/');
            String phost = slash >= 0 ? rest.substring(0, slash) : rest;
            String ppath = slash >= 0 ? rest.substring(slash) : "/*";
            Uri u = Uri.parse(url);
            String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            if (!"*".equals(pscheme) && !pscheme.equals(scheme)) return false;
            String ph = phost.toLowerCase(Locale.ROOT);
            int colon = ph.indexOf(':');
            if (colon >= 0) ph = ph.substring(0, colon);
            if ("*".equals(ph)) {
            } else if (ph.startsWith("*.")) {
                String base = ph.substring(2);
                if (!(host.equals(base) || host.endsWith("." + base))) return false;
            } else if (!host.equals(ph)) {
                return false;
            }
            String path = u.getEncodedPath();
            if (path == null || path.isEmpty()) path = "/";
            StringBuilder rx = new StringBuilder("^");
            for (int i = 0; i < ppath.length(); i++) {
                char ch = ppath.charAt(i);
                if (ch == '*') rx.append(".*");
                else rx.append(Pattern.quote(String.valueOf(ch)));
            }
            rx.append('$');
            try {
                return Pattern.compile(rx.toString()).matcher(path).matches();
            } catch (Throwable t) {
                return false;
            }
        }
        StringBuilder rx = new StringBuilder("^");
        for (int i = 0; i < pat.length(); i++) {
            char ch = pat.charAt(i);
            if (ch == '*') rx.append(".*");
            else rx.append(Pattern.quote(String.valueOf(ch)));
        }
        rx.append('$');
        try {
            return Pattern.compile(rx.toString()).matcher(url).matches();
        } catch (Throwable t) {
            return false;
        }
    }
}

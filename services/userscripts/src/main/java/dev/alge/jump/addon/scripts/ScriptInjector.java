package dev.alge.jump.addon.scripts;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/** Builds page injection JavaScript for enabled scripts matching a URL. */
final class ScriptInjector {
    private ScriptInjector() {
    }

    static String buildPageScripts(List<UserScript> scripts, String url) {
        if (scripts == null || scripts.isEmpty() || url == null || url.isEmpty()) return "";
        JSONArray js = new JSONArray();
        for (UserScript s : scripts) {
            if (s == null || !s.enabled) continue;
            ScriptMeta meta = s.meta();
            if (meta == null || !meta.matches(url)) continue;
            js.put(wrapScript(s, meta));
            if (js.length() >= 50) break;
        }
        if (js.length() == 0) return "";
        try {
            JSONObject out = new JSONObject();
            out.put("js", js);
            return out.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static String wrapScript(UserScript s, ScriptMeta meta) {
        String id = JSONObject.quote(s.id == null ? "" : s.id);
        JSONObject info = new JSONObject();
        try {
            info.put("name", meta.name);
            info.put("namespace", meta.namespace);
            info.put("version", meta.version);
            info.put("description", meta.description);
            info.put("author", meta.author);
            info.put("matches", new JSONArray(meta.matches));
            info.put("includes", new JSONArray(meta.includes));
            info.put("excludes", new JSONArray(meta.excludes));
            info.put("excludesMatch", new JSONArray(meta.excludesMatch));
            info.put("runAt", meta.runAt.isEmpty() ? "document-end" : meta.runAt);
            info.put("grant", new JSONArray(meta.grants));
        } catch (Throwable ignored) {
        }
        String scriptName = JSONObject.quote(meta.name == null ? "script" : meta.name);
        String code = s.code == null ? "" : s.code;
        return "(function(){\n"
                + "  var __id = " + id + ";\n"
                + "  var __prefix = \"jumpGM:\" + __id + \":\";\n"
                + "  var __info = " + info.toString() + ";\n"
                + "  function __get(k, d){ try{ var raw=localStorage.getItem(__prefix+String(k)); if(raw===null) return d; return JSON.parse(raw); }catch(e){ return d; } }\n"
                + "  function __set(k, v){ try{ localStorage.setItem(__prefix+String(k), JSON.stringify(v)); }catch(e){} }\n"
                + "  function __del(k){ try{ localStorage.removeItem(__prefix+String(k)); }catch(e){} }\n"
                + "  function __list(){ var out=[]; try{ for(var i=0;i<localStorage.length;i++){ var k=localStorage.key(i); if(k && k.indexOf(__prefix)===0) out.push(k.substring(__prefix.length)); } }catch(e){} return out; }\n"
                + "  var __gm = {\n"
                + "    GM_info: { scriptHandler: \"Jump Userscripts\", version: \"1.0.0\", script: __info },\n"
                + "    unsafeWindow: window,\n"
                + "    GM_getValue: __get,\n"
                + "    GM_setValue: __set,\n"
                + "    GM_deleteValue: __del,\n"
                + "    GM_listValues: __list,\n"
                + "    GM_addStyle: function(css){ var st=document.createElement(\"style\"); st.textContent=String(css); (document.head||document.documentElement).appendChild(st); return st; },\n"
                + "    GM_addElement: function(tag, attrs){ var el=document.createElement(String(tag)); if(attrs&&typeof attrs===\"object\"){ for(var k in attrs){ if(Object.prototype.hasOwnProperty.call(attrs,k)){ if(k===\"textContent\") el.textContent=String(attrs[k]); else el.setAttribute(k,String(attrs[k])); } } } (document.head||document.body||document.documentElement).appendChild(el); return el; },\n"
                + "    GM_setClipboard: function(text){ try{ if(navigator.clipboard&&navigator.clipboard.writeText) navigator.clipboard.writeText(String(text)); }catch(e){} },\n"
                + "    GM_download: function(url, name){ try{ var a=document.createElement(\"a\"); a.href=String(url); if(name) a.download=String(name); a.style.display=\"none\"; (document.body||document.documentElement).appendChild(a); a.click(); setTimeout(function(){try{a.remove();}catch(e){}},100); }catch(e){} },\n"
                + "    GM_xmlhttpRequest: function(details){ details=details||{}; var aborted=false; setTimeout(function(){ if(aborted) return; try{ var init={method:details.method||\"GET\",headers:details.headers||{}}; if(details.data!==undefined&&details.data!==null&&init.method!==\"GET\"&&init.method!==\"HEAD\") init.body=String(details.data); fetch(String(details.url||\"\"),init).then(function(r){ return r.text().then(function(text){ var resp={status:r.status,statusText:r.statusText,responseText:text,response:text,finalUrl:r.url,readyState:4}; if(typeof details.onreadystatechange===\"function\") details.onreadystatechange(resp); if(typeof details.onload===\"function\") details.onload(resp); }); }).catch(function(e){ if(typeof details.onerror===\"function\") details.onerror({error:String(e&&e.message?e.message:e)}); }); }catch(e){ if(typeof details.onerror===\"function\") details.onerror({error:String(e&&e.message?e.message:e)}); } },0); return {abort:function(){aborted=true;}}; }\n"
                + "  };\n"
                + "  (function(GM_getValue, GM_setValue, GM_deleteValue, GM_listValues, GM_addStyle, GM_addElement, GM_setClipboard, GM_download, GM_xmlhttpRequest, GM_info, unsafeWindow){\n"
                + "    try {\n" + code + "\n"
                + "    } catch(e) { try{ console.error(\"[Userscript] \" + " + scriptName + ", e); }catch(_){} }\n"
                + "  })(__gm.GM_getValue, __gm.GM_setValue, __gm.GM_deleteValue, __gm.GM_listValues, __gm.GM_addStyle, __gm.GM_addElement, __gm.GM_setClipboard, __gm.GM_download, __gm.GM_xmlhttpRequest, __gm.GM_info, __gm.unsafeWindow);\n"
                + "})();";
    }
}

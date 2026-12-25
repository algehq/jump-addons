package dev.alge.jump.addon.mcp;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dev.alge.jump.addon.IJumpBrowserControl;

/** Minimal localhost Streamable HTTP MCP server (JSON-RPC 2.0 over POST /mcp). */
final class McpServer {
    private static final int MAX_BODY = 1024 * 1024;

    private final McpAddonService service;
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private ExecutorService workers;
    private volatile boolean running;
    private volatile int port;
    private volatile String token = "";

    McpServer(McpAddonService service) {
        this.service = service;
    }

    void start() throws IOException {
        ServerSocket bound = null;
        int chosen = 0;
        for (int p = 8765; p <= 8795; p++) {
            try {
                ServerSocket s = new ServerSocket();
                s.setReuseAddress(true);
                s.bind(new InetSocketAddress(p));
                bound = s;
                chosen = p;
                break;
            } catch (IOException ignored) {
            }
        }
        if (bound == null) throw new IOException("No free localhost port");
        byte[] rnd = new byte[24];
        new SecureRandom().nextBytes(rnd);
        token = Base64.getUrlEncoder().withoutPadding().encodeToString(rnd);
        serverSocket = bound;
        port = chosen;
        running = true;
        workers = Executors.newCachedThreadPool();
        acceptThread = new Thread(this::acceptLoop, "jump-mcp-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    void stop() {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (Throwable ignored) {
        }
        serverSocket = null;
        if (acceptThread != null) {
            acceptThread.interrupt();
            acceptThread = null;
        }
        if (workers != null) {
            workers.shutdownNow();
            workers = null;
        }
    }

    boolean isRunning() {
        return running && serverSocket != null && !serverSocket.isClosed();
    }

    int port() {
        return port;
    }

    String token() {
        return token;
    }

    String url() {
        return "http://127.0.0.1:" + port + "/mcp";
    }

    /** Endpoint reachable from the network the device is on, or "" when it has no LAN address. */
    String lanUrl() {
        String ip = lanAddress();
        return ip.isEmpty() ? "" : "http://" + ip + ":" + port + "/mcp";
    }

    static String lanAddress() {
        String fallback = "";
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                try {
                    if (!ni.isUp() || ni.isLoopback()) continue;
                } catch (Throwable ignored) {
                    continue;
                }
                String name = ni.getName() == null ? "" : ni.getName();
                for (InetAddress addr : Collections.list(ni.getInetAddresses())) {
                    if (!(addr instanceof Inet4Address) || addr.isLoopbackAddress()
                            || addr.isLinkLocalAddress()) {
                        continue;
                    }
                    String ip = addr.getHostAddress();
                    if (ip == null || ip.isEmpty()) continue;
                    if (name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("eth")) return ip;
                    if (fallback.isEmpty()) fallback = ip;
                }
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket s = serverSocket.accept();
                ExecutorService ex = workers;
                if (ex == null || ex.isShutdown()) {
                    closeQuietly(s);
                    break;
                }
                ex.execute(() -> handleClient(s));
            } catch (Throwable t) {
                if (!running) break;
            }
        }
    }

    private void handleClient(Socket socket) {
        try {
            socket.setSoTimeout(15000);
            BufferedInputStream in = new BufferedInputStream(socket.getInputStream());
            String requestLine = readLine(in, 8192);
            if (requestLine == null || requestLine.isEmpty()) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 3) {
                send(socket, 400, "Bad Request", "application/json", bytes("{\"error\":\"Bad request\"}"));
                return;
            }
            String method = parts[0].toUpperCase(Locale.ROOT);
            String target = parts[1];
            String path = target;
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);
            Map<String, String> headers = new HashMap<>();
            for (int i = 0; i < 100; i++) {
                String line = readLine(in, 16384);
                if (line == null || line.isEmpty()) break;
                int c = line.indexOf(':');
                if (c > 0) headers.put(line.substring(0, c).trim().toLowerCase(Locale.ROOT), line.substring(c + 1).trim());
            }
            if (!"/mcp".equals(path)) {
                send(socket, 404, "Not Found", "application/json", bytes("{\"error\":\"Not found\"}"));
                return;
            }
            String expect = headers.get("expect");
            if (expect != null && expect.toLowerCase(Locale.ROOT).contains("100-continue")) {
                OutputStream out = socket.getOutputStream();
                out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();
            }
            if (!authorized(headers.get("authorization"))) {
                send(socket, 401, "Unauthorized", "application/json", bytes("{\"error\":\"Unauthorized\"}"));
                return;
            }
            if ("OPTIONS".equals(method)) {
                send(socket, 204, "No Content", null, new byte[0]);
                return;
            }
            if ("GET".equals(method)) {
                send(socket, 405, "Method Not Allowed", "application/json",
                        bytes("{\"error\":\"SSE stream not supported; use POST /mcp\"}"));
                return;
            }
            if ("DELETE".equals(method)) {
                send(socket, 200, "OK", "application/json", bytes("{}"));
                return;
            }
            if (!"POST".equals(method)) {
                send(socket, 405, "Method Not Allowed", "application/json", bytes("{\"error\":\"Method not allowed\"}"));
                return;
            }
            byte[] body;
            String te = headers.get("transfer-encoding");
            if (te != null && te.toLowerCase(Locale.ROOT).contains("chunked")) {
                body = readChunked(in);
            } else {
                int len = 0;
                String cl = headers.get("content-length");
                if (cl != null) {
                    try {
                        len = Integer.parseInt(cl.trim());
                    } catch (Throwable ignored) {
                    }
                }
                if (len < 0 || len > MAX_BODY) {
                    send(socket, 413, "Payload Too Large", "application/json", bytes("{\"error\":\"Body too large\"}"));
                    return;
                }
                body = readN(in, len);
            }
            byte[] response = handlePost(new String(body, StandardCharsets.UTF_8));
            if (response == null) {
                send(socket, 202, "Accepted", null, new byte[0]);
            } else {
                send(socket, 200, "OK", "application/json; charset=utf-8", response);
            }
        } catch (Throwable ignored) {
        } finally {
            closeQuietly(socket);
        }
    }

    private byte[] handlePost(String body) {
        Object parsed;
        try {
            parsed = new JSONTokener(body).nextValue();
        } catch (Throwable t) {
            return bytes(rpcError(null, -32700, "Parse error").toString());
        }
        if (parsed instanceof JSONObject) {
            JSONObject resp = handleRpc((JSONObject) parsed);
            return resp == null ? null : bytes(resp.toString());
        }
        if (parsed instanceof JSONArray) {
            JSONArray in = (JSONArray) parsed;
            JSONArray out = new JSONArray();
            for (int i = 0; i < in.length(); i++) {
                JSONObject item = in.optJSONObject(i);
                if (item == null) {
                    out.put(rpcError(null, -32600, "Invalid request"));
                    continue;
                }
                JSONObject resp = handleRpc(item);
                if (resp != null) out.put(resp);
            }
            if (out.length() == 0) return null;
            return bytes(out.toString());
        }
        return bytes(rpcError(null, -32600, "Invalid request").toString());
    }

    private JSONObject handleRpc(JSONObject req) {
        Object id = req.has("id") ? req.opt("id") : null;
        boolean hasId = req.has("id");
        String method = req.optString("method", "");
        JSONObject params = req.optJSONObject("params");
        if (params == null) params = new JSONObject();
        if (method.startsWith("notifications/")) return null;
        if (!hasId) return null;
        try {
            switch (method) {
                case "initialize": {
                    String pv = params.optString("protocolVersion", "");
                    if (pv.isEmpty()) pv = "2025-03-26";
                    JSONObject result = new JSONObject();
                    result.put("protocolVersion", pv);
                    JSONObject caps = new JSONObject();
                    JSONObject tools = new JSONObject();
                    tools.put("listChanged", false);
                    caps.put("tools", tools);
                    result.put("capabilities", caps);
                    JSONObject info = new JSONObject();
                    info.put("name", "jump-mcp-addon");
                    info.put("version", "1.4.0");
                    result.put("serverInfo", info);
                    result.put("instructions", "Control the Jump Android browser. Start a session with browser_start_automation (visible or background), inspect with browser_get_page, drive the page with browser_click, browser_type and browser_eval, and notify the user with browser_toast.");
                    return rpcResult(id, result);
                }
                case "ping":
                    return rpcResult(id, new JSONObject());
                case "tools/list": {
                    JSONObject result = new JSONObject();
                    result.put("tools", toolsList());
                    return rpcResult(id, result);
                }
                case "tools/call": {
                    String name = params.optString("name", "");
                    JSONObject args = params.optJSONObject("arguments");
                    if (args == null) args = new JSONObject();
                    JSONObject result = callTool(name, args);
                    McpAddonService.addLogLine(
                            (result.optBoolean("isError", false) ? "✗ " : "✓ ") + name);
                    return rpcResult(id, result);
                }
                case "resources/list": {
                    JSONObject result = new JSONObject();
                    result.put("resources", new JSONArray());
                    return rpcResult(id, result);
                }
                case "prompts/list": {
                    JSONObject result = new JSONObject();
                    result.put("prompts", new JSONArray());
                    return rpcResult(id, result);
                }
                default:
                    return rpcError(id, -32601, "Method not found: " + method);
            }
        } catch (Throwable t) {
            return rpcError(id, -32603, "Internal error: " + msg(t));
        }
    }

    private JSONArray toolsList() throws Exception {
        JSONArray tools = new JSONArray();
        tools.put(tool("browser_list_tabs", "List open browser tabs with their index, URL, title and active state.",
                schema(new JSONObject(), new String[]{})));
        tools.put(tool("browser_open_url", "Open a URL in the active tab or a new tab.",
                schema(new JSONObject()
                        .put("url", prop("string", "URL to open"))
                        .put("newTab", prop("boolean", "Open in a new tab instead of the active tab")),
                        new String[]{"url"})));
        tools.put(tool("browser_back", "Go back in the active tab's history.", schema(new JSONObject(), new String[]{})));
        tools.put(tool("browser_forward", "Go forward in the active tab's history.", schema(new JSONObject(), new String[]{})));
        tools.put(tool("browser_reload", "Reload the active tab.", schema(new JSONObject(), new String[]{})));
        tools.put(tool("browser_get_page", "Read the active page URL, title and text. Set includeHtml to also return the document HTML.",
                schema(new JSONObject().put("includeHtml", prop("boolean", "Include page HTML")), new String[]{})));
        tools.put(tool("browser_click", "Click an element on the active page by CSS selector or visible text.",
                schema(new JSONObject()
                        .put("selector", prop("string", "CSS selector"))
                        .put("text", prop("string", "Visible text to find and click")),
                        new String[]{})));
        tools.put(tool("browser_type", "Type text into an input or textarea on the active page, optionally submitting its form.",
                schema(new JSONObject()
                        .put("selector", prop("string", "CSS selector for the input/textarea"))
                        .put("text", prop("string", "Text to enter"))
                        .put("submit", prop("boolean", "Submit the form after typing")),
                        new String[]{"selector", "text"})));
        tools.put(tool("browser_eval", "Evaluate a JavaScript expression in the active page and return its result.",
                schema(new JSONObject().put("expression", prop("string", "JavaScript expression to evaluate")),
                        new String[]{"expression"})));
        tools.put(tool("browser_new_tab", "Open a new tab, optionally in the background.",
                schema(new JSONObject()
                        .put("url", prop("string", "URL to open (default: homepage)"))
                        .put("background", prop("boolean", "Open without switching to it"))
                        .put("incognito", prop("boolean", "Open an incognito tab")),
                        new String[]{})));
        tools.put(tool("browser_close_tab", "Close a tab by index (default: the active tab).",
                schema(new JSONObject().put("index", prop("integer", "Tab index")), new String[]{})));
        tools.put(tool("browser_activate_tab", "Switch to a tab by index.",
                schema(new JSONObject().put("index", prop("integer", "Tab index")),
                        new String[]{"index"})));
        tools.put(tool("browser_start_automation", "Start an automation session. Visible mode shows the real Jump browser; background mode keeps the same session alive without the browser on screen.",
                schema(new JSONObject()
                        .put("mode", prop("string", "visible or background"))
                        .put("url", prop("string", "Optional URL to load")),
                        new String[]{})));
        tools.put(tool("browser_stop_automation", "Stop the current automation session.",
                schema(new JSONObject(), new String[]{})));
        tools.put(tool("browser_automation_status", "Report the current automation session mode and tab.",
                schema(new JSONObject(), new String[]{})));
        tools.put(tool("browser_toast", "Show a short message in Jump's in-app toast while the browser is visible.",
                schema(new JSONObject()
                        .put("text", prop("string", "Message to show")),
                        new String[]{"text"})));
        return tools;
    }

    private static JSONObject tool(String name, String description, JSONObject inputSchema) throws Exception {
        JSONObject o = new JSONObject();
        o.put("name", name);
        o.put("description", description);
        o.put("inputSchema", inputSchema);
        return o;
    }

    private static JSONObject prop(String type, String description) throws Exception {
        JSONObject o = new JSONObject();
        o.put("type", type);
        o.put("description", description);
        return o;
    }

    private static JSONObject schema(JSONObject properties, String[] required) throws Exception {
        JSONObject o = new JSONObject();
        o.put("type", "object");
        o.put("properties", properties);
        if (required != null && required.length > 0) {
            JSONArray req = new JSONArray();
            for (String r : required) req.put(r);
            o.put("required", req);
        }
        return o;
    }

    private JSONObject callTool(String name, JSONObject args) {
        JSONObject cmd = new JSONObject();
        try {
            switch (name) {
                case "browser_list_tabs":
                    cmd.put("cmd", "list_tabs");
                    break;
                case "browser_open_url":
                    cmd.put("cmd", "open_url");
                    cmd.put("url", args.optString("url", ""));
                    cmd.put("newTab", args.optBoolean("newTab", false));
                    break;
                case "browser_back":
                    cmd.put("cmd", "back");
                    break;
                case "browser_forward":
                    cmd.put("cmd", "forward");
                    break;
                case "browser_reload":
                    cmd.put("cmd", "reload");
                    break;
                case "browser_get_page":
                    cmd.put("cmd", "get_page");
                    cmd.put("includeHtml", args.optBoolean("includeHtml", false));
                    break;
                case "browser_click":
                    cmd.put("cmd", "click");
                    cmd.put("selector", args.optString("selector", ""));
                    cmd.put("text", args.optString("text", ""));
                    break;
                case "browser_type":
                    cmd.put("cmd", "type");
                    cmd.put("selector", args.optString("selector", ""));
                    cmd.put("text", args.optString("text", ""));
                    cmd.put("submit", args.optBoolean("submit", false));
                    break;
                case "browser_eval":
                    cmd.put("cmd", "eval");
                    cmd.put("expression", args.optString("expression", ""));
                    break;
                case "browser_new_tab":
                    cmd.put("cmd", "new_tab");
                    cmd.put("url", args.optString("url", "about:home"));
                    cmd.put("background", args.optBoolean("background", false));
                    cmd.put("incognito", args.optBoolean("incognito", false));
                    break;
                case "browser_close_tab":
                    cmd.put("cmd", "close_tab");
                    if (args.has("index")) cmd.put("index", args.optInt("index", -1));
                    break;
                case "browser_activate_tab":
                    cmd.put("cmd", "activate_tab");
                    cmd.put("index", args.optInt("index", -1));
                    break;
                case "browser_start_automation":
                    cmd.put("cmd", "automation_start");
                    cmd.put("mode", args.optString("mode", "visible"));
                    cmd.put("url", args.optString("url", ""));
                    break;
                case "browser_stop_automation":
                    cmd.put("cmd", "automation_stop");
                    break;
                case "browser_automation_status":
                    cmd.put("cmd", "automation_status");
                    break;
                case "browser_toast":
                    cmd.put("cmd", "toast");
                    cmd.put("text", args.optString("text", ""));
                    break;
                default:
                    return toolResult("Unknown tool: " + name, true);
            }
        } catch (Throwable t) {
            return toolResult("Invalid tool arguments: " + msg(t), true);
        }
        IJumpBrowserControl control = service.control(3000);
        if (control == null) return toolResult("Jump browser control service is not connected", true);
        try {
            String raw = control.execute(cmd.toString());
            JSONObject res = new JSONObject(raw == null ? "{}" : raw);
            boolean ok = res.optBoolean("ok", false);
            if (!ok) {
                return toolResult("Error: " + res.optString("error", "Unknown error"), true);
            }
            return toolResult(res.toString(), false);
        } catch (Throwable t) {
            return toolResult("Browser control error: " + msg(t), true);
        }
    }

    private static JSONObject toolResult(String text, boolean isError) {
        JSONObject result = new JSONObject();
        try {
            JSONArray content = new JSONArray();
            JSONObject item = new JSONObject();
            item.put("type", "text");
            item.put("text", text == null ? "" : text);
            content.put(item);
            result.put("content", content);
            if (isError) result.put("isError", true);
        } catch (Throwable ignored) {
        }
        return result;
    }

    private static JSONObject rpcResult(Object id, JSONObject result) {
        JSONObject o = new JSONObject();
        try {
            o.put("jsonrpc", "2.0");
            o.put("id", id == null ? JSONObject.NULL : id);
            o.put("result", result);
        } catch (Throwable ignored) {
        }
        return o;
    }

    private static JSONObject rpcError(Object id, int code, String message) {
        JSONObject o = new JSONObject();
        try {
            o.put("jsonrpc", "2.0");
            o.put("id", id == null ? JSONObject.NULL : id);
            JSONObject err = new JSONObject();
            err.put("code", code);
            err.put("message", message == null ? "Error" : message);
            o.put("error", err);
        } catch (Throwable ignored) {
        }
        return o;
    }

    private boolean authorized(String header) {
        if (header == null) return false;
        String h = header.trim();
        if (!h.regionMatches(true, 0, "Bearer ", 0, 7)) return false;
        String got = h.substring(7).trim();
        String expected = token;
        if (expected == null || expected.isEmpty()) return false;
        return MessageDigest.isEqual(got.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(Socket socket, int code, String reason, String contentType, byte[] body) throws IOException {
        OutputStream out = socket.getOutputStream();
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n");
        sb.append("Connection: close\r\n");
        if (contentType != null) sb.append("Content-Type: ").append(contentType).append("\r\n");
        sb.append("Content-Length: ").append(body == null ? 0 : body.length).append("\r\n");
        sb.append("Cache-Control: no-store\r\n");
        sb.append("\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.US_ASCII));
        if (body != null && body.length > 0) out.write(body);
        out.flush();
    }

    private static String readLine(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') {
                byte[] b = out.toByteArray();
                int len = b.length;
                if (len > 0 && b[len - 1] == '\r') len--;
                return new String(b, 0, len, StandardCharsets.ISO_8859_1);
            }
            out.write(c);
            if (out.size() > max) throw new IOException("Line too long");
        }
        if (out.size() == 0) return null;
        return new String(out.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static byte[] readN(InputStream in, int len) throws IOException {
        byte[] buf = new byte[len];
        int off = 0;
        while (off < len) {
            int n = in.read(buf, off, len - off);
            if (n < 0) throw new IOException("Unexpected end of stream");
            off += n;
        }
        return buf;
    }

    private static byte[] readChunked(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (true) {
            String line = readLine(in, 1024);
            if (line == null) throw new IOException("Bad chunked body");
            int semi = line.indexOf(';');
            if (semi >= 0) line = line.substring(0, semi);
            int size;
            try {
                size = Integer.parseInt(line.trim(), 16);
            } catch (Throwable t) {
                throw new IOException("Bad chunk size");
            }
            if (size == 0) {
                while (true) {
                    String trailer = readLine(in, 4096);
                    if (trailer == null || trailer.isEmpty()) break;
                }
                break;
            }
            if (out.size() + size > MAX_BODY) throw new IOException("Body too large");
            out.write(readN(in, size));
            readLine(in, 16);
        }
        return out.toByteArray();
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static void closeQuietly(Socket s) {
        try {
            if (s != null) s.close();
        } catch (Throwable ignored) {
        }
    }

    private static String msg(Throwable t) {
        if (t == null) return "Unknown error";
        String m = t.getMessage();
        return m == null || m.isEmpty() ? t.getClass().getSimpleName() : m;
    }
}

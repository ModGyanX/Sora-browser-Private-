package com.sora.browser;

import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Lightweight HTTP helper. Transient network glitch (unexpected end of stream /
 *  connection reset — Android ke pooled connection stale hone se hota hai) pe
 *  3 baar tak backoff retry. Streams finally me close, keys kabhi log nahi. */
public final class SoraHttp {
    public static class HttpError extends Exception {
        public final int code;
        public HttpError(int code, String msg) { super(msg); this.code = code; }
    }
    public static class Resp { public int code; public String body; public byte[] bytes; }

    private SoraHttp() {}

    public static JSONObject postJson(String url, JSONObject body, Map<String,String> headers) throws Exception {
        Resp r = request("POST", url, body == null ? null : body.toString().getBytes(StandardCharsets.UTF_8),
                "application/json", headers, 20000, 60000);
        if (r.code < 200 || r.code >= 300) throw error(r);
        return new JSONObject(r.body);
    }
    public static JSONObject getJson(String url, Map<String,String> headers) throws Exception {
        Resp r = request("GET", url, null, null, headers, 15000, 30000);
        if (r.code < 200 || r.code >= 300) throw error(r);
        return new JSONObject(r.body);
    }

    /** Transient hai kya — retry karne layak network glitch. */
    public static boolean isTransient(Throwable e) {
        if (e instanceof SocketTimeoutException || e instanceof UnknownHostException
                || e instanceof ConnectException || e instanceof EOFException) return true;
        if (e instanceof IOException) {
            String m = e.getMessage() == null ? "" : e.getMessage().toLowerCase();
            return m.contains("unexpected end of stream") || m.contains("connection reset")
                    || m.contains("broken pipe") || m.contains("socket closed")
                    || m.contains("failed to connect") || m.contains("network is unreachable")
                    || m.contains("no route to host") || m.contains("ssl") || m.contains("eof");
        }
        return false;
    }

    /** User ko dikhane wala saaf Hinglish error — raw okhttp/address kabhi nahi. */
    public static String friendly(Throwable e) {
        if (e instanceof HttpError) return e.getMessage();
        if (e instanceof UnknownHostException) return "Network error — internet check karke dobara try karo";
        if (e instanceof SocketTimeoutException) return "Network slow hai — dobara try karo";
        if (isTransient(e)) return "Network error — dobara try karo";
        String m = e == null ? null : e.getMessage();
        if (m == null || m.isEmpty() || m.contains("okhttp") || m.contains("Address@"))
            return "Network error — dobara try karo";
        return m;
    }

    public static Resp request(String method, String url, byte[] payload, String contentType,
                               Map<String,String> headers, int connectMs, int readMs) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            if (attempt > 0) {
                try { Thread.sleep(attempt == 1 ? 700L : 1600L); }
                catch (InterruptedException ie) { Thread.currentThread().interrupt(); throw ie; }
            }
            try {
                return requestOnce(method, url, payload, contentType, headers, connectMs, readMs);
            } catch (Exception e) {
                last = e;
                if (!isTransient(e)) throw e;
                // transient: fresh connection ke saath dobara try
            }
        }
        throw last != null ? last : new IOException("network error");
    }

    private static Resp requestOnce(String method, String url, byte[] payload, String contentType,
                               Map<String,String> headers, int connectMs, int readMs) throws Exception {
        HttpURLConnection c = null; OutputStream os = null; InputStream is = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(connectMs); c.setReadTimeout(readMs);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", "SoraBrowser/4.1 Android");
            // Stale pooled connection reuse hi "unexpected end of stream" ki jad hai —
            // har API call fresh connection, identity encoding (truncated gzip bhi nahi).
            c.setRequestProperty("Connection", "close");
            c.setRequestProperty("Accept-Encoding", "identity");
            c.setRequestProperty("Accept", "application/json");
            if (contentType != null) c.setRequestProperty("Content-Type", contentType);
            if (headers != null) for (Map.Entry<String,String> e : headers.entrySet())
                if (e.getValue() != null) c.setRequestProperty(e.getKey(), e.getValue().trim());
            if (payload != null) {
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(payload.length);
                os = c.getOutputStream(); os.write(payload); os.flush(); os.close(); os = null;
            }
            Resp r = new Resp(); r.code = c.getResponseCode();
            is = r.code >= 200 && r.code < 300 ? c.getInputStream() : c.getErrorStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            if (is != null) { byte[] buf = new byte[8192]; int n; while ((n = is.read(buf)) > 0) bos.write(buf, 0, n); }
            r.bytes = bos.toByteArray();
            r.body = new String(r.bytes, StandardCharsets.UTF_8);
            return r;
        } finally {
            try { if (os != null) os.close(); } catch (Exception ignored) {}
            try { if (is != null) is.close(); } catch (Exception ignored) {}
            if (c != null) c.disconnect();
        }
    }
    public static HttpError error(Resp r) {
        String detail = "";
        try {
            JSONObject o = new JSONObject(r.body);
            JSONObject e = o.optJSONObject("error");
            if (e != null) detail = e.optString("message", e.optString("code", ""));
            if (detail.isEmpty()) detail = o.optString("message", o.optString("detail", ""));
        } catch (Exception ignored) {}
        if (detail.length() > 160) detail = detail.substring(0, 160);
        String msg;
        if (r.code == 401 || r.code == 403) msg = "Key galat hai — check karo (" + r.code + ")";
        else if (r.code == 429) msg = "Limit khatam — thoda wait karo (429)";
        else if (r.code == 404) msg = "Model/endpoint nahi mila — API Hub me check karo (404)";
        else if (r.code >= 500) msg = "Server error — dobara try karo (" + r.code + ")";
        else msg = "HTTP " + r.code + (detail.isEmpty() ? "" : ": " + detail);
        return new HttpError(r.code, msg);
    }
    public static String enc(String s) throws Exception { return URLEncoder.encode(s, "UTF-8"); }
}

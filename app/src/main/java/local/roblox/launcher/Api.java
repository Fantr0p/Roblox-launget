package local.roblox.launcher;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Blocking HTTP/JSON client for the Windows lobby server. Never call from the UI thread. */
final class Api {
    private Api() {}

    static final class Res {
        int code;
        JSONObject json = new JSONObject();
    }

    static JSONObject obj(String k, String v) {
        JSONObject o = new JSONObject();
        try { o.put(k, v); } catch (JSONException ignored) { }
        return o;
    }

    static JSONObject obj2(String k1, String v1, String k2, String v2) {
        JSONObject o = obj(k1, v1);
        try { o.put(k2, v2); } catch (JSONException ignored) { }
        return o;
    }

    static Res call(String method, String base, String path, JSONObject body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
        try {
            c.setConnectTimeout(4000);
            c.setReadTimeout(6000);
            c.setRequestMethod(method);
            c.setRequestProperty("Accept", "application/json");
            if (body != null) {
                byte[] raw = body.toString().getBytes("UTF-8");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setFixedLengthStreamingMode(raw.length);
                OutputStream os = c.getOutputStream();
                os.write(raw);
                os.close();
            }
            Res r = new Res();
            r.code = c.getResponseCode();
            InputStream is = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (is != null) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[2048];
                int n;
                while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
                is.close();
                try { r.json = new JSONObject(new String(bo.toByteArray(), "UTF-8")); }
                catch (JSONException ignored) { }
            }
            return r;
        } finally {
            c.disconnect();
        }
    }
}

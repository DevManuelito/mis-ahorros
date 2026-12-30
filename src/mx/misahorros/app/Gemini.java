package mx.misahorros.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Única salida a internet de la app: la API de Gemini, con la clave del usuario. */
final class Gemini {
    static final class Respuesta { int estado; String cuerpo = ""; }

    static String base = "https://generativelanguage.googleapis.com/v1beta/models/";
    private static final Map<String, HttpURLConnection> ACTIVAS = new ConcurrentHashMap<>();
    private Gemini() {}

    static Respuesta pedir(String id, String modelo, String cuerpo, String clave) {
        Respuesta r = new Respuesta();
        HttpURLConnection h = null;
        try {
            if (!modelo.matches("[a-z0-9.-]{3,60}")) throw new IOException("modelo");
            h = (HttpURLConnection) new URL(base + modelo + ":generateContent").openConnection();
            ACTIVAS.put(id, h);
            h.setRequestMethod("POST"); h.setConnectTimeout(20000); h.setReadTimeout(120000); h.setDoOutput(true);
            h.setInstanceFollowRedirects(false);
            h.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            h.setRequestProperty("x-goog-api-key", clave);
            OutputStream o = h.getOutputStream();
            o.write(cuerpo.getBytes(StandardCharsets.UTF_8)); o.close();
            int estado = h.getResponseCode();
            InputStream in = estado < 400 ? h.getInputStream() : h.getErrorStream();
            if (in != null) {
                ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] t = new byte[8192]; int n;
                while ((n = in.read(t)) > 0) { b.write(t, 0, n); if (b.size() > 4000000) throw new IOException("respuesta muy grande"); }
                r.cuerpo = new String(b.toByteArray(), StandardCharsets.UTF_8);
            }
            r.estado = estado;
        } catch (IOException | RuntimeException e) { r.estado = 0; r.cuerpo = ""; }
        finally { ACTIVAS.remove(id); if (h != null) h.disconnect(); }
        return r;
    }

    static void cancelar(String id) { HttpURLConnection h = ACTIVAS.remove(id); if (h != null) h.disconnect(); }
}

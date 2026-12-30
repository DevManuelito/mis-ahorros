package mx.misahorros.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

public final class Principal extends Activity {
    private static final String SITIO = "app.misahorros.invalid", PERMISO = "android.permission.POST_NOTIFICATIONS";
    private static final int GUARDAR = 11, ABRIR = 12, LLAVE = 13, AVISOS = 14, FOTO = 15, CAMARA = 16, IMAGEN = 17;
    private final ExecutorService hilos = Executors.newCachedThreadPool();
    private WebView web;
    private FrameLayout marco;
    private Button candado;
    private final ArrayList<String> cola = new ArrayList<>();
    private final CancellationSignal alto = new CancellationSignal();
    private boolean abierto, pidiendo, cancelado, lista;
    private long salida;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        // Solo dura mientras vive la app: si Android la cierra, se vuelve a pedir la huella.
        Object antes = getLastNonConfigurationInstance();
        if (antes instanceof long[]) { abierto = ((long[]) antes)[0] == 1; salida = ((long[]) antes)[1]; }
        proteger(); colores();
        web = new WebView(this);
        web.setBackgroundColor(getColor(R.color.fondo));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false); s.setAllowContentAccess(false); s.setGeolocationEnabled(false);
        web.addJavascriptInterface(new Puente(), "Nativo");
        web.setWebViewClient(new Cliente());
        candado = new Button(this);
        candado.setText("Desbloquear"); candado.setVisibility(View.GONE);
        candado.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { desbloquear(); } });
        marco = new FrameLayout(this);
        marco.setBackgroundColor(getColor(R.color.fondo));
        marco.addView(web, new FrameLayout.LayoutParams(-1, -1));
        marco.addView(candado, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        setContentView(marco);
        web.loadUrl("https://" + SITIO + "/index.html");
        if (b == null && antes == null) recibir(getIntent());
        hilos.execute(new Runnable() { @Override public void run() {
            try { Aviso.revisar(getApplicationContext(), LocalDateTime.now()); } catch (Exception e) { /* se intentará en la próxima alarma */ }
            Aviso.programar(getApplicationContext());
        } });
    }

    @SuppressWarnings("deprecation")
    @Override public Object onRetainNonConfigurationInstance() { return new long[]{abierto ? 1 : 0, salida}; }
    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        colores(); marco.setBackgroundColor(getColor(R.color.fondo)); web.setBackgroundColor(getColor(R.color.fondo));
        avisarPagina("__tema", (c.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES ? "dark" : "light");
    }

    /** Barras del sistema con los colores de la app, claras u oscuras. */
    @SuppressWarnings("deprecation")
    private void colores() {
        boolean noche = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        getWindow().setStatusBarColor(getColor(R.color.banda)); getWindow().setNavigationBarColor(getColor(R.color.tarjeta));
        getWindow().getDecorView().setSystemUiVisibility(noche ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    /* bloqueo */
    private boolean conBloqueo() { return Datos.ajustes(this).getBoolean("bloqueo", false) && getSystemService(KeyguardManager.class).isDeviceSecure(); }
    private void proteger() {
        if (Datos.ajustes(this).getBoolean("bloqueo", false)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
    @Override protected void onStop() { super.onStop(); salida = SystemClock.elapsedRealtime(); }
    @Override protected void onStart() { super.onStart(); cancelado = false; if (salida > 0 && SystemClock.elapsedRealtime() - salida > 60000) abierto = false; }
    @Override protected void onResume() {
        super.onResume();
        if (abierto || !conBloqueo()) { abrirPuerta(); return; }
        web.setVisibility(View.INVISIBLE); candado.setVisibility(View.VISIBLE);
        if (!cancelado) desbloquear(); // tras cancelar no insiste solo: queda el botón
    }
    private void abrirPuerta() { abierto = true; candado.setVisibility(View.GONE); web.setVisibility(View.VISIBLE); avisarPagina("__volver"); }

    /** Huella o rostro, con el PIN del teléfono como alternativa. Si se cancela queda el botón para intentar otra vez. */
    @SuppressWarnings("deprecation")
    private void desbloquear() {
        if (pidiendo || abierto) return;
        if (!conBloqueo()) { abrirPuerta(); return; }
        pidiendo = true;
        if (Build.VERSION.SDK_INT >= 30) { pedirHuella(); return; }
        Intent i = getSystemService(KeyguardManager.class).createConfirmDeviceCredentialIntent("Mis ahorros", "Confirma que eres tú");
        if (i == null) { pidiendo = false; abrirPuerta(); } else startActivityForResult(i, LLAVE);
    }
    private void pedirHuella() {
        new BiometricPrompt.Builder(this).setTitle("Mis ahorros").setSubtitle("Confirma que eres tú")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK | BiometricManager.Authenticators.DEVICE_CREDENTIAL).build()
            .authenticate(alto, getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) { pidiendo = false; if (!isDestroyed()) abrirPuerta(); }
                @Override public void onAuthenticationError(int codigo, CharSequence m) { pidiendo = false; cancelado = codigo != BiometricPrompt.BIOMETRIC_ERROR_CANCELED; }
            });
    }

    /* archivos: se leen y escriben fuera del hilo principal, porque pueden venir de la nube */
    private File temporal() { return new File(getFilesDir(), "exportar.tmp"); }
    @Override protected void onActivityResult(int que, int res, Intent i) {
        super.onActivityResult(que, res, i);
        final Uri u = res == RESULT_OK && i != null ? i.getData() : null;
        if (que == LLAVE) { pidiendo = false; if (res == RESULT_OK) abierto = true; else cancelado = true; }
        else if (que == GUARDAR && u == null) { temporal().delete(); avisarPagina("__exportado", "no"); }
        else if (que == GUARDAR) hilos.execute(new Runnable() { @Override public void run() {
            String r = "error";
            try {
                byte[] datos;
                try (InputStream in = new FileInputStream(temporal())) { datos = leer(in, 50000000); }
                if (datos.length > 0) try (OutputStream o = getContentResolver().openOutputStream(u, "wt")) { o.write(datos); r = "ok"; }
            } catch (IOException | RuntimeException e) { r = "error"; }
            temporal().delete(); avisarPagina("__exportado", r);
        } });
        else if (que == CAMARA) { if (res == RESULT_OK) mandarImagen(Camara.FOTO); else { Camara.archivo(this).delete(); avisarPagina("__imagen", ""); } }
        else if (que == IMAGEN) { if (u != null) mandarImagen(u); else avisarPagina("__imagen", ""); }
        else if (que == FOTO && u == null) avisarPagina("__foto", "");
        else if (que == FOTO) hilos.execute(new Runnable() { @Override public void run() {
            String t;
            try { t = foto(u); } catch (IOException | RuntimeException | OutOfMemoryError e) { t = "error"; }
            avisarPagina("__foto", t);
        } });
        else if (que == ABRIR && u != null) hilos.execute(new Runnable() { @Override public void run() {
            String t;
            try (InputStream in = getContentResolver().openInputStream(u)) { t = new String(leer(in, 20000000), StandardCharsets.UTF_8); } catch (IOException | RuntimeException e) { t = "error"; }
            avisarPagina("__importado", t);
        } });
    }
    /** Abre una imagen ya girada como se tomó y sin cargarla completa si es enorme. */
    private Bitmap abrirImagen(Uri u, final int lado) throws IOException {
        if (Build.VERSION.SDK_INT >= 28) return ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), u), new ImageDecoder.OnHeaderDecodedListener() {
            @Override public void onHeaderDecoded(ImageDecoder d, ImageDecoder.ImageInfo i, ImageDecoder.Source s) {
                d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE); d.setTargetSampleSize(Math.max(1, Math.min(i.getSize().getWidth(), i.getSize().getHeight()) / lado));
            }
        });
        BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(u)) { BitmapFactory.decodeStream(in, null, o); }
        o.inSampleSize = Math.max(1, Math.min(o.outWidth, o.outHeight) / lado); o.inJustDecodeBounds = false;
        Bitmap b;
        try (InputStream in = getContentResolver().openInputStream(u)) { b = BitmapFactory.decodeStream(in, null, o); }
        if (b == null) throw new IOException("no es imagen");
        int giro = 0;
        try (InputStream in = getContentResolver().openInputStream(u)) { giro = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1); } catch (IOException e) { giro = 1; }
        int g = giro == 6 ? 90 : giro == 3 ? 180 : giro == 8 ? 270 : 0;
        if (g == 0) return b;
        Matrix m = new Matrix(); m.postRotate(g);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }
    /** Vuelve a dibujar la imagen, así no lleva ubicación ni otros datos ocultos. */
    private static String dibujar(Bitmap b, int ancho, int alto, float w, float h, int calidad) {
        Bitmap f = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888); Canvas c = new Canvas(f);
        c.drawColor(0xffffffff); c.drawBitmap(b, null, new RectF((ancho - w) / 2, (alto - h) / 2, (ancho + w) / 2, (alto + h) / 2), new Paint(Paint.FILTER_BITMAP_FLAG));
        ByteArrayOutputStream o = new ByteArrayOutputStream(); f.compress(Bitmap.CompressFormat.JPEG, calidad, o);
        return "data:image/jpeg;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
    }
    /** Portada de una meta: recortada al centro, 480 x 300. */
    private String foto(Uri u) throws IOException {
        Bitmap b = abrirImagen(u, 300); float e = Math.max(480f / b.getWidth(), 300f / b.getHeight());
        return dibujar(b, 480, 300, b.getWidth() * e, b.getHeight() * e, 74);
    }
    /** Imagen completa para los asesores: hasta 1400 px de lado, suficiente para leer un ticket. */
    private String imagen(Uri u) throws IOException {
        Bitmap b = abrirImagen(u, 1000); float e = Math.min(1f, 1400f / Math.max(b.getWidth(), b.getHeight()));
        int w = Math.max(1, Math.round(b.getWidth() * e)), h = Math.max(1, Math.round(b.getHeight() * e));
        return dibujar(b, w, h, w, h, 80);
    }
    private void mandarImagen(final Uri u) {
        hilos.execute(new Runnable() { @Override public void run() {
            String t;
            try { t = imagen(u); } catch (IOException | RuntimeException | OutOfMemoryError e) { t = "error"; }
            if (Camara.FOTO.equals(u)) Camara.archivo(Principal.this).delete();
            avisarPagina("__imagen", t);
        } });
    }
    /** Imagen compartida desde otra app. Solo se adjunta: la persona decide si la manda. */
    @SuppressWarnings("deprecation")
    private void recibir(Intent i) {
        if (i == null || !Intent.ACTION_SEND.equals(i.getAction())) return;
        Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
        if (u != null && "content".equals(u.getScheme()) && !Camara.FOTO.getAuthority().equals(u.getAuthority())) mandarImagen(u);
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); recibir(i); }

    @Override public void onRequestPermissionsResult(int que, String[] p, int[] r) { super.onRequestPermissionsResult(que, p, r); if (que == AVISOS) avisarPagina("__volver"); }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (!abierto) { moveTaskToBack(true); return; }
        web.evaluateJavascript("!!(window.__atras&&window.__atras())", new ValueCallback<String>() { @Override public void onReceiveValue(String v) { if (!"true".equals(v)) moveTaskToBack(true); } });
    }
    @Override protected void onDestroy() { alto.cancel(); hilos.shutdown(); marco.removeView(web); web.destroy(); super.onDestroy(); }

    private void avisarPagina(final String f, final String... args) {
        final StringBuilder s = new StringBuilder("window.").append(f).append("&&window.").append(f).append("(");
        for (int k = 0; k < args.length; k++) s.append(k > 0 ? "," : "").append(args[k] == null ? "null" : JSONObject.quote(args[k]));
        runOnUiThread(new Runnable() { @Override public void run() { String js = s.append(")").toString(); if (isDestroyed()) return; if (lista) web.evaluateJavascript(js, null); else cola.add(js); } });
    }
    private static byte[] leer(InputStream in, int max) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] t = new byte[8192]; int n;
        while ((n = in.read(t)) > 0) { b.write(t, 0, n); if (b.size() > max) throw new IOException("muy grande"); }
        return b.toByteArray();
    }
    private void abrirFuera(Uri u) { if ("https".equals(u.getScheme())) try { startActivity(new Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE)); } catch (ActivityNotFoundException e) { /* sin navegador */ } }

    /** Solo sirve los archivos incluidos en la app. La página no puede cargar nada de internet. */
    private final class Cliente extends WebViewClient {
        @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest q) {
            Uri u = q.getUrl(); String p = u.getPath() == null ? "" : u.getPath().replaceFirst("^/", "");
            if ("https".equals(u.getScheme()) && SITIO.equals(u.getHost()) && p.matches("[a-z0-9-]+\\.(html|css|js|woff2)")) try {
                String m = p.endsWith("html") ? "text/html" : p.endsWith("css") ? "text/css" : p.endsWith("js") ? "text/javascript" : "font/woff2";
                return new WebResourceResponse(m, p.endsWith("woff2") ? null : "utf-8", getAssets().open(p));
            } catch (IOException e) { /* no existe */ }
            return new WebResourceResponse("text/plain", "utf-8", 404, "No", null, new ByteArrayInputStream(new byte[0]));
        }
        @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest q) {
            if (SITIO.equals(q.getUrl().getHost())) return false;
            if (q.hasGesture()) abrirFuera(q.getUrl());
            return true;
        }
        @Override public void onPageFinished(WebView v, String u) { lista = true; for (String js : cola) v.evaluateJavascript(js, null); cola.clear(); }
        @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) { recreate(); return true; }
    }

    /** Lo que la página puede pedirle al teléfono. */
    private final class Puente {
        private final SharedPreferences s = Datos.ajustes(Principal.this);
        @JavascriptInterface public String cargar() { try { return Datos.leer(Principal.this); } catch (IOException e) { return "error"; } }
        @JavascriptInterface public boolean guardar(String j) { return Datos.guardar(Principal.this, j); }
        @JavascriptInterface public boolean apartar() { return Datos.apartar(Principal.this); }
        @JavascriptInterface public String estado() {
            try {
                boolean p = Build.VERSION.SDK_INT < 33 || checkSelfPermission(PERMISO) == PackageManager.PERMISSION_GRANTED;
                return new JSONObject().put("clave", !s.getString("clave", "").isEmpty()).put("avisos", Aviso.ajustes(Principal.this)).put("permiso", p)
                    .put("bloqueo", s.getBoolean("bloqueo", false)).put("seguro", getSystemService(KeyguardManager.class).isDeviceSecure()).toString();
            } catch (org.json.JSONException e) { return "{}"; }
        }
        @JavascriptInterface public void clave(String k) { s.edit().putString("clave", k.trim()).apply(); }
        @JavascriptInterface public void gemini(final String id, final String modelo, final String cuerpo) {
            final String k = s.getString("clave", "");
            hilos.execute(new Runnable() { @Override public void run() { Gemini.Respuesta r = Gemini.pedir(id, modelo, cuerpo, k); avisarPagina("__ia", id, String.valueOf(r.estado), r.cuerpo); } });
        }
        @JavascriptInterface public void cancelar(final String id) { hilos.execute(new Runnable() { @Override public void run() { Gemini.cancelar(id); } }); }
        @JavascriptInterface public void foto() { runOnUiThread(new Runnable() { @Override public void run() { pedirArchivo(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), FOTO); } }); }
        @JavascriptInterface public void imagen(final boolean camara) {
            runOnUiThread(new Runnable() { @Override public void run() {
                if (!camara) { pedirArchivo(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), IMAGEN); return; }
                Camara.archivo(Principal.this).delete();
                Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, Camara.FOTO).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                i.setClipData(ClipData.newRawUri("foto", Camara.FOTO));
                try { startActivityForResult(i, CAMARA); } catch (ActivityNotFoundException | SecurityException e) { avisarPagina("__imagen", "sincamara"); }
            } });
        }
        @JavascriptInterface public void avisos(String json) {
            JSONObject n;
            try { n = new JSONObject(json); } catch (org.json.JSONException e) { return; }
            boolean si = n.optBoolean("on");
            SharedPreferences.Editor e = s.edit().putString("avisos", n.toString());
            if (si && !Aviso.ajustes(Principal.this).optBoolean("on")) e.remove("visto").remove("visto2"); // empieza a contar desde hoy
            e.commit();
            Aviso.programar(getApplicationContext());
            if (si && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(PERMISO) != PackageManager.PERMISSION_GRANTED)
                runOnUiThread(new Runnable() { @Override public void run() { requestPermissions(new String[]{PERMISO}, AVISOS); } });
        }
        @JavascriptInterface public void probarAviso() { Aviso.notificar(Principal.this, 2, "Prueba", "Así llegarán tus recordatorios."); }
        @JavascriptInterface public void bloqueo(boolean si) { s.edit().putBoolean("bloqueo", si).commit(); runOnUiThread(new Runnable() { @Override public void run() { abierto = true; proteger(); } }); }
        @JavascriptInterface public void copiar(final String t) { runOnUiThread(new Runnable() { @Override public void run() { getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Mis ahorros", t)); } }); }
        @JavascriptInterface public void abrir(final String u) { runOnUiThread(new Runnable() { @Override public void run() { abrirFuera(Uri.parse(u)); } }); }
        @JavascriptInterface public void exportar(final String nombre, final String tipo, final String datos) {
            try (OutputStream o = new FileOutputStream(temporal())) { o.write(datos.getBytes(StandardCharsets.UTF_8)); } catch (IOException e) { avisarPagina("__exportado", "error"); return; }
            runOnUiThread(new Runnable() { @Override public void run() { pedirArchivo(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(tipo).putExtra(Intent.EXTRA_TITLE, nombre), GUARDAR); } });
        }
        @JavascriptInterface public void importar() { runOnUiThread(new Runnable() { @Override public void run() { pedirArchivo(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"), ABRIR); } }); }
    }
    private void pedirArchivo(Intent i, int que) { try { startActivityForResult(i.addCategory(Intent.CATEGORY_OPENABLE), que); } catch (ActivityNotFoundException e) { avisarPagina(que == FOTO ? "__foto" : que == IMAGEN ? "__imagen" : "__exportado", "error"); } }
}

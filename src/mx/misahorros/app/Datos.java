package mx.misahorros.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Archivo privado de la app con los ahorros. Se reemplaza completo o no se toca. */
final class Datos {
    private Datos() {}

    private static File archivo(Context c) { return new File(c.getFilesDir(), "ahorros.json"); }

    static synchronized String leer(Context c) throws IOException {
        AtomicFile a = new AtomicFile(archivo(c));
        try { return new String(a.readFully(), StandardCharsets.UTF_8); }
        catch (java.io.FileNotFoundException e) { return ""; }
    }

    static synchronized boolean guardar(Context c, String json) {
        AtomicFile a = new AtomicFile(archivo(c));
        FileOutputStream o = null;
        try { o = a.startWrite(); o.write(json.getBytes(StandardCharsets.UTF_8)); a.finishWrite(o); return true; }
        catch (IOException e) { if (o != null) a.failWrite(o); return false; }
    }

    /** Si el archivo no se puede leer se conserva una copia antes de empezar de cero. */
    static synchronized boolean apartar(Context c) {
        return archivo(c).renameTo(new File(c.getFilesDir(), "ahorros-danado-" + System.currentTimeMillis() + ".json"));
    }

    static SharedPreferences ajustes(Context c) { return c.getSharedPreferences("ajustes", Context.MODE_PRIVATE); }
}

package mx.misahorros.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileNotFoundException;

/** Presta un solo archivo privado para que la app de cámara escriba ahí la foto. Se borra en cuanto se lee. */
public final class Camara extends ContentProvider {
    static final Uri FOTO = Uri.parse("content://mx.misahorros.app.camara/foto.jpg");
    static File archivo(Context c) { return new File(c.getFilesDir(), "camara.jpg"); }

    @Override public boolean onCreate() { return true; }
    @Override public ParcelFileDescriptor openFile(Uri u, String modo) throws FileNotFoundException {
        if (!FOTO.equals(u)) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(archivo(getContext()), ParcelFileDescriptor.parseMode(modo));
    }
    @Override public String getType(Uri u) { return "image/jpeg"; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}

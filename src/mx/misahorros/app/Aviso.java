package mx.misahorros.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONException;
import org.json.JSONObject;

/** Revisa en la mañana y en la noche, con la app cerrada, si hay algo que avisar. Si el teléfono estaba apagado, revisa al encender. */
public final class Aviso extends BroadcastReceiver {
    static final String REVISAR = "mx.misahorros.app.REVISAR";

    @Override public void onReceive(Context c, Intent i) {
        try { revisar(c, LocalDateTime.now()); } catch (Exception e) { /* sin datos legibles no hay nada que avisar */ }
        programar(c);
    }

    /** Preferencias de avisos. La versión 1 solo guardaba "aviso" y "hora". */
    static JSONObject ajustes(Context c) {
        SharedPreferences s = Datos.ajustes(c);
        try {
            String j = s.getString("avisos", null);
            if (j != null) return new JSONObject(j);
            return new JSONObject().put("on", s.getBoolean("aviso", false)).put("h1", s.getInt("hora", 9)).put("h2", 20);
        } catch (JSONException e) { return new JSONObject(); }
    }

    static void programar(Context c) {
        JSONObject a = ajustes(c);
        alarma(c, 1, a.optBoolean("on"), a.optInt("h1", 9));
        alarma(c, 3, a.optBoolean("on"), a.optInt("h2", 20));
    }
    private static void alarma(Context c, int id, boolean on, int hora) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent p = PendingIntent.getBroadcast(c, id, new Intent(c, Aviso.class).setAction(REVISAR), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.cancel(p);
        if (!on) return;
        long ms = Calculo.siguiente(LocalDateTime.now(), hora).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        // Antes de Android 12 la alarma inexacta podía atrasarse horas, y la exacta no pide permiso.
        if (Build.VERSION.SDK_INT < 31) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, p);
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, p);
    }

    private static LocalDate visto(SharedPreferences s, String k, LocalDate dia, LocalDate hoy) {
        LocalDate v = LocalDate.parse(s.getString(k, dia.minusDays(1).toString()));
        return v.isAfter(hoy) ? dia.minusDays(1) : v; // reloj atrasado
    }
    static synchronized void revisar(Context c, LocalDateTime ahora) throws Exception {
        SharedPreferences s = Datos.ajustes(c);
        JSONObject a = ajustes(c);
        // Sin permiso no se marca nada como visto: se avisa cuando la persona lo active.
        if (!a.optBoolean("on") || !c.getSystemService(NotificationManager.class).areNotificationsEnabled()) return;
        LocalDate hoy = ahora.toLocalDate(), d1 = Calculo.debido(ahora, a.optInt("h1", 9)), d2 = Calculo.debido(ahora, a.optInt("h2", 20)), v1 = visto(s, "visto", d1, hoy), v2 = visto(s, "visto2", d2, hoy);
        if (!v1.isBefore(d1) && !v2.isBefore(d2)) return;
        String json = Datos.leer(c);
        List<Calculo.Mensaje> L = new ArrayList<>();
        Set<String> metas = new HashSet<>(s.getStringSet("metas", new HashSet<String>()));
        if (!json.isEmpty()) {
            JSONObject d = new JSONObject(json);
            if (v1.isBefore(d1)) L.addAll(Calculo.manana(d, a, v1, d1, hoy, metas));
            if (v2.isBefore(d2)) L.addAll(Calculo.noche(d, a, d2, hoy));
        }
        // Si la alarma de la mañana llegó hasta la noche, basta con un aviso sobre el ahorro de hoy.
        for (Calculo.Mensaje m : new ArrayList<>(L)) if (m.id == 2) for (Calculo.Mensaje o : new ArrayList<>(L)) if (o.id == 1) L.remove(o);
        // Los avisos de presupuesto de otros meses ya no hacen falta.
        for (String m : new ArrayList<>(metas)) if (m.startsWith("pres:") && !m.startsWith("pres:" + java.time.YearMonth.from(hoy)) && !m.startsWith("pres:" + java.time.YearMonth.from(d1))) metas.remove(m);
        // Con el bloqueo activo, ni cantidades ni textos aparecen en la pantalla del teléfono.
        boolean reservado = s.getBoolean("bloqueo", false);
        for (Calculo.Mensaje m : L) notificar(c, m.id, reservado ? "Mis ahorros" : m.titulo, reservado ? m.reservado : m.texto);
        s.edit().putString("visto", d1.isAfter(v1) ? d1.toString() : v1.toString()).putString("visto2", d2.isAfter(v2) ? d2.toString() : v2.toString()).putStringSet("metas", metas).commit();
    }

    static void notificar(Context c, int id, String titulo, String texto) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("avisos", "Recordatorios de ahorro", NotificationManager.IMPORTANCE_DEFAULT));
        Intent abrir = new Intent(c, Principal.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        nm.notify(id, new Notification.Builder(c, "avisos").setSmallIcon(R.drawable.aviso).setColor(0xff1d7a4c).setContentTitle(titulo).setContentText(texto).setStyle(new Notification.BigTextStyle().bigText(texto))
            .setAutoCancel(true).setContentIntent(PendingIntent.getActivity(c, 2, abrir, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)).build());
    }
}

package mx.misahorros.app;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Decide qué avisar con la app cerrada. No usa nada del teléfono, para poder probarlo. */
final class Calculo {
    static final class Mensaje {
        final int id; final String titulo, texto, reservado;
        Mensaje(int id, String titulo, String texto, String reservado) { this.id = id; this.titulo = titulo; this.texto = texto; this.reservado = reservado; }
        @Override public String toString() { return id + ":" + texto; }
    }
    private static final String[] MES = {"enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre"};
    private static final double[] FABRICA = {50, 120, 120, 120, 120, 50, 50}; // domingo a sábado, igual que en calculos.js
    private Calculo() {}

    static String pesos(double v) {
        NumberFormat f = NumberFormat.getCurrencyInstance(new Locale("es", "MX"));
        if (Math.abs(v - Math.rint(v)) < 0.005) f.setMaximumFractionDigits(0);
        return "$" + f.format(v).replaceAll("[^0-9.,]", "");
    }
    private static LocalDate fecha(String s) { try { return LocalDate.parse(s); } catch (DateTimeParseException e) { return null; } }

    /** El último día cuya hora de aviso ya pasó: si una alarma llega después de medianoche, sigue contando el día anterior. */
    static LocalDate debido(LocalDateTime ahora, int hora) { return ahora.getHour() < hora ? ahora.toLocalDate().minusDays(1) : ahora.toLocalDate(); }
    static LocalDateTime siguiente(LocalDateTime ahora, int hora) { LocalDateTime t = ahora.toLocalDate().atTime(hora, 0); return t.isAfter(ahora) ? t : t.plusDays(1); }

    static double toca(JSONObject d, LocalDate dia) {
        JSONObject c = d.optJSONObject("cfg"); int i = dia.getDayOfWeek().getValue() % 7;
        JSONArray p = c == null ? null : c.optJSONArray("plan");
        if (p != null && p.length() == 7) return Math.max(0, p.optDouble(i, 0));
        double w = c == null ? 480 : c.optDouble("weekly", 480);
        return w == 480 ? FABRICA[i] : Math.max(0, Math.round(w / 7 * 100) / 100.0);
    }
    /** Lo ahorrado entre dos fechas, sin contar saldos iniciales ni traspasos. Si dias no es null, junta los días con ahorro. */
    static double ahorrado(JSONObject d, LocalDate desde, LocalDate hasta, Set<LocalDate> dias) {
        JSONObject M = d.optJSONObject("movs"); double s = 0;
        if (M != null) for (Iterator<String> i = M.keys(); i.hasNext();) {
            JSONObject m = M.optJSONObject(i.next());
            if (m == null || !"dep".equals(m.optString("t")) || m.has("x") || m.optInt("ini") == 1) continue;
            LocalDate f = fecha(m.optString("d"));
            if (f != null && !f.isBefore(desde) && !f.isAfter(hasta)) { s += m.optDouble("amt", 0); if (dias != null) dias.add(f); }
        }
        return s;
    }
    private static double flujo(JSONObject d, String tipo, YearMonth mes) {
        JSONObject F = d.optJSONObject("flujo"); double s = 0;
        if (F != null) for (Iterator<String> i = F.keys(); i.hasNext();) {
            JSONObject m = F.optJSONObject(i.next()); LocalDate f = m == null ? null : fecha(m.optString("d"));
            if (f != null && tipo.equals(m.optString("t")) && YearMonth.from(f).equals(mes)) s += m.optDouble("amt", 0);
        }
        return s;
    }
    private static boolean quiere(JSONObject a, String k) { return a.optBoolean(k, true); }

    /** Avisos de la mañana para los días después de visto y hasta dia. metas guarda cuáles ya se anunciaron. */
    static List<Mensaje> manana(JSONObject d, JSONObject a, LocalDate visto, LocalDate dia, LocalDate hoy, Set<String> metas) {
        List<Mensaje> r = new ArrayList<>();
        JSONObject libres = d.optJSONObject("dias"), nota = d.optJSONObject("nota"), pots = d.optJSONObject("pots");
        boolean hayMetas = pots != null && pots.length() > 0;
        if (visto.isBefore(dia.minusDays(40))) visto = dia.minusDays(40);
        if (quiere(a, "diario") && hayMetas && dia.equals(hoy) && (libres == null || !libres.has(dia.toString()))) {
            double q = toca(d, dia) - ahorrado(d, dia, dia, null);
            if (q > 0.004) r.add(new Mensaje(1, "Tu ahorro de hoy", "Hoy toca apartar " + pesos(q) + ".", "Abre la app para ver cuánto toca hoy."));
        }
        boolean lunes = false, primero = false, consejo = false; int cada = a.optInt("consejos", 3);
        for (LocalDate x = visto.plusDays(1); !x.isAfter(dia); x = x.plusDays(1)) {
            if (x.getDayOfWeek().getValue() == 1) lunes = true;
            if (x.getDayOfMonth() == 1) primero = true;
            if (cada > 0 && x.toEpochDay() % cada == 0) consejo = true;
        }
        if (lunes && hayMetas && quiere(a, "semanal")) {
            LocalDate fin = dia.minusDays(dia.getDayOfWeek().getValue()), ini = fin.minusDays(6); Set<LocalDate> dias = new HashSet<>(); double s = ahorrado(d, ini, fin, dias), plan = 0;
            for (int k = 0; k < 7; k++) plan += toca(d, ini.plusDays(k));
            r.add(new Mensaje(3, "Resumen de tu semana", s <= 0 ? "Semana nueva, cuenta nueva. Empieza hoy con lo que puedas." : "Apartaste " + pesos(s) + " en " + dias.size() + (dias.size() == 1 ? " día" : " días") + (s >= plan - 0.004 ? ". ¡Completaste tu plan!" : ". Tu plan era de " + pesos(plan) + ". Esta semana sigues."), "Tu resumen de la semana está listo."));
        }
        if (primero && hayMetas && quiere(a, "mensual")) {
            YearMonth m = YearMonth.from(dia).minusMonths(1); double in = flujo(d, "in", m), out = flujo(d, "out", m);
            r.add(new Mensaje(4, "Resumen de " + MES[m.getMonthValue() - 1], "Apartaste " + pesos(ahorrado(d, m.atDay(1), m.atEndOfMonth(), null)) + "." + (in + out > 0 ? " Ganaste " + pesos(in) + " y gastaste " + pesos(out) + "." : "") + " Buen momento para guardar un respaldo.", "Tu resumen del mes está listo. Guarda un respaldo."));
        }
        JSONArray M = nota == null ? null : nota.optJSONArray("metas");
        if (M != null && quiere(a, "metas")) for (int k = 0; k < M.length(); k++) {
            JSONObject m = M.optJSONObject(k); if (m == null) continue; int p = m.optInt("p"); String i = m.optString("id"), n = m.optString("n");
            if (p >= 100) { if (metas.add(i + ":100")) { metas.add(i + ":90"); r.add(new Mensaje(200 + k, "¡Meta cumplida!", "Completaste \"" + n + "\". Felicidades por tu constancia.", "Completaste una de tus metas. ¡Felicidades!")); } }
            else if (p >= 90) { if (metas.add(i + ":90")) r.add(new Mensaje(200 + k, "Ya casi llegas", "\"" + n + "\" va al " + p + "%. Falta muy poco.", "Una de tus metas está por completarse.")); }
        }
        if (quiere(a, "cetes")) {
            JSONObject L = d.optJSONObject("cetes"); double s = 0; int n = 0;
            if (L != null) for (Iterator<String> i = L.keys(); i.hasNext();) {
                JSONObject c = L.optJSONObject(i.next()); LocalDate v = c == null ? null : fecha(c.optString("v"));
                if (v != null && c.optString("est").isEmpty() && v.isAfter(visto) && !v.isAfter(dia)) { s += c.optDouble("amt", 0); n++; }
            }
            if (n > 0) r.add(new Mensaje(6, n == 1 ? "Vence tu compra de CETES" : "Vencen " + n + " compras de CETES", "Son " + pesos(s) + ". Revisa Cetesdirecto y anota si se reinvirtió o lo sacaste.", "Tienes CETES que vencen. Abre la app para anotar qué pasó."));
        }
        JSONArray B = nota == null ? null : nota.optJSONArray("pres");
        if (B != null && quiere(a, "presupuesto")) for (int k = 0; k < B.length(); k++) {
            JSONObject b = B.optJSONObject(k); if (b == null || !b.optString("mes").equals(YearMonth.from(dia).toString())) continue;
            int p = b.optInt("p"); String c = b.optString("c"), i = "pres:" + b.optString("mes") + ":" + c;
            if (p > 100 ? metas.add(i + ":100") : p >= 80 && !metas.contains(i + ":100") && metas.add(i + ":80"))
                r.add(new Mensaje(300 + k, "Tu presupuesto de " + c.toLowerCase(new Locale("es", "MX")), p > 100 ? "Ya pasaste tu límite del mes. Decide si lo ajustas o frenas un poco." : "Ya usaste " + p + "% de tu límite del mes.", "Uno de tus límites del mes está por llenarse."));
        }
        if (quiere(a, "propios")) { int k = 0; for (String t : recordatorios(d, visto, dia)) if (k < 10) r.add(new Mensaje(100 + k++, "Recordatorio", t, "Tienes un recordatorio en tu app.")); }
        JSONArray T = nota == null ? null : nota.optJSONArray("tips");
        if (consejo && T != null && T.length() > 0) { String t = T.optString((int) (dia.toEpochDay() / Math.max(1, cada) % T.length())); r.add(new Mensaje(5, "Consejo de ahorro", t, "Tienes un consejo nuevo en tu app.")); }
        return r;
    }

    /** Aviso de la noche: solo si hoy tocaba y no hay nada anotado. */
    static List<Mensaje> noche(JSONObject d, JSONObject a, LocalDate dia, LocalDate hoy) {
        List<Mensaje> r = new ArrayList<>(); JSONObject libres = d.optJSONObject("dias"), pots = d.optJSONObject("pots");
        if (quiere(a, "semanal") && dia.equals(hoy) && dia.getDayOfWeek().getValue() == 7 && pots != null && pots.length() > 0 && (d.optJSONObject("sems") == null || !d.optJSONObject("sems").has(dia.minusDays(6).toString())) && ahorrado(d, LocalDate.MIN, dia, null) > 0) {
            // Un solo aviso de hábito por noche: el cierre ya invita a anotar lo de hoy.
            r.add(new Mensaje(2, "Cierra tu semana", "Anota lo de hoy y cuéntame cómo te fue. Toma un minuto.", "Cierra tu semana en un minuto."));
            return r;
        }
        if (quiere(a, "falta") && pots != null && pots.length() > 0 && dia.equals(hoy) && toca(d, dia) > 0 && ahorrado(d, dia, dia, null) <= 0 && (libres == null || !libres.has(dia.toString())))
            r.add(new Mensaje(2, "¿Apartaste algo hoy?", "Anótalo antes de dormir. Si hoy no se pudo, márcalo como descanso y mañana sigues.", "Abre la app para anotar tu día."));
        return r;
    }

    /** Textos de los recordatorios propios que vencieron después de visto y hasta hoy. */
    static List<String> recordatorios(JSONObject d, LocalDate visto, LocalDate hoy) {
        List<String> r = new ArrayList<>(); JSONObject a = d.optJSONObject("rems");
        if (a != null) for (Iterator<String> i = a.keys(); i.hasNext();) {
            JSONObject o = a.optJSONObject(i.next()); LocalDate f = o == null ? null : fecha(o.optString("d"));
            if (f == null) continue;
            if ("mes".equals(o.optString("rep")) && f.isBefore(hoy)) {
                int dd = f.getDayOfMonth(); YearMonth m = YearMonth.from(hoy); f = m.atDay(Math.min(dd, m.lengthOfMonth()));
                if (f.isAfter(hoy)) { m = m.minusMonths(1); f = m.atDay(Math.min(dd, m.lengthOfMonth())); }
            }
            if (f.isAfter(visto) && !f.isAfter(hoy)) r.add(o.optString("txt"));
        }
        return r;
    }
}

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
        JSONObject c = d.optJSONObject("cfg"), r = c == null ? null : c.optJSONObject("ritmo"); int i = dia.getDayOfWeek().getValue() % 7;
        if (r != null && r.optDouble("amt", 0) > 0) return cae(r, dia) ? r.optDouble("amt", 0) : 0;
        JSONArray p = c == null ? null : c.optJSONArray("plan");
        if (p != null && p.length() == 7) return Math.max(0, p.optDouble(i, 0));
        double w = c == null ? 480 : c.optDouble("weekly", 480);
        return w == 480 ? 0 : Math.max(0, Math.round(w / 7 * 100) / 100.0); // 480 era el valor de fábrica: sin plan propio no hay aviso
    }
    static double tocaEntre(JSONObject d, LocalDate a, int dias) { double s = 0; for (int k = 0; k < dias; k++) s += toca(d, a.plusDays(k)); return s; }
    /** Mismas reglas que cae() en calculos.js: sem y cat cuentan 7 y 14 días desde la primera; quin es el 15 y el último día; mes se ajusta a los meses cortos. */
    static boolean cae(JSONObject r, LocalDate x) {
        LocalDate desde = fecha(r.optString("desde")); int n = x.getDayOfMonth(), u = x.lengthOfMonth(); String t = r.optString("t");
        if (desde != null && x.isBefore(desde)) return false;
        if (t.equals("quin")) return n == 15 || n == u;
        if (t.equals("mes")) return n == Math.min(r.optInt("dia") > 0 ? r.optInt("dia") : desde != null ? desde.getDayOfMonth() : 1, u);
        return desde != null && (x.toEpochDay() - desde.toEpochDay()) % (t.equals("cat") ? 14 : 7) == 0;
    }
    /** Cuánto toca de la compra automática ese día; 0 si no toca, si ya se anotó o si la persona dijo que no se hizo. */
    static double cargo(JSONObject d, LocalDate x) {
        JSONObject c = d.optJSONObject("cfg"), k = c == null ? null : c.optJSONObject("cargo"), L = d.optJSONObject("cetes");
        if (k == null || fecha(k.optString("desde")) == null || !cae(k, x)) return 0;
        JSONArray no = k.optJSONArray("no"); if (no != null) for (int i = 0; i < no.length(); i++) if (x.toString().equals(no.optString(i))) return 0;
        if (L != null) for (Iterator<String> i = L.keys(); i.hasNext();) { JSONObject o = L.optJSONObject(i.next()); if (o != null && x.toString().equals(o.optString("cg"))) return 0; }
        return Math.max(0, k.optDouble("amt", 0));
    }
    /** Lo que calculó la app para cada compra abierta: m lo que se metió, g la ganancia y r lo que se recibe. */
    private static JSONObject venta(JSONObject nota, String id) {
        JSONArray V = nota == null ? null : nota.optJSONArray("ven");
        if (V != null) for (int k = 0; k < V.length(); k++) { JSONObject v = V.optJSONObject(k); if (v != null && id.equals(v.optString("id"))) return v; }
        return null;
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
            LocalDate fin = dia.minusDays(dia.getDayOfWeek().getValue()), ini = fin.minusDays(6); Set<LocalDate> dias = new HashSet<>(); double s = ahorrado(d, ini, fin, dias), plan = tocaEntre(d, ini, 7);
            if (s > 0 || plan > 0) r.add(new Mensaje(3, "Resumen de tu semana", s <= 0 ? "Semana nueva, cuenta nueva. Empieza hoy con lo que puedas." : "Apartaste " + pesos(s) + " en " + dias.size() + (dias.size() == 1 ? " día" : " días") + (plan <= 0 ? "." : s >= plan - 0.004 ? ". ¡Completaste tu plan!" : ". Tu plan era de " + pesos(plan) + ". Esta semana sigues."), "Tu resumen de la semana está listo."));
        }
        if (primero && hayMetas && quiere(a, "mensual")) {
            YearMonth m = YearMonth.from(dia).minusMonths(1); double in = flujo(d, "in", m), out = flujo(d, "out", m), ce = nota == null || nota.optJSONObject("cet") == null ? 0 : nota.optJSONObject("cet").optDouble(m.toString(), 0);
            r.add(new Mensaje(4, "Resumen de " + MES[m.getMonthValue() - 1], "Apartaste " + pesos(ahorrado(d, m.atDay(1), m.atEndOfMonth(), null)) + "." + (ce > 0 ? " Metiste " + pesos(ce) + " a CETES." : "") + (in + out > 0 ? " Ganaste " + pesos(in) + " y gastaste " + pesos(out) + "." : "") + " Buen momento para guardar un respaldo.", "Tu resumen del mes está listo. Guarda un respaldo."));
        }
        JSONArray M = nota == null ? null : nota.optJSONArray("metas");
        if (M != null && quiere(a, "metas")) for (int k = 0; k < M.length(); k++) {
            JSONObject m = M.optJSONObject(k); if (m == null) continue; int p = m.optInt("p"); String i = m.optString("id"), n = m.optString("n");
            if (p >= 100) { if (metas.add(i + ":100")) { metas.add(i + ":90"); r.add(new Mensaje(200 + k, "¡Meta cumplida!", "Completaste \"" + n + "\". Felicidades por tu constancia.", "Completaste una de tus metas. ¡Felicidades!")); } }
            else if (p >= 90) { if (metas.add(i + ":90")) r.add(new Mensaje(200 + k, "Ya casi llegas", "\"" + n + "\" va al " + p + "%. Falta muy poco.", "Una de tus metas está por completarse.")); }
        }
        if (quiere(a, "cargo") && dia.equals(hoy)) {
            double q = cargo(d, dia.plusDays(1));
            if (q > 0) r.add(new Mensaje(7, "Mañana es tu compra de CETES", "Son " + pesos(q) + ". Revisa que el dinero esté en tu banco.", "Mañana tienes una compra. Revisa que el dinero esté en tu banco."));
        }
        JSONObject L = d.optJSONObject("cetes"); double met = 0, gan = 0, rec = 0, pronto = 0; int n = 0, n7 = 0; LocalDate f7 = null; boolean todos = true;
        if (L != null) for (Iterator<String> i = L.keys(); i.hasNext();) {
            String id = i.next(); JSONObject c = L.optJSONObject(id), v = venta(nota, id); LocalDate f = c == null ? null : fecha(c.optString("v")), de = c == null ? null : fecha(c.optString("d"));
            if (f == null || !c.optString("est").isEmpty()) continue;
            if (f.isAfter(visto) && !f.isAfter(dia)) { n++; if (v == null) { todos = false; met += c.optDouble("amt", 0); } else { met += v.optDouble("m"); gan += v.optDouble("g"); rec += v.optDouble("r"); } }
            // Una semana antes alcanza de sobra para cambiar la reinversión en Cetesdirecto, que pide varios días hábiles.
            LocalDate s7 = f.minusDays(7);
            if (s7.isAfter(visto) && !s7.isAfter(dia) && f.isAfter(dia) && (de == null || !s7.isBefore(de))) { n7++; pronto += v == null ? c.optDouble("amt", 0) : v.optDouble("r"); if (f7 == null || f.isBefore(f7)) f7 = f; }
        }
        if (n > 0 && quiere(a, "cetes")) r.add(new Mensaje(6, n == 1 ? "Venció tu compra de CETES" : "Vencieron " + n + " compras de CETES", todos ? "Se invirtieron " + pesos(met) + ", ganaste cerca de " + pesos(gan) + " y recibes " + pesos(rec) + ". ¿Reinvertir o retirar?" : "Son " + pesos(met) + ". ¿Reinvertir o retirar? Anótalo en la app.", "Tienes CETES que vencieron. Abre la app para decidir."));
        if (n7 > 0 && quiere(a, "decide")) r.add(new Mensaje(8, "Pronto vencen tus CETES", "El " + f7.getDayOfMonth() + " de " + MES[f7.getMonthValue() - 1] + " recibes cerca de " + pesos(pronto) + ". Si lo quieres retirar, revisa con tiempo que la reinversión esté apagada en Cetesdirecto.", "Pronto vence una compra. Abre la app para decidir con tiempo."));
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

    /** Avisos de la noche: si hoy tocaba compra automática o ahorro y no hay nada anotado. */
    static List<Mensaje> noche(JSONObject d, JSONObject a, LocalDate dia, LocalDate hoy) {
        List<Mensaje> r = new ArrayList<>(); JSONObject libres = d.optJSONObject("dias"), pots = d.optJSONObject("pots");
        double q = dia.equals(hoy) && quiere(a, "cargo") ? cargo(d, dia) : 0;
        if (q > 0) r.add(new Mensaje(7, "¿Ya se hizo tu compra de CETES?", "Hoy tocaban " + pesos(q) + ". Revísalo en tu banco y anótalo en la app.", "Hoy tocaba una compra. Abre la app para anotarla."));
        if (quiere(a, "semanal") && dia.equals(hoy) && dia.getDayOfWeek().getValue() == 7 && pots != null && pots.length() > 0 && (d.optJSONObject("sems") == null || !d.optJSONObject("sems").has(dia.minusDays(6).toString())) && ahorrado(d, LocalDate.MIN, dia, null) > 0 && tocaEntre(d, dia.minusDays(6), 7) > 0) {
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
            String rep = o.optString("rep");
            if (!rep.isEmpty() && f.isBefore(hoy)) { // la última vez que tocó, sin pasar de hoy
                int dd = f.getDayOfMonth();
                if (rep.equals("sem")) f = hoy.minusDays((hoy.toEpochDay() - f.toEpochDay()) % 7);
                else if (rep.equals("mes")) { YearMonth m = YearMonth.from(hoy); f = m.atDay(Math.min(dd, m.lengthOfMonth())); if (f.isAfter(hoy)) { m = m.minusMonths(1); f = m.atDay(Math.min(dd, m.lengthOfMonth())); } }
                else if (rep.equals("año")) { YearMonth m = YearMonth.of(hoy.getYear(), f.getMonthValue()); f = m.atDay(Math.min(dd, m.lengthOfMonth())); if (f.isAfter(hoy)) { m = m.minusYears(1); f = m.atDay(Math.min(dd, m.lengthOfMonth())); } }
            }
            if (f.isAfter(visto) && !f.isAfter(hoy)) r.add(o.optString("txt"));
        }
        return r;
    }
}

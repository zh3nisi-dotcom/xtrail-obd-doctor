package kz.obdfuel;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Read-only scan of diagnostic modules over 11-bit CAN using an ELM327.
 * For every candidate request ID sends UDS 19 02 FF (ReadDTCInformation by status mask);
 * if the module rejects it, falls back to Nissan KWP-on-CAN 18 02 FF 00 (ReadDTCByStatus).
 * Never sends clear/write/routine services.
 */
public class ModuleScanner {

    public interface Link { String cmd(String c, long timeoutMs) throws IOException; }

    public interface Progress { void onProgress(int done, int total, String note); boolean cancelled(); }

    public static class Dtc {
        public final String code, status;
        public final boolean active, confirmed, pending;
        Dtc(String code, String status, boolean active, boolean confirmed, boolean pending) {
            this.code = code; this.status = status; this.active = active; this.confirmed = confirmed; this.pending = pending;
        }
    }

    public static class Module {
        public final int reqId; public int respId; public String name; public String protocol = "";
        public final List<Dtc> dtcs = new ArrayList<>();
        public String error;
        Module(int req) { reqId = req; }
    }

    /** Candidate physical request IDs: Nissan/Renault-style 0x700–0x75F plus OBD engine/transmission IDs. */
    public static List<Integer> candidates() {
        List<Integer> l = new ArrayList<>();
        for (int i = 0x7E0; i <= 0x7E7; i++) l.add(i);
        for (int i = 0x740; i <= 0x75F; i++) l.add(i);
        for (int i = 0x700; i < 0x740; i++) l.add(i);
        return l;
    }

    public static String guessName(int req) {
        switch (req) {
            case 0x7E0: return "Двигатель (ECM)";
            case 0x7E1: return "Вариатор (TCM)";
            case 0x740: return "ABS/VDC (вероятно)";
            case 0x742: return "Электроусилитель руля (вероятно)";
            case 0x743: return "Комбинация приборов (вероятно)";
            case 0x745: return "Кузовной блок BCM (вероятно)";
            case 0x752: return "Подушки безопасности SRS (вероятно)";
            default: return String.format(Locale.US, "Блок 0x%03X", req);
        }
    }

    // ---------------------------------------------------------------- scan

    public static List<Module> scan(Link elm, Progress p) throws IOException {
        // diagnostic-friendly setup: headers on, accept only IDs 0x700-0x7FF, short timeout
        elm.cmd("ATH1", 1000);
        elm.cmd("ATS0", 1000);
        elm.cmd("ATCAF1", 1000);
        elm.cmd("ATCF700", 1000);
        elm.cmd("ATCM700", 1000);
        elm.cmd("ATST32", 1000);       // 50 * 4 ms = 200 ms
        elm.cmd("ATFCSD300000", 1000); // flow control: CTS, BS=0, STmin=0
        elm.cmd("ATFCSM1", 1000);

        List<Module> found = new ArrayList<>();
        List<Integer> ids = candidates();
        List<Integer> responders = new ArrayList<>();
        try {
            for (int k = 0; k < ids.size(); k++) {
                if (p != null && p.cancelled()) break;
                int req = ids.get(k);
                if (responders.contains(req)) continue;
                if (p != null) p.onProgress(k, ids.size(), String.format(Locale.US, "0x%03X… найдено блоков: %d", req, found.size()));
                Module m = probe(elm, req);
                if (m != null) {
                    found.add(m);
                    responders.add(m.respId);
                }
            }
        } finally {
            restore(elm);
        }
        if (p != null) p.onProgress(ids.size(), ids.size(), "Готово");
        return found;
    }

    private static void restore(Link elm) {
        try {
            elm.cmd("ATFCSM0", 1000);
            elm.cmd("ATAR", 1000);   // automatic receive (clears CF/CM/CRA)
            elm.cmd("ATST32", 1000);
            elm.cmd("ATH0", 1000);
            elm.cmd("ATSH7DF", 1000);
        } catch (IOException ignored) { }
    }

    static Module probe(Link elm, int req) throws IOException {
        String id = String.format(Locale.US, "%03X", req);
        elm.cmd("ATSH" + id, 1000);
        elm.cmd("ATFCSH" + id, 1000);
        Map<Integer, List<int[]>> r = parse(elm.cmd("1902FF", 3000));
        if (r.isEmpty()) return null;
        if (pending(r, 0x19)) r = parse(slow(elm, "1902FF"));
        Map.Entry<Integer, List<int[]>> e = pick(r);
        if (e == null) return null;
        Module m = new Module(req);
        m.respId = e.getKey();
        m.name = guessName(req);
        int[] msg = last(e.getValue());
        if (msg.length >= 3 && msg[0] == 0x59 && msg[1] == 0x02) {
            m.protocol = "UDS";
            parseUds(msg, m.dtcs);
            return m;
        }
        // negative response or unsupported -> try KWP2000 18
        Map<Integer, List<int[]>> r2 = parse(elm.cmd("1802FF00", 3000));
        if (pending(r2, 0x18)) r2 = parse(slow(elm, "1802FF00"));
        List<int[]> l2 = r2.get(m.respId);
        int[] msg2 = l2 == null ? null : last(l2);
        if (msg2 != null && msg2.length >= 2 && msg2[0] == 0x58) {
            m.protocol = "KWP";
            parseKwp(msg2, m.dtcs);
        } else {
            m.protocol = "?";
            m.error = "Блок ответил, но не поддерживает чтение ошибок этими запросами (" + hex(msg) + ")";
        }
        return m;
    }

    private static String slow(Link elm, String c) throws IOException {
        elm.cmd("ATSTFF", 1000); // ~1 s per frame wait for "response pending"
        try { return elm.cmd(c, 6000); } finally { elm.cmd("ATST32", 1000); }
    }

    private static boolean pending(Map<Integer, List<int[]>> r, int sid) {
        for (List<int[]> l : r.values()) {
            int[] m = last(l);
            if (m.length >= 3 && m[0] == 0x7F && m[1] == sid && m[2] == 0x78) return true;
        }
        return false;
    }

    /** Pick the responder: prefer a positive/negative diagnostic answer. */
    private static Map.Entry<Integer, List<int[]>> pick(Map<Integer, List<int[]>> r) {
        Map.Entry<Integer, List<int[]>> best = null;
        for (Map.Entry<Integer, List<int[]>> e : r.entrySet()) {
            int[] m = last(e.getValue());
            if (m.length == 0) continue;
            if (m[0] == 0x59 || m[0] == 0x58 || m[0] == 0x7F) return e;
            if (best == null) best = e;
        }
        return best;
    }

    private static int[] last(List<int[]> l) { return l.isEmpty() ? new int[0] : l.get(l.size() - 1); }

    // ---------------------------------------------------------------- parsing (pure, unit-tested)

    /** Parse ELM output with headers on (11-bit, ATS0) into ISO-TP messages grouped by CAN ID. */
    public static Map<Integer, List<int[]>> parse(String resp) {
        Map<Integer, List<int[]>> out = new LinkedHashMap<>();
        Map<Integer, int[]> buf = new LinkedHashMap<>();
        Map<Integer, Integer> fill = new LinkedHashMap<>();
        if (resp == null) return out;
        for (String raw : resp.split("\n")) {
            String l = raw.replace(" ", "").trim().toUpperCase(Locale.US);
            if (l.length() < 5 || !l.matches("[0-9A-F]+")) continue; // skips NO DATA, ?, CAN ERROR, BUFFER FULL...
            int id = Integer.parseInt(l.substring(0, 3), 16);
            String d = l.substring(3);
            int n = d.length() / 2;
            int[] b = new int[n];
            for (int i = 0; i < n; i++) b[i] = Integer.parseInt(d.substring(i * 2, i * 2 + 2), 16);
            if (n == 0) continue;
            int type = b[0] >> 4;
            if (type == 0) {
                int len = b[0] & 0xF;
                if (len == 0 || len > n - 1) continue;
                int[] m = new int[len];
                System.arraycopy(b, 1, m, 0, len);
                add(out, id, m);
            } else if (type == 1 && n >= 2) {
                int len = ((b[0] & 0xF) << 8) | b[1];
                int[] m = new int[len];
                int c = Math.min(len, n - 2);
                System.arraycopy(b, 2, m, 0, c);
                buf.put(id, m); fill.put(id, c);
            } else if (type == 2 && buf.containsKey(id)) {
                int[] m = buf.get(id);
                int f = fill.get(id);
                int c = Math.min(m.length - f, n - 1);
                System.arraycopy(b, 1, m, f, c);
                f += c; fill.put(id, f);
                if (f >= m.length) { add(out, id, m); buf.remove(id); fill.remove(id); }
            }
        }
        // incomplete multi-frame (adapter lost frames): keep what arrived
        for (Map.Entry<Integer, int[]> e : buf.entrySet()) {
            int[] m = e.getValue(); int f = fill.get(e.getKey());
            int[] part = new int[f]; System.arraycopy(m, 0, part, 0, f);
            add(out, e.getKey(), part);
        }
        return out;
    }

    private static void add(Map<Integer, List<int[]>> out, int id, int[] m) {
        List<int[]> l = out.get(id);
        if (l == null) { l = new ArrayList<>(); out.put(id, l); }
        l.add(m);
    }

    static String code2(int hi, int lo) {
        int v = (hi << 8) | lo;
        return "" + "PCBU".charAt((v >> 14) & 3) + ((v >> 12) & 3) + String.format(Locale.US, "%03X", v & 0xFFF);
    }

    /** 59 02 <availMask> { hi mid ftb status }* */
    public static void parseUds(int[] m, List<Dtc> out) {
        for (int i = 3; i + 4 <= m.length; i += 4) {
            if (m[i] == 0 && m[i + 1] == 0 && m[i + 2] == 0) continue;
            int st = m[i + 3];
            String code = code2(m[i], m[i + 1]) + String.format(Locale.US, "-%02X", m[i + 2]);
            out.add(new Dtc(code, String.format(Locale.US, "%02X", st), (st & 0x01) != 0, (st & 0x08) != 0, (st & 0x04) != 0));
        }
    }

    /** 58 <count> { hi lo status }* */
    public static void parseKwp(int[] m, List<Dtc> out) {
        int cnt = m.length > 1 ? m[1] : 0;
        for (int i = 2, k = 0; i + 3 <= m.length && k < cnt; i += 3, k++) {
            if (m[i] == 0 && m[i + 1] == 0) continue;
            int st = m[i + 2];
            // KWP status: bit5-6 = stored/present on many ECUs; show raw value
            boolean active = (st & 0x40) != 0;
            out.add(new Dtc(code2(m[i], m[i + 1]), String.format(Locale.US, "%02X", st), active, true, false));
        }
    }

    static String hex(int[] m) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(m.length, 8); i++) sb.append(String.format(Locale.US, "%02X ", m[i]));
        return sb.toString().trim();
    }

    public static String describe(String code) {
        String c = code.length() >= 5 ? code.substring(0, 5) : code;
        String[][] h = {
                {"U1000", "нет связи по шине CAN (часто из-за разряда АКБ/перебоев питания)"},
                {"U1010", "внутренняя ошибка связи блока по CAN"},
                {"C1101", "датчик скорости колеса задний правый"}, {"C1102", "датчик скорости колеса задний левый"},
                {"C1103", "датчик скорости колеса передний правый"}, {"C1104", "датчик скорости колеса передний левый"},
                {"C1111", "мотор насоса ABS"}, {"C1113", "датчик ускорения (G-sensor)"},
                {"C1145", "датчик угла поворота руля / датчик рыскания"},
                {"C1155", "датчик уровня/давления тормозной жидкости"},
                {"P17F0", "проскальзывание ремня вариатора"}, {"P17F1", "проскальзывание ремня вариатора"},
                {"P0744", "блокировка гидротрансформатора"}, {"P0746", "клапан управления давлением вариатора"},
                {"P0841", "датчик давления масла вариатора"}, {"P0711", "датчик температуры масла вариатора"},
                {"P0171", "бедная смесь"}, {"P0172", "богатая смесь"}, {"P0128", "термостат / медленный прогрев"},
        };
        for (String[] x : h) if (x[0].equals(c)) return x[1];
        switch (code.charAt(0)) {
            case 'P': return "силовой агрегат";
            case 'C': return "шасси (тормоза, ABS/VDC, рулевое, привод)";
            case 'B': return "кузов (подушки, свет, комфорт)";
            case 'U': return "связь между блоками";
            default: return "";
        }
    }

    public static String report(List<Module> mods) {
        StringBuilder sb = new StringBuilder();
        int total = 0;
        for (Module m : mods) {
            sb.append(String.format(Locale.US, "%s  [запрос 0x%03X → ответ 0x%03X, %s]\n", m.name, m.reqId, m.respId, m.protocol));
            if (m.error != null) sb.append("   ").append(m.error).append('\n');
            else if (m.dtcs.isEmpty()) sb.append("   ошибок нет\n");
            for (Dtc d : m.dtcs) {
                total++;
                List<String> fl = new ArrayList<>();
                if (d.active) fl.add("активна");
                if (d.confirmed) fl.add("сохранена");
                if (d.pending) fl.add("ожидающая");
                sb.append("   ").append(d.code).append(" (статус ").append(d.status)
                        .append(fl.isEmpty() ? "" : ": " + String.join(", ", fl)).append(") — ").append(describe(d.code)).append('\n');
            }
        }
        return String.format(Locale.US, "Найдено блоков: %d, кодов ошибок: %d\n\n", mods.size(), total) + sb;
    }
}

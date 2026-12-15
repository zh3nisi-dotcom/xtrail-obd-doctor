import kz.obdfuel.*;
import java.util.*;
public class ScanTest {
    static String frames(int id, int... p) {
        StringBuilder sb = new StringBuilder();
        if (p.length <= 7) {
            sb.append(String.format("%03X%02X", id, p.length));
            for (int b : p) sb.append(String.format("%02X", b));
            for (int i = p.length; i < 7; i++) sb.append("AA");
            return sb.toString();
        }
        sb.append(String.format("%03X1%01X%02X", id, p.length >> 8, p.length & 0xFF));
        for (int i = 0; i < 6; i++) sb.append(String.format("%02X", p[i]));
        int idx = 6, sn = 1;
        while (idx < p.length) {
            sb.append(String.format("\n%03X2%01X", id, sn++ & 0xF));
            for (int i = 0; i < 7; i++) sb.append(String.format("%02X", idx < p.length ? p[idx++] : 0xAA));
        }
        return sb.toString();
    }
    public static void main(String[] a) throws Exception {
        final String[] sh = {"7DF"}; final String[] st = {"32"};
        final List<String> log = new ArrayList<>();
        ModuleScanner.Link link = (c, t) -> {
            log.add(c);
            if (c.startsWith("ATSH")) { sh[0] = c.substring(4); return "OK"; }
            if (c.startsWith("ATST")) { st[0] = c.substring(4); return "OK"; }
            if (c.startsWith("AT")) return "OK";
            int id = Integer.parseInt(sh[0], 16);
            boolean uds = c.equals("1902FF"), kwp = c.equals("1802FF00");
            switch (id) {
                case 0x7E0: return uds ? frames(0x7E8, 0x59,0x02,0xFF, 0x01,0x28,0x00,0x08) : "NO DATA";
                case 0x7E1: return uds ? frames(0x7E9, 0x59,0x02,0xFF) : "NO DATA";
                case 0x740: return uds ? frames(0x760, 0x59,0x02,0xFF, 0x51,0x03,0x00,0x09, 0x51,0x01,0x00,0x08, 0xC1,0x00,0x87,0x08) : "NO DATA";
                case 0x745: return uds ? frames(0x765, 0x7F,0x19,0x11) : kwp ? frames(0x765, 0x58,0x02, 0x91,0x23,0x60, 0xC0,0x01,0x20) : "NO DATA";
                case 0x752: if (!uds) return "NO DATA";
                    return st[0].equals("FF") ? frames(0x772, 0x7F,0x19,0x78) + "\n" + frames(0x772, 0x59,0x02,0xFF, 0x90,0x01,0x13,0x08) : frames(0x772, 0x7F,0x19,0x78);
                default: return "NO DATA";
            }
        };
        List<ModuleScanner.Module> mods = ModuleScanner.scan(link, null);
        System.out.println(ModuleScanner.report(mods));
        System.out.println("requests sent: " + log.stream().filter(x -> !x.startsWith("AT")).count() + ", restore tail: " + log.subList(log.size()-5, log.size()));
        System.out.println("forbidden services used: " + log.stream().filter(x -> x.startsWith("14") || x.startsWith("2E") || x.startsWith("31") || x.startsWith("04")).count());
    }
}

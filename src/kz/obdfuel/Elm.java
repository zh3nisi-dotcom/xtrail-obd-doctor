package kz.obdfuel;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Minimal ELM327 client over Bluetooth Classic SPP. */
public class Elm {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private BluetoothSocket sock;
    private InputStream in;
    private OutputStream out;
    private final boolean[] supported = new boolean[0x61];
    private boolean can = true; // T32 uses ISO 15765 CAN
    private String protoNum = "";

    public boolean isCan11bit() { return protoNum.equals("6") || protoNum.equals("8"); }
    public String protocolNumber() { return protoNum; }

    @SuppressWarnings("MissingPermission")
    public void connect(BluetoothDevice d) throws IOException {
        IOException first = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                if (attempt == 0) sock = d.createRfcommSocketToServiceRecord(SPP);
                else if (attempt == 1) sock = d.createInsecureRfcommSocketToServiceRecord(SPP);
                else {
                    Method m = d.getClass().getMethod("createRfcommSocket", int.class);
                    sock = (BluetoothSocket) m.invoke(d, 1);
                }
                sock.connect();
                in = sock.getInputStream();
                out = sock.getOutputStream();
                return;
            } catch (Exception e) {
                if (first == null) first = e instanceof IOException ? (IOException) e : new IOException(e.toString());
                closeQuietly();
            }
        }
        throw new IOException(L.tr("Не удалось подключиться к адаптеру: ", "Could not connect to the adapter: ", "Адаптерге қосылу мүмкін болмады: ") + (first != null ? first.getMessage() : "?"));
    }

    public synchronized String cmd(String c, long timeoutMs) throws IOException {
        while (in.available() > 0) in.read();
        out.write((c + "\r").getBytes("US-ASCII"));
        out.flush();
        StringBuilder sb = new StringBuilder();
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            if (in.available() > 0) {
                int b = in.read();
                if (b < 0) throw new IOException(L.tr("Соединение закрыто", "Connection closed", "Байланыс жабылды"));
                if (b == '>') return clean(sb.toString());
                sb.append((char) b);
            } else {
                try { Thread.sleep(4); } catch (InterruptedException e) { throw new IOException(L.tr("Прервано", "Interrupted", "Үзілді")); }
            }
        }
        return "TIMEOUT";
    }

    private static String clean(String s) {
        return s.replace("SEARCHING...", "").replace('\r', '\n').trim();
    }

    /** Initialise adapter; returns protocol description. */
    public String init() throws IOException {
        cmd("ATZ", 4000);
        try { Thread.sleep(500); } catch (InterruptedException ignored) { }
        cmd("ATE0", 1500);
        cmd("ATL0", 1500);
        cmd("ATS0", 1500);
        cmd("ATH0", 1500);
        cmd("ATAT1", 1500);
        cmd("ATSP0", 1500);
        String r = cmd("0100", 12000);
        if (!r.replace(" ", "").contains("4100")) {
            // one more try – some adapters need a second request after protocol search
            r = cmd("0100", 12000);
            if (!r.replace(" ", "").contains("4100"))
                throw new IOException(L.tr("ЭБУ не отвечает (", "ECU does not respond (", "Басқару блогы жауап бермейді (") + r.replace('\n', ' ') + L.tr("). Включите зажигание или заведите двигатель.", "). Turn the ignition on or start the engine.", "). Тұтандыруды қосыңыз немесе қозғалтқышты оталдырыңыз."));
        }
        parseSupport(r, 0x00);
        for (int base : new int[]{0x20, 0x40}) {
            if (!supported[base]) break;
            String q = String.format(Locale.US, "01%02X", base);
            parseSupport(cmd(q, 3000), base);
        }
        String dpn = cmd("ATDPN", 1500).trim().toUpperCase(Locale.US).replace("A", "");
        protoNum = dpn;
        if (dpn.length() == 1) can = "6789ABC".indexOf(dpn.charAt(0)) >= 0 || dpn.equals("B") || dpn.equals("C");
        String dp = cmd("ATDP", 1500);
        return dp.replace('\n', ' ');
    }

    private void parseSupport(String resp, int base) {
        String key = String.format(Locale.US, "41%02X", base);
        for (String line : resp.split("\n")) {
            String l = line.replace(" ", "").toUpperCase(Locale.US);
            int p = l.indexOf(key);
            if (p < 0 || l.length() < p + 12) continue;
            long bits = Long.parseLong(l.substring(p + 4, p + 12), 16);
            for (int i = 1; i <= 32; i++)
                if ((bits & (1L << (32 - i))) != 0 && base + i < supported.length) supported[base + i] = true;
        }
    }

    public boolean isSupported(int pid) { return pid >= 0 && pid < supported.length && supported[pid]; }

    public String supportedList() {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < supported.length; i++)
            if (supported[i] && i % 0x20 != 0) { if (sb.length() > 0) sb.append(','); sb.append(String.format(Locale.US, "%02X", i)); }
        return sb.toString();
    }

    /** Mode 01 query; returns data bytes or null. */
    public int[] pid(int pid) throws IOException {
        String r = cmd(String.format(Locale.US, "01%02X", pid), 1500);
        String key = String.format(Locale.US, "41%02X", pid);
        for (String line : r.split("\n")) {
            String l = line.replace(" ", "").toUpperCase(Locale.US);
            int p = l.indexOf(key);
            if (p < 0) continue;
            String data = l.substring(p + 4);
            int nb = data.length() / 2;
            if (nb == 0) continue;
            int[] b = new int[nb];
            try {
                for (int i = 0; i < nb; i++) b[i] = Integer.parseInt(data.substring(i * 2, i * 2 + 2), 16);
            } catch (NumberFormatException e) { continue; }
            return b;
        }
        return null;
    }

    /** Read DTCs: mode "03" stored, "07" pending. */
    public List<String> dtc(String mode) throws IOException {
        List<String> res = new ArrayList<>();
        String r = cmd(mode, 4000);
        String key = mode.equals("03") ? "43" : "47";
        List<String> msgs = new ArrayList<>();
        StringBuilder multi = null;
        for (String line : r.split("\n")) {
            String l = line.replace(" ", "").toUpperCase(Locale.US);
            if (l.isEmpty()) continue;
            int c = l.indexOf(':');
            if (c >= 0) { // ISO-TP multi-frame: "0:43..." "1:..."
                if (l.startsWith("0:") || multi == null) { if (multi != null) msgs.add(multi.toString()); multi = new StringBuilder(); }
                multi.append(l.substring(c + 1));
            } else if (l.startsWith(key)) {
                msgs.add(l);
            }
        }
        if (multi != null) msgs.add(multi.toString());
        for (String l : msgs) {
            if (!l.startsWith(key)) continue;
            String data = l.substring(2);
            if (can && data.length() >= 2) {
                // CAN: leading count byte, then 2 bytes per code (ignore any frame padding)
                int cnt;
                try { cnt = Integer.parseInt(data.substring(0, 2), 16); } catch (NumberFormatException e) { cnt = 0; }
                data = data.substring(2);
                data = data.substring(0, Math.min(data.length(), cnt * 4));
            }
            for (int i = 0; i + 4 <= data.length(); i += 4) {
                String c = data.substring(i, i + 4);
                if (c.equals("0000")) continue;
                try {
                    int v = Integer.parseInt(c, 16);
                    char sys = "PCBU".charAt((v >> 14) & 3);
                    String code = sys + String.valueOf((v >> 12) & 3) + String.format(Locale.US, "%03X", v & 0xFFF);
                    if (!res.contains(code)) res.add(code);
                } catch (NumberFormatException ignored) { }
            }
        }
        return res;
    }

    public void close() {
        try { if (out != null) { out.write("ATPC\r".getBytes()); out.flush(); } } catch (Exception ignored) { }
        closeQuietly();
    }

    private void closeQuietly() {
        try { if (sock != null) sock.close(); } catch (Exception ignored) { }
        sock = null; in = null; out = null;
    }
}

package kz.obdfuel;

import android.bluetooth.BluetoothDevice;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Background logging loop with tiered polling. */
public class ObdLogger implements Runnable {

    public interface Listener {
        void onStatus(String s);
        void onDtc(String stored, String pending);
        void onValues(double[] v, int rows, double tripKm, double tripL, String cooling, String coolingHeadline, int coolingLevel);
        void onStopped(String reason, File file);
    }

    private final BluetoothDevice dev;
    private final File dir;
    private final Listener cb;
    private final double calib;
    private final boolean fullPoll;
    /** Slow PIDs still polled in the lighter "fuel" mode: wideband lambda, voltage, EVAP purge. */
    private static final java.util.Set<Integer> ESSENTIAL_SLOW = new java.util.HashSet<>(java.util.Arrays.asList(0x34, 0x24, 0x42, 0x2E));
    private volatile boolean running = true;
    private Thread thread;

    public ObdLogger(BluetoothDevice dev, File dir, double calib, boolean fullPoll, Listener l) {
        this.dev = dev; this.dir = dir; this.calib = calib; this.fullPoll = fullPoll; this.cb = l;
    }

    public void start() { thread = new Thread(this, "obd-logger"); thread.start(); }

    public void stop() { running = false; if (thread != null) thread.interrupt(); }

    public boolean isRunning() { return running && thread != null && thread.isAlive(); }

    @Override
    public void run() {
        Elm elm = new Elm();
        File file = null;
        LogWriter lw = null;
        String reason = L.tr("Остановлено", "Stopped", "Тоқтатылды");
        try {
            cb.onStatus(L.tr("Подключение к адаптеру…", "Connecting to the adapter…", "Адаптерге қосылуда…"));
            elm.connect(dev);
            cb.onStatus(L.tr("Инициализация ELM327, поиск протокола…", "Initialising ELM327, searching for protocol…", "ELM327 іске қосылуда, протокол ізделуде…"));
            String proto = elm.init();
            cb.onStatus(L.tr("Протокол: ", "Protocol: ", "Протокол: ") + proto + L.tr(". Чтение ошибок…", ". Reading fault codes…", ". Қате кодтары оқылуда…"));
            String stored = join(elm.dtc("03"));
            String pending = join(elm.dtc("07"));
            cb.onDtc(stored, pending);

            Map<String, String> meta = new LinkedHashMap<>();
            meta.put("start", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));
            meta.put("vehicle", "Nissan X-Trail T32 2.5");
            meta.put("adapter", String.valueOf(dev.getName()));
            meta.put("protocol", proto);
            meta.put("supported", elm.supportedList());
            meta.put("dtc_stored", stored);
            meta.put("dtc_pending", pending);
            meta.put("poll_mode", fullPoll ? "full" : "fuel");
            for (int p : Params.ONCE) {
                if (!elm.isSupported(p)) continue;
                int[] b = elm.pid(p);
                if (b == null) continue;
                double v = Params.decode(p, b);
                if (p == 0x21) meta.put("dist_mil_km", String.format(Locale.US, "%.0f", v));
                if (p == 0x30) meta.put("warmups_since_clear", String.format(Locale.US, "%.0f", v));
                if (p == 0x31) meta.put("dist_since_clear_km", String.format(Locale.US, "%.0f", v));
            }

            dir.mkdirs();
            file = new File(dir, "obd_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".csv");
            lw = new LogWriter(new OutputStreamWriter(new FileOutputStream(file), "UTF-8"), meta);

            List<Integer> fast = new ArrayList<>(), med = new ArrayList<>(), slow = new ArrayList<>();
            for (Params.P p : Params.ALL) {
                if (p.pid < 0) continue;
                int pid = p.pid;
                if (pid == 0x34 && !elm.isSupported(0x34) && elm.isSupported(0x24)) pid = 0x24;
                if (!elm.isSupported(pid)) continue;
                if (p.tier == Params.T_SLOW && !fullPoll && !ESSENTIAL_SLOW.contains(pid)) continue;
                (p.tier == Params.T_FAST ? fast : p.tier == Params.T_MED ? med : slow).add(pid);
            }
            // coolant every second cycle: interleave it between the other medium PIDs
            List<Integer> medSeq = new ArrayList<>();
            for (int p : med) { if (p == 0x05) continue; medSeq.add(p); if (med.contains(0x05)) medSeq.add(0x05); }
            if (medSeq.isEmpty() && med.contains(0x05)) medSeq.add(0x05);
            cb.onStatus(L.tr("Запись… Опрашивается PID: ", "Recording… Polling PIDs: ", "Жазылуда… Сұралатын PID: ") + (fast.size() + med.size() + slow.size()));

            double[] last = new double[LogData.COLUMNS.length];
            Arrays.fill(last, Double.NaN);
            CoolingLive cool = new CoolingLive();
            long t0 = System.currentTimeMillis();
            int cycle = 0, errors = 0;
            double tripKm = 0, tripL = 0; long prevT = -1;

            while (running) {
                double[] row = new double[last.length];
                Arrays.fill(row, Double.NaN);
                List<Integer> q = new ArrayList<>(fast);
                if (!medSeq.isEmpty()) q.add(medSeq.get(cycle % medSeq.size()));
                if (!slow.isEmpty() && cycle % 2 == 0) q.add(slow.get((cycle / 2) % slow.size()));
                cycle++;
                for (int p : q) {
                    if (!running) break;
                    int[] b = elm.pid(p);
                    if (b == null) { errors++; continue; }
                    errors = 0;
                    Params.P par = Params.byPid(p);
                    if (par != null) row[LogWriter.idx(par.col)] = Params.decode(p, b);
                }
                if (errors > 25) throw new java.io.IOException(L.tr("Связь с ЭБУ потеряна (двигатель заглушён?)", "Lost contact with the ECU (engine switched off?)", "Басқару блогымен байланыс үзілді (қозғалтқыш сөндірілді ме?)"));
                long now = System.currentTimeMillis();
                row[0] = now - t0;
                for (int i = 1; i < row.length; i++) if (!Double.isNaN(row[i])) last[i] = row[i];
                double lph = LogData.fuelLph(last[i("maf")], last[i("stft")], last[i("ltft")], last[i("lambda_cmd")],
                        last[i("rpm")], last[i("speed")], last[i("load")], last[i("fuel_status")], last[i("fuel_rate_ecu")], calib);
                row[i("fuel_lph")] = lph;
                last[i("fuel_lph")] = lph;
                if (prevT >= 0) {
                    double dts = Math.min(5, (now - prevT) / 1000.0);
                    if (!Double.isNaN(last[i("speed")])) tripKm += last[i("speed")] * dts / 3600.0;
                    if (!Double.isNaN(lph)) tripL += lph * dts / 3600.0;
                }
                prevT = now;
                if (!Double.isNaN(row[i("coolant")])) cool.add(now / 1000.0, row[i("coolant")], last[i("speed")]);
                lw.row(row);
                String cst = cool.status();
                cb.onValues(last.clone(), lw.rows(), tripKm, tripL, cst, cool.headline(), cool.level());
            }
        } catch (Exception e) {
            reason = running ? L.tr("Ошибка: ", "Error: ", "Қате: ") + e.getMessage() : L.tr("Остановлено", "Stopped", "Тоқтатылды");
        } finally {
            try { if (lw != null) lw.close(); } catch (Exception ignored) { }
            elm.close();
            running = false;
            cb.onStopped(reason, file);
        }
    }

    private static int i(String n) { return LogWriter.idx(n); }

    private static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) { if (sb.length() > 0) sb.append(' '); sb.append(s); }
        return sb.toString();
    }
}

package kz.obdfuel;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Parsed CSV log. Pure Java (no Android deps) so it can be unit-tested on a JVM. */
public class LogData {
    public static final String[] COLUMNS = Params.columns();

    public final Map<String, String> meta = new HashMap<>();
    public final Map<String, double[]> col = new HashMap<>();
    private final Map<String, double[]> rawCol = new HashMap<>();

    /** Original values as logged (NaN where the PID was not polled in that row); never modified. */
    public double[] raw(String name) {
        double[] a = rawCol.get(name);
        if (a == null) { a = new double[n]; java.util.Arrays.fill(a, Double.NaN); }
        return a;
    }
    public int n;

    public double[] get(String name) {
        double[] a = col.get(name);
        if (a == null) {
            a = new double[n];
            java.util.Arrays.fill(a, Double.NaN);
            col.put(name, a);
        }
        return a;
    }

    public boolean has(String name) {
        double[] a = col.get(name);
        if (a == null) return false;
        for (double v : a) if (!Double.isNaN(v)) return true;
        return false;
    }

    public static LogData parse(Reader r) throws IOException {
        BufferedReader br = new BufferedReader(r);
        LogData d = new LogData();
        String[] header = null;
        List<double[]> rows = new ArrayList<>();
        String line;
        while ((line = br.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#")) {
                String s = line.substring(1).trim();
                int eq = s.indexOf('=');
                if (eq > 0) d.meta.put(s.substring(0, eq).trim(), s.substring(eq + 1).trim());
                continue;
            }
            String[] parts = line.split("[,;]", -1);
            if (header == null) {
                header = parts;
                for (int i = 0; i < header.length; i++) header[i] = header[i].trim().toLowerCase(Locale.US);
                continue;
            }
            double[] row = new double[header.length];
            for (int i = 0; i < header.length; i++) {
                row[i] = Double.NaN;
                if (i < parts.length) {
                    String p = parts[i].trim();
                    if (!p.isEmpty()) {
                        try { row[i] = Double.parseDouble(p); } catch (NumberFormatException ignored) { }
                    }
                }
            }
            rows.add(row);
        }
        if (header == null) throw new IOException(L.tr("Пустой файл или нет заголовка CSV", "Empty file or no CSV header", "Файл бос немесе CSV тақырыбы жоқ"));
        d.n = rows.size();
        for (int c = 0; c < header.length; c++) {
            double[] a = new double[d.n];
            for (int i = 0; i < d.n; i++) a[i] = rows.get(i)[c];
            d.col.put(header[c], a);
            d.rawCol.put(header[c], a.clone());
        }
        return d;
    }

    // ---------------- shared fuel model ----------------

    /** Gasoline density, g/L (winter AI-92/95 approx). */
    public static final double FUEL_DENSITY = 745.0;
    public static final double AFR_STOICH = 14.7;

    /** True when ECU is most likely in deceleration fuel cut-off. */
    public static boolean isFuelCut(double rpm, double speed, double load, double fss) {
        if (Double.isNaN(rpm) || Double.isNaN(speed)) return false;
        if (rpm < 1100 || speed < 15) return false;
        if (!Double.isNaN(fss) && ((int) fss & 4) != 0 && !Double.isNaN(load) && load < 25) return true;
        return !Double.isNaN(load) && load < 13;
    }

    /**
     * Estimated fuel flow, L/h. Uses ECU fuel rate (PID 5E) if present, otherwise
     * MAF / (AFR * commanded lambda) corrected by fuel trims.
     */
    public static double fuelLph(double maf, double stft, double ltft, double lambdaCmd,
                                 double rpm, double speed, double load, double fss,
                                 double ecuRate, double calib) {
        if (!Double.isNaN(ecuRate)) return ecuRate * calib;
        if (Double.isNaN(maf) || Double.isNaN(rpm) || rpm < 300) return rpm < 300 ? 0 : Double.NaN;
        if (isFuelCut(rpm, speed, load, fss)) return 0;
        double lam = (Double.isNaN(lambdaCmd) || lambdaCmd < 0.6 || lambdaCmd > 1.6) ? 1.0 : lambdaCmd;
        double trim = 0;
        boolean closedLoop = Double.isNaN(fss) || ((int) fss & 2) != 0;
        if (closedLoop) {
            if (!Double.isNaN(stft)) trim += stft;
            if (!Double.isNaN(ltft)) trim += ltft;
        } else if (!Double.isNaN(ltft)) {
            trim += ltft; // LTFT is still applied in open loop
        }
        trim = Math.max(-35, Math.min(35, trim));
        double fuelGs = maf / (AFR_STOICH * lam) * (1 + trim / 100.0);
        return fuelGs * 3600.0 / FUEL_DENSITY * calib;
    }
}

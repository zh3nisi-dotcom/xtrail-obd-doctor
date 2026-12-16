package kz.obdfuel;

import java.io.IOException;
import java.io.Writer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

/** Generates a synthetic winter trip (for the demo button and for testing the analyzer). */
public class Simulator {
    public static final int FAULT_NONE = 0, FAULT_THERMOSTAT = 1, FAULT_VACUUM_LEAK = 2, FAULT_RICH = 3, FAULT_THERMO_LATE = 4, FAULT_HOT_INTAKE = 5;

    public static void generate(Writer out, int fault, long seed) throws IOException {
        Random rnd = new Random(seed);
        Map<String, String> meta = new LinkedHashMap<>();
        meta.put("start", L.tr("ДЕМО (синтетические данные)", "DEMO (synthetic data)", "ДЕМО (синтетикалық деректер)"));
        meta.put("vehicle", "Nissan X-Trail T32 2.5 (demo)");
        meta.put("dtc_stored", fault == FAULT_THERMOSTAT ? "P0128" : fault == FAULT_VACUUM_LEAK ? "P0171" : "");
        meta.put("dtc_pending", "");
        meta.put("dist_since_clear_km", "4210");
        meta.put("warmups_since_clear", "255");
        meta.put("supported", "03,04,05,06,07,0B,0C,0D,0F,10,11,2F,33,34,42,44,46");
        LogWriter lw = new LogWriter(out, meta);

        double ect = -12, amb = -15, fuel = 62, ltft = 0;
        double t = 0; // seconds
        double speed = 0;
        // profile: 6 min idle warm-up (remote start), 12 min city, 15 min highway, 5 min city
        double total = 38 * 60;
        while (t < total) {
            double target;
            double m = t / 60;
            if (m < 6) target = 0;
            else if (m < 18) target = ((int) (m * 2) % 3 == 0) ? 0 : 45 + 10 * Math.sin(m);
            else if (m < 33) target = 90 + 5 * Math.sin(m / 2);
            else target = ((int) (m * 2) % 3 == 0) ? 0 : 40;
            double prev = speed;
            speed += Math.max(-4, Math.min(3, target - speed)) + rnd.nextGaussian() * 0.3;
            if (speed < 0.5) speed = 0;
            double accel = speed - prev;

            double rpm;
            if (speed < 1) rpm = ect < 40 ? 1150 - ect * 3 : 700;
            else rpm = 900 + speed * (speed > 70 ? 11 : 16) + Math.max(0, accel) * 120;
            rpm += rnd.nextGaussian() * 15;
            double load = speed < 1 ? 22 : 25 + speed * 0.25 + Math.max(0, accel) * 12;
            boolean decel = accel < -1.5 && speed > 20;
            if (decel) load = 9;

            // coolant model: block losses + radiator flow through a proportional thermostat
            double heat = speed < 1 ? 0.09 : 0.15 + speed * 0.002;
            double tOpen = fault == FAULT_THERMO_LATE ? 98 : 82;
            double open = Math.max(0, Math.min(1, (ect - tOpen) / 13.0));
            if (fault == FAULT_THERMOSTAT) open = Math.max(open, 0.3);   // stuck partly open
            double cooling = (ect - amb) * (0.0003 + speed * 0.000008)
                    + open * (ect - amb) * (0.002 + speed * 0.00008) * (fault == FAULT_THERMO_LATE ? 0.6 : 1.0);
            ect += heat - cooling + rnd.nextGaussian() * 0.05;

            double maf = rpm * load / 100.0 * 0.0151 * (fault == FAULT_VACUUM_LEAK ? 0.88 : 1.0) + rnd.nextGaussian() * 0.05;
            double stft = rnd.nextGaussian() * 2.5;
            int fss = ect < 60 ? 1 : decel ? 4 : 2;
            if (fault == FAULT_VACUUM_LEAK) ltft += ((speed < 1 ? 22 : 6) - ltft) * 0.03;
            if (fault == FAULT_RICH) ltft += (-14 - ltft) * 0.02;
            if (fss != 2) stft = 0;
            double lph = LogData.fuelLph(maf, stft, ltft, ect < 60 ? 0.92 : 1.0, rpm, speed, load, fss, Double.NaN, 1.0);
            if (fault == FAULT_THERMOSTAT && ect < 80 && fss == 2) lph *= 1.12;
            fuel -= lph / 3600.0 / 60.0 * 100;

            double[] v = new double[LogData.COLUMNS.length];
            java.util.Arrays.fill(v, Double.NaN);
            v[LogWriter.idx("t_ms")] = Math.round(t * 1000);
            v[LogWriter.idx("rpm")] = Math.round(rpm);
            v[LogWriter.idx("speed")] = Math.round(speed);
            v[LogWriter.idx("maf")] = Math.max(0.5, maf);
            v[LogWriter.idx("load")] = load;
            v[LogWriter.idx("throttle")] = decel ? 12 : 14 + load * 0.3;
            v[LogWriter.idx("stft")] = stft;
            v[LogWriter.idx("ltft")] = ltft;
            v[LogWriter.idx("coolant")] = Math.round(ect);
            v[LogWriter.idx("iat")] = Math.round(t < 20 ? amb + 1 : amb + (speed > 20 ? (fault == FAULT_HOT_INTAKE ? 32 : 6) : 14));
            double rho1 = 1000.0 / (287.05 * (amb + 8 + 273.15)); // kg/m3 per kPa
            double mapKpa = (maf / (fault == FAULT_VACUUM_LEAK ? 0.88 : 1.0)) / (0.85 * 2.488e-3 * rpm / 120.0 * rho1 * 1000.0);
            v[LogWriter.idx("map")] = Math.round(Math.max(20, Math.min(100, mapKpa)));
            v[LogWriter.idx("fuel_status")] = fss;
            v[LogWriter.idx("lambda_cmd")] = ect < 60 ? 0.92 : 1.0;
            v[LogWriter.idx("o2_lambda")] = fss == 2 ? 1.0 + rnd.nextGaussian() * 0.01 : Double.NaN;
            v[LogWriter.idx("volt")] = 14.2 + rnd.nextGaussian() * 0.05;
            v[LogWriter.idx("fuel_level")] = Math.round(fuel);
            v[LogWriter.idx("ambient")] = amb;
            v[LogWriter.idx("baro")] = 98;
            v[LogWriter.idx("fuel_lph")] = lph;
            v[LogWriter.idx("timing")] = speed < 1 ? 12 : 22 + rnd.nextGaussian();
            v[LogWriter.idx("pedal")] = decel ? 0 : Math.max(0, Math.min(100, load * 0.6 + accel * 8));
            v[LogWriter.idx("purge")] = ect > 70 && speed > 10 ? 25 + rnd.nextGaussian() * 5 : 0;
            v[LogWriter.idx("run_time")] = Math.round(t);
            lw.row(v);
            t += 0.8 + rnd.nextDouble() * 0.4;
        }
        lw.close();
    }
}

package kz.obdfuel;

import java.util.ArrayDeque;
import java.util.Locale;

/** Live (streaming) estimate of cooling-system state for the logging screen. */
public class CoolingLive {
    private final ArrayDeque<double[]> win = new ArrayDeque<>(); // {t, ect, speed}
    private double peak = Double.NEGATIVE_INFINITY, openTemp = Double.NaN, warmRate = Double.NaN;
    private boolean opened;

    public void add(double t, double ect, double speed) {
        win.addLast(new double[]{t, ect, speed});
        while (!win.isEmpty() && t - win.peekFirst()[0] > 120) win.removeFirst();
        double r = rate(90);
        if (!opened && ect >= 30 && ect <= 70 && !Double.isNaN(r)) warmRate = Double.isNaN(warmRate) ? r : warmRate * 0.9 + r * 0.1;
        if (ect > peak) peak = ect;
        if (!opened && ect >= 80) {   // standard QR25DE thermostat starts opening ≈82 °C; slower warm-up in frost is not an opening
            double ref = Double.isNaN(warmRate) ? 3 : Math.max(1.5, warmRate);
            if ((!Double.isNaN(r) && r <= Math.max(0.4, 0.25 * ref) && spanSec() > 60) || (peak >= 72 && peak - ect >= 1.5)) {
                opened = true; openTemp = peak;
            }
        }
        if (!opened && win.size() == 1 && ect >= 80) { opened = true; } // started warm
    }

    private double spanSec() { return win.isEmpty() ? 0 : win.peekLast()[0] - win.peekFirst()[0]; }

    /** °C per minute over the last `sec` seconds. */
    public double rate(double sec) {
        if (win.size() < 4) return Double.NaN;
        double tEnd = win.peekLast()[0];
        double st = 0, sy = 0, stt = 0, sty = 0; int c = 0; double tMin = tEnd;
        for (double[] p : win) {
            if (tEnd - p[0] > sec) continue;
            st += p[0]; sy += p[1]; stt += p[0] * p[0]; sty += p[0] * p[1]; c++; tMin = Math.min(tMin, p[0]);
        }
        double den = c * stt - st * st;
        if (c < 4 || den < 1e-9 || tEnd - tMin < sec * 0.5) return Double.NaN;
        return (c * sty - st * sy) / den * 60.0;
    }

    private String shown = null, pending = null; private double pendingSince = Double.NaN;
    private boolean above70;

    private double meanSpeed(double sec) {
        double tEnd = win.peekLast()[0], sum = 0; int c = 0;
        for (double[] p : win) if (tEnd - p[0] <= sec && !Double.isNaN(p[2])) { sum += p[2]; c++; }
        return c > 0 ? sum / c : Double.NaN;
    }

    /** Raw state without debounce. */
    private String rawState(double ect, double r) {
        if (ect >= 105) return "ПЕРЕГРЕВ";
        if (ect >= 70) above70 = true; else if (ect < 67) above70 = false;
        if (!opened) {
            if (!above70) return "Прогрев · малый круг (термостат закрыт)";
            double r2 = rate(120), v = meanSpeed(120);
            if (!Double.isNaN(r2) && r2 < -0.5 && !Double.isNaN(v) && v > 40) return "⚠ Остывает на ходу ниже 82 °C — термостат может пропускать";
            if (!Double.isNaN(r2) && r2 < -0.3) return "Малый круг · тепла не хватает (мороз/печка/ХХ)";
            return "Малый круг · до открытия (≈82 °C)";
        }
        String op = Double.isNaN(openTemp) ? "" : String.format(Locale.US, " (открылся ≈%.0f °C)", openTemp);
        if (ect < (Double.isNaN(openTemp) ? 82 : openTemp) - 5) return "Ниже точки открытия — термостат должен закрыться";
        if (ect > 100) return "Горячо · большой круг, вентилятор";
        return "Рабочий режим · большой круг, регулирование" + op;
    }

    public String status() {
        if (win.isEmpty()) return "нет данных ОЖ";
        double t = win.peekLast()[0], ect = win.peekLast()[1], r = rate(90);
        String st = rawState(ect, r);
        boolean urgent = st.startsWith("ПЕРЕГРЕВ") || shown == null;
        if (urgent || st.equals(shown)) { shown = st; pending = null; }
        else if (!st.equals(pending)) { pending = st; pendingSince = t; }
        else if (t - pendingSince >= 60) { shown = st; pending = null; }  // change only after 60 s
        String rs = Double.isNaN(r) ? "" : String.format(Locale.US, " · %+.1f °C/мин", r);
        return (shown.startsWith("ПЕРЕГРЕВ") ? "ПЕРЕГРЕВ " + (int) ect + " °C" : shown) + rs;
    }
}

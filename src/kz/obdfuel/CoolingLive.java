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
        if (!opened && ect >= 70) {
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

    public String status() {
        if (win.isEmpty()) return "нет данных ОЖ";
        double ect = win.peekLast()[1], r = rate(90);
        String rs = Double.isNaN(r) ? "" : String.format(Locale.US, " · %+.1f °C/мин", r);
        if (ect >= 105) return "ПЕРЕГРЕВ " + (int) ect + " °C" + rs;
        if (!opened) {
            if (ect < 70) return "Прогрев · малый круг (термостат закрыт)" + rs;
            return "Подход к открытию термостата" + rs;
        }
        String op = Double.isNaN(openTemp) ? "" : String.format(Locale.US, " (открылся ≈%.0f °C)", openTemp);
        if (!Double.isNaN(openTemp) && openTemp < CoolingModel.OPEN_MIN && ect < 80)
            return String.format(Locale.US, "⚠ Большой круг открылся рано (≈%.0f °C) — термостат не закрыт?", openTemp) + rs;
        if (ect < (Double.isNaN(openTemp) ? 82 : openTemp) - 5)
            return "Ниже точки открытия — термостат должен закрыться" + rs;
        if (ect > 100) return "Горячо · большой круг, вентилятор" + rs;
        return "Рабочий режим · большой круг, регулирование" + op + rs;
    }
}

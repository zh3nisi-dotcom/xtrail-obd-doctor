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

    private double pendingSince = Double.NaN;
    private boolean above70;

    private double meanSpeed(double sec) {
        double tEnd = win.peekLast()[0], sum = 0; int c = 0;
        for (double[] p : win) if (tEnd - p[0] <= sec && !Double.isNaN(p[2])) { sum += p[2]; c++; }
        return c > 0 ? sum / c : Double.NaN;
    }

    // state codes
    static final int S_HOT_ALARM = 0, S_WARMUP = 1, S_LEAK = 2, S_NO_HEAT = 3, S_BEFORE_OPEN = 4, S_BELOW_OPEN = 5, S_HOT = 6, S_WORKING = 7;
    private int shownCode = -1, pendingCode = -1;

    /** Raw state without debounce. */
    private int rawState(double ect) {
        if (ect >= 105) return S_HOT_ALARM;
        if (ect >= 70) above70 = true; else if (ect < 67) above70 = false;
        if (!opened) {
            if (!above70) return S_WARMUP;
            double r2 = rate(120), v = meanSpeed(120);
            if (!Double.isNaN(r2) && r2 < -0.5 && !Double.isNaN(v) && v > 40) return S_LEAK;
            if (!Double.isNaN(r2) && r2 < -0.3) return S_NO_HEAT;
            return S_BEFORE_OPEN;
        }
        if (ect < (Double.isNaN(openTemp) ? 82 : openTemp) - 5) return S_BELOW_OPEN;
        if (ect > 100) return S_HOT;
        return S_WORKING;
    }

    private String text(int code, double ect) {
        switch (code) {
            case S_HOT_ALARM: return L.trf("ПЕРЕГРЕВ %.0f °C", "OVERHEATING %.0f °C", "ҚЫЗЫП КЕТУ %.0f °C", ect);
            case S_WARMUP: return L.tr("Прогрев · малый круг (термостат закрыт)", "Warming up · small circuit (thermostat closed)", "Қызу · кіші шеңбер (термостат жабық)");
            case S_LEAK: return L.tr("Остывает на ходу ниже 82 °C — термостат может пропускать", "Cooling down while driving below 82 °C — thermostat may be leaking", "Жүріп келе жатып 82 °C-тан төмен суиды — термостат өткізуі мүмкін");
            case S_NO_HEAT: return L.tr("Малый круг · тепла не хватает (мороз/печка/ХХ)", "Small circuit · not enough heat (frost/heater/idle)", "Кіші шеңбер · жылу жетіспейді (аяз/пеш/бос жүріс)");
            case S_BEFORE_OPEN: return L.tr("Малый круг · до открытия (≈82 °C)", "Small circuit · before opening (≈82 °C)", "Кіші шеңбер · ашылуға дейін (≈82 °C)");
            case S_BELOW_OPEN: return L.tr("Ниже точки открытия — термостат должен закрыться", "Below opening point — thermostat should close", "Ашылу нүктесінен төмен — термостат жабылуы керек");
            case S_HOT: return L.tr("Горячо · большой круг, вентилятор", "Hot · big circuit, radiator fan", "Ыстық · үлкен шеңбер, желдеткіш");
            default:
                String op = Double.isNaN(openTemp) ? "" : L.trf(" (открылся ≈%.0f °C)", " (opened ≈%.0f °C)", " (≈%.0f °C-та ашылды)", openTemp);
                return L.tr("Рабочий режим · большой круг, регулирование", "Normal · big circuit, regulating", "Жұмыс режимі · үлкен шеңбер, реттеу") + op;
        }
    }

    /** 0 = info (warming), 1 = ok, 2 = attention, 3 = alarm. */
    public int level() {
        switch (shownCode) {
            case S_HOT_ALARM: case S_LEAK: return 3;
            case S_NO_HEAT: case S_BELOW_OPEN: case S_HOT: return 2;
            case S_WORKING: return 1;
            default: return 0;
        }
    }

    /** Short headline for the banner, e.g. "Coolant 85 °C". */
    public String headline() {
        if (win.isEmpty()) return L.tr("ОЖ: нет данных", "Coolant: no data", "СС: дерек жоқ");
        return L.trf("ОЖ %.0f °C", "Coolant %.0f °C", "СС %.0f °C", win.peekLast()[1]);
    }

    public String status() {
        if (win.isEmpty()) return L.tr("нет данных ОЖ", "no coolant data", "СС деректері жоқ");
        double t = win.peekLast()[0], ect = win.peekLast()[1], r = rate(90);
        int st = rawState(ect);
        boolean urgent = st == S_HOT_ALARM || shownCode < 0;
        if (urgent || st == shownCode) { shownCode = st; pendingCode = -1; }
        else if (st != pendingCode) { pendingCode = st; pendingSince = t; }
        else if (t - pendingSince >= 60) { shownCode = st; pendingCode = -1; }  // change only after 60 s
        String rs = Double.isNaN(r) ? "" : L.trf(" · %+.1f °C/мин", " · %+.1f °C/min", " · %+.1f °C/мин", r);
        return text(shownCode, ect) + rs;
    }
}

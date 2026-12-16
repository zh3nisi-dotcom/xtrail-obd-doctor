package kz.obdfuel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Cooling-system analysis from coolant temperature (ECT) dynamics.
 * There is no radiator-temperature sensor on OBD, so the state of the thermostat
 * (small circuit = closed, big circuit = open) is inferred from how ECT behaves.
 * Reference values for QR25DE are approximate: opening starts ≈80–84 °C, full open ≈95 °C,
 * normal working range ≈85–95 °C, radiator fan at idle ≈95–100 °C.
 */
public class CoolingModel {

    public static final double OPEN_MIN = 76, OPEN_MAX = 90;

    public static class Result {
        public final Map<String, String> metrics = new LinkedHashMap<>();
        public final List<Analyzer.Finding> findings = new ArrayList<>();
        public int[] phase;          // 0 = small circuit (thermostat closed), 1 = big circuit / regulating, -1 = engine off / no data
        public int openIdx = -1;
        public double openTemp = Double.NaN;
        public double ambientEst = Double.NaN;
    }

    private static boolean ok(double v) { return !Double.isNaN(v); }
    private static String f(String fmt, Object... a) { return String.format(Locale.US, fmt, a); }

    /** Time-weighted moving average over ±halfWin seconds. */
    static double[] smooth(double[] t, double[] y, double halfWin) {
        int n = y.length; double[] s = new double[n];
        int lo = 0, hi = 0; double sum = 0; int cnt = 0;
        for (int i = 0; i < n; i++) {
            while (hi < n && t[hi] <= t[i] + halfWin) { if (ok(y[hi])) { sum += y[hi]; cnt++; } hi++; }
            while (lo < n && t[lo] < t[i] - halfWin) { if (ok(y[lo])) { sum -= y[lo]; cnt--; } lo++; }
            s[i] = cnt > 0 ? sum / cnt : Double.NaN;
        }
        return s;
    }

    /** Least-squares slope in units/min over [t-win, t]. */
    static double[] slope(double[] t, double[] y, double win) {
        int n = y.length; double[] r = new double[n];
        int lo = 0;
        for (int i = 0; i < n; i++) {
            while (lo < i && t[lo] < t[i] - win) lo++;
            double st = 0, sy = 0, stt = 0, sty = 0; int c = 0;
            for (int j = lo; j <= i; j++) if (ok(y[j])) { st += t[j]; sy += y[j]; stt += t[j] * t[j]; sty += t[j] * y[j]; c++; }
            double den = c * stt - st * st;
            r[i] = (c >= 4 && den > 1e-9 && t[i] - t[lo] >= win * 0.6) ? (c * sty - st * sy) / den * 60.0 : Double.NaN;
        }
        return r;
    }

    public static Result analyze(double[] tSec, double[] ect, double[] spd, double[] rpm, double[] iat, double[] amb) {
        Result R = new Result();
        int n = ect.length;
        R.phase = new int[n];
        java.util.Arrays.fill(R.phase, -1);
        double[] es = smooth(tSec, ect, 20);
        double[] sl = slope(tSec, es, 90);

        // --- start conditions and ambient estimate
        int first = -1;
        for (int i = 0; i < n; i++) if (ok(ect[i])) { first = i; break; }
        if (first < 0) { R.metrics.put(L.tr("Данные", "Data", "Деректер"), L.tr("нет температуры ОЖ", "no coolant temperature (ECT)", "СС температурасы жоқ")); return R; }
        double ect0 = ect[first], iat0 = Double.NaN, amb0 = Double.NaN;
        for (int i = 0; i < Math.min(n, first + 40); i++) { if (!ok(iat0) && ok(iat[i])) iat0 = iat[i]; if (!ok(amb0) && ok(amb[i])) amb0 = amb[i]; }
        boolean coldSoak;
        if (ok(amb0)) coldSoak = Math.abs(ect0 - amb0) <= 8;
        else coldSoak = ok(iat0) && Math.abs(ect0 - iat0) <= 8 && ect0 < 35;
        R.ambientEst = ok(amb0) ? amb0 : (coldSoak ? Math.min(ect0, iat0) : Double.NaN);
        String ambSrc = ok(amb0) ? "" : L.tr(" (оценка по холодному двигателю)", " (estimated from the cold engine)", " (суық қозғалтқыш бойынша бағалау)");
        if (!ok(R.ambientEst)) {
            // intake air at speed after a few minutes of driving ≈ outside air + a few degrees
            List<Double> iMove = new ArrayList<>(); double drive = 0;
            for (int i = 1; i < n; i++) {
                if (ok(spd[i]) && spd[i] > 1) drive += Math.min(5, tSec[i] - tSec[i - 1]);
                if (drive > 240 && ok(spd[i]) && spd[i] >= 35 && ok(iat[i])) iMove.add(iat[i]);
            }
            if (iMove.size() >= 10) { R.ambientEst = pct(iMove, 25) - 2; ambSrc = L.tr(" (оценка по воздуху на впуске на ходу)", " (estimated from intake air while driving)", " (жүріс кезіндегі кіріс ауасы бойынша бағалау)"); }
        }
        R.metrics.put(L.tr("Темп. ОЖ на старте", "ECT at start", "Старттағы СС темп."), f("%.0f °C", ect0));
        if (ok(iat0)) R.metrics.put(L.tr("Темп. впуска на старте", "Intake air temp. at start", "Старттағы кіріс ауасы темп."), f("%.0f °C", iat0));
        if (ok(R.ambientEst)) R.metrics.put(L.tr("Наружная температура", "Outside temperature", "Сыртқы температура"), f("≈ %.0f °C%s", R.ambientEst, ambSrc));
        R.metrics.put(L.tr("Старт", "Start", "Старт"), coldSoak ? L.tr("холодный (двигатель остыл до улицы)", "cold (engine cooled down to outside temperature)", "суық (қозғалтқыш сыртқы температураға дейін суыған)") : ect0 > 60 ? L.tr("горячий", "hot", "ыстық") : L.tr("тёплый / частично остывший", "warm / partly cooled", "жылы / ішінара суыған"));

        // --- sensor plausibility on a cold soak
        if (coldSoak && ok(iat0)) {
            double ref = ok(amb0) ? amb0 : iat0;
            double d1 = Math.abs(ect0 - ref), d2 = ok(amb0) ? Math.abs(iat0 - amb0) : 0;
            R.metrics.put(L.tr("Расхождение датчиков на холодную", "Sensor difference when cold", "Суық кездегі датчиктер айырмашылығы"), L.trf("ОЖ−впуск %.0f °C%s", "ECT−intake %.0f °C%s", "СС−кіріс %.0f °C%s", ect0 - iat0, ok(amb0) ? L.trf(", впуск−улица %.0f °C", ", intake−outside %.0f °C", ", кіріс−сыртқы %.0f °C", iat0 - amb0) : ""));
            if (Math.max(d1, d2) > 10)
                R.findings.add(new Analyzer.Finding(Analyzer.SEV_WARN, L.tr("Датчики температуры расходятся на холодном моторе", "Temperature sensors disagree on a cold engine", "Суық қозғалтқышта температура датчиктері сәйкес келмейді"),
                        L.trf("На полностью остывшем двигателе датчики ОЖ (%.0f °C), впуска (%.0f °C)%s должны показывать почти одно и то же (±5 °C). " +
                                "Расхождение больше 10 °C — признак неисправного датчика. Если датчик ОЖ занижает, ЭБУ дольше держит богатую смесь прогрева — расход растёт.",
                                "On a fully cooled engine the coolant (%.0f °C), intake air (%.0f °C)%s sensors should read almost the same (±5 °C). " +
                                "A difference of more than 10 °C indicates a faulty sensor. If the coolant sensor reads low, the ECU keeps the rich warm-up mixture longer — consumption rises.",
                                "Толық суыған қозғалтқышта СС (%.0f °C), кіріс ауасы (%.0f °C)%s датчиктері бірдей дерлік көрсетуі тиіс (±5 °C). " +
                                "Айырмашылықтың 10 °C шамасынан асуы — датчик ақауының белгісі. СС датчигі көрсеткішті төмендетсе, қозғалтқышты басқару блогы қызуға арналған бай қоспаны ұзағырақ ұстайды — шығын артады.",
                                ect0, iat0, ok(amb0) ? L.trf(" и наружный (%.0f °C)", " and outside air (%.0f °C)", " және сыртқы ауа (%.0f °C)", amb0) : "")));
            else R.findings.add(new Analyzer.Finding(Analyzer.SEV_OK, L.tr("Датчики температуры правдоподобны", "Temperature sensors plausible", "Температура датчиктері шынайы"),
                    L.trf("На холодном моторе показания согласованы (ОЖ %.0f °C, впуск %.0f °C).", "On a cold engine the readings agree (coolant %.0f °C, intake %.0f °C).", "Суық қозғалтқышта көрсеткіштер сәйкес (СС %.0f °C, кіріс %.0f °C).", ect0, iat0)));
        }

        // --- warm-up in the small circuit
        double runT = 0, maxE = Double.NEGATIVE_INFINITY;
        for (int i = 1; i < n; i++) { if (rpm[i] > 300) runT += Math.min(5, tSec[i] - tSec[i - 1]); if (ok(ect[i])) maxE = Math.max(maxE, ect[i]); }
        List<Double> warmRates = new ArrayList<>(), warmRatesMove = new ArrayList<>(), warmRatesIdle = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (!ok(es[i]) || !ok(sl[i]) || !(rpm[i] > 300)) continue;
            if (es[i] >= 30 && es[i] <= 70) {
                warmRates.add(sl[i]);
                if (ok(spd[i]) && spd[i] > 10) warmRatesMove.add(sl[i]); else warmRatesIdle.add(sl[i]);
            }
        }
        double warmRate = median(warmRates);
        if (ok(warmRate)) {
            R.metrics.put(L.tr("Скорость прогрева 30→70 °C", "Warm-up rate 30→70 °C", "Қызу жылдамдығы 30→70 °C"), L.trf("%.1f °C/мин (на ходу %s, на месте %s)", "%.1f °C/min (driving %s, stationary %s)", "%.1f °C/мин (жүрісте %s, орнында %s)", warmRate,
                    warmRatesMove.size() > 5 ? f("%.1f", median(warmRatesMove)) : "—", warmRatesIdle.size() > 5 ? f("%.1f", median(warmRatesIdle)) : "—"));
        }
        double tTo70 = timeTo(tSec, ect, rpm, first, 70);
        if (ect0 < 50 && ok(tTo70)) R.metrics.put(L.tr("Время прогрева до 70 °C", "Warm-up time to 70 °C", "70 °C-қа дейін қызу уақыты"), L.trf("%.1f мин", "%.1f min", "%.1f мин", tTo70 / 60));

        // --- heat-balance signature for ECT ≥ 65: rate while driving vs at idle
        double mvS = 0, mvT = 0, idS = 0, idT = 0;
        for (int i = 1; i < n; i++) {
            if (!ok(ect[i]) || !ok(es[i]) || es[i] < 65 || !(rpm[i] > 300) || !ok(sl[i])) continue;
            double dt = Math.min(5, tSec[i] - tSec[i - 1]);
            if (ok(spd[i]) && spd[i] > 5) { mvS += sl[i] * dt; mvT += dt; } else if (ok(spd[i]) && spd[i] < 1) { idS += sl[i] * dt; idT += dt; }
        }
        double rateMove = mvT > 120 ? mvS / mvT : Double.NaN, rateIdle = idT > 120 ? idS / idT : Double.NaN;
        if (ok(rateMove) || ok(rateIdle))
            R.metrics.put(L.tr("Изменение ОЖ выше 65 °C", "ECT change above 65 °C", "65 °C-тан жоғары СС өзгерісі"), L.trf("на ходу %s, на месте %s °C/мин", "driving %s, stationary %s °C/min", "жүрісте %s, орнында %s °C/мин",
                    ok(rateMove) ? f("%+.1f", rateMove) : "—", ok(rateIdle) ? f("%+.1f", rateIdle) : "—"));

        // --- independent signature of a leaking thermostat: once warm (≥70 °C), ECT is clearly lower at speed
        boolean leakAtSpeed = false;
        {
            boolean warm = false; List<Double> hi = new ArrayList<>(), lo = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                if (ok(es[i]) && es[i] >= 70) warm = true;
                if (!warm || !ok(es[i]) || !(rpm[i] > 300) || !ok(spd[i])) continue;
                if (spd[i] >= 70) hi.add(es[i]); else if (spd[i] > 3 && spd[i] < 55) lo.add(es[i]);
            }
            if (hi.size() > 60 && lo.size() > 60) {
                double mh = mean(hi), ml = mean(lo);
                R.metrics.put(L.tr("ОЖ на скорости ≥70 / в городе (после прогрева)", "ECT at ≥70 km/h / in town (after warm-up)", "СС ≥70 км/сағ жылдамдықта / қалада (қызғаннан кейін)"), f("%.0f / %.0f °C", mh, ml));
                if (ml - mh > 4 && mh < 78) {
                    leakAtSpeed = true;
                    R.findings.add(new Analyzer.Finding(Analyzer.SEV_HIGH, L.tr("Термостат пропускает: мотор остывает на скорости", "Thermostat leaking: engine cools down at speed", "Термостат өткізеді: қозғалтқыш жылдамдықта суиды"),
                            L.trf("После прогрева на скорости ≥70 км/ч ОЖ в среднем %.0f °C, а в городе %.0f °C. Исправный термостат при обдуве радиатора прикрывается " +
                                    "и держит ≈82–90 °C; падение на трассе значит, что жидкость постоянно идёт через радиатор. Мотор недогрет — расход выше.",
                                    "After warm-up, coolant averages %.0f °C at ≥70 km/h but %.0f °C in town. A healthy thermostat partly closes when the radiator gets more airflow " +
                                    "and holds ≈82–90 °C; a drop on the highway means coolant flows through the radiator all the time. The engine runs too cold — consumption is higher.",
                                    "Қызғаннан кейін ≥70 км/сағ жылдамдықта СС орташа %.0f °C, ал қалада %.0f °C. Ақаусыз термостат радиаторды ауа қатты үрлегенде жартылай жабылып, " +
                                    "≈82–90 °C ұстайды; трассада төмендеуі сұйықтықтың үнемі радиатор арқылы өтетінін білдіреді. Қозғалтқыш жеткілікті қызбаған — шығын жоғары.", mh, ml)));
                }
            }
        }

        // --- thermostat opening: a real plateau (or overshoot+dip) that is NOT followed by further rise.
        // In severe cold the warm-up just slows down; that is not an opening.
        double warmRef = ok(warmRate) ? Math.max(warmRate, 1.0) : 3.0;
        int openIdx = -1;
        double peak = Double.NEGATIVE_INFINITY; int peakIdx = -1;
        for (int i = 0; i < n; i++) {
            if (!ok(es[i])) continue;
            if (es[i] > peak) { peak = es[i]; peakIdx = i; }
            if (es[i] < 70) continue;
            boolean flat = ok(sl[i]) && sl[i] <= Math.max(0.3, 0.25 * warmRef) && sustained(tSec, sl, i, 60, Math.max(0.5, 0.3 * warmRef));
            boolean dip = peak >= 74 && peak - es[i] >= 2.0 && ok(spd[i]) && spd[i] > 5; // drop while driving, not idle heat loss
            if (!flat && !dip) continue;
            int cand = dip ? peakIdx : i;
            double base = es[cand];
            // look ahead: a thermostat that opened keeps ECT within a few degrees for the REST of the record;
            // if ECT later climbs well above the candidate (e.g. at idle), the thermostat was still closed.
            double ahead = 0, maxAhead = base, maxLater = base; boolean drove = false;
            for (int j = cand + 1; j < n; j++) {
                if (rpm[j] > 300) ahead += Math.min(5, tSec[j] - tSec[j - 1]);
                if (ok(es[j])) { maxLater = Math.max(maxLater, es[j]); if (ahead < 480) maxAhead = Math.max(maxAhead, es[j]); }
                if (ahead < 480 && ok(spd[j]) && spd[j] > 15) drove = true;
            }
            if (maxAhead - base > 3.0) continue;                // still warming up right after → not an opening
            if (base < 80 && maxLater - base > 5.0) continue;   // reached clearly higher later → plateau was heat balance
            if (ahead < (dip ? 120 : 240)) continue;             // too little data after the candidate to confirm it
            if (base < 80 && !drove && !dip) continue;           // a slow climb at idle is not an opening
            if (base < OPEN_MIN && !drove) continue;             // idle-only plateau in the cold = heat balance, not thermostat
            openIdx = cand; break;
        }
        // engine already warm at start: thermostat is regulating from the beginning
        if (openIdx < 0 && ect0 >= 80) openIdx = first;
        R.openIdx = openIdx;
        final boolean heatLimited = ok(rateMove) && rateMove > 0.25 && (!ok(rateIdle) || rateIdle < rateMove - 0.25);
        if (openIdx >= 0) {
            R.openTemp = ect0 >= 80 && openIdx == first ? Double.NaN : maxAround(ect, tSec, openIdx, 30);
            for (int i = 0; i < n; i++) R.phase[i] = ok(ect[i]) ? (i < openIdx ? 0 : 1) : -1;
            if (ok(R.openTemp)) {
                R.metrics.put(L.tr("Открытие термостата (оценка)", "Thermostat opening (estimate)", "Термостаттың ашылуы (бағалау)"), L.trf("≈ %.0f °C через %.1f мин после старта", "≈ %.0f °C, %.1f min after start", "≈ %.0f °C, старттан %.1f мин кейін", R.openTemp, (tSec[openIdx] - tSec[first]) / 60));
                if (R.openTemp < OPEN_MIN)
                    R.findings.add(new Analyzer.Finding(Analyzer.SEV_HIGH, L.tr("Термостат открывается слишком рано", "Thermostat opens too early", "Термостат тым ерте ашылады"),
                            L.trf("На ходу температура остановилась на ≈%.0f °C и дальше не росла (штатный термостат QR25DE начинает открываться при ≈82 °C). " +
                                    "Вероятно, термостат приоткрыт постоянно или установлен низкотемпературный: часть жидкости всё время идёт через радиатор, " +
                                    "мотор работает недогретым — смесь богаче, расход выше. Проверьте рукой верхний патрубок радиатора при ОЖ 70–75 °C: горячий — термостат пропускает.",
                                    "While driving, the temperature stopped at ≈%.0f °C and did not rise further (the stock QR25DE thermostat starts to open at ≈82 °C). " +
                                    "The thermostat is probably stuck slightly open or a low-temperature one is fitted: some coolant flows through the radiator all the time, " +
                                    "the engine runs too cold — richer mixture, higher consumption. Feel the upper radiator hose by hand at 70–75 °C coolant: if it is hot, the thermostat is leaking.",
                                    "Жүріс кезінде температура ≈%.0f °C шамасында тоқтап, одан әрі көтерілмеді (QR25DE штаттық термостаты ≈82 °C-та ашыла бастайды). " +
                                    "Термостат үнемі сәл ашық тұрған немесе төмен температуралы термостат орнатылған болуы ықтимал: сұйықтықтың бір бөлігі үнемі радиатор арқылы өтеді, " +
                                    "қозғалтқыш жеткілікті қызбай жұмыс істейді — қоспа байырақ, шығын жоғары. СС 70–75 °C болғанда радиатордың жоғарғы патрубогын қолмен тексеріңіз: ыстық болса — термостат өткізеді.", R.openTemp)));
                else if (R.openTemp > OPEN_MAX + 5)
                    R.findings.add(new Analyzer.Finding(Analyzer.SEV_WARN, L.tr("Термостат открывается поздно", "Thermostat opens late", "Термостат кеш ашылады"),
                            L.trf("Температура росла до ≈%.0f °C, прежде чем стабилизироваться (ожидается ≈82–90 °C). Термостат может подклинивать, либо " +
                                    "это работа вентилятора/радиатора на пределе. Следите за перегревом.",
                                    "The temperature rose to ≈%.0f °C before stabilising (≈82–90 °C expected). The thermostat may be sticking, or " +
                                    "the fan/radiator is working at its limit. Watch for overheating.",
                                    "Температура тұрақтанғанға дейін ≈%.0f °C шамасына көтерілді (күтілетіні ≈82–90 °C). Термостат кептеліп қалуы мүмкін, не болмаса " +
                                    "желдеткіш/радиатор шегінде жұмыс істеп тұр. Қызып кетуді қадағалаңыз.", R.openTemp)));
                else if (R.openTemp < 80)
                    R.findings.add(new Analyzer.Finding(Analyzer.SEV_INFO, L.trf("Рост температуры остановился около %d °C", "Temperature rise stopped at about %d °C", "Температураның өсуі шамамен %d °C-та тоқтады", Math.round(R.openTemp)),
                            L.trf("На ходу ОЖ держалась около %.0f °C — чуть ниже штатного открытия термостата (≈82 °C)%s. Это может быть начало открытия " +
                                    "(в т. ч. неоригинальный термостат на 76–80 °C) или просто нехватка тепла при морозе и малой нагрузке. " +
                                    "Различить поможет поездка 15–20 мин на 60–80 км/ч с печкой на минимуме: исправный штатный термостат даст 82–90 °C.",
                                    "While driving, coolant stayed at about %.0f °C — slightly below the stock thermostat opening point (≈82 °C)%s. This may be the start of opening " +
                                    "(including a non-genuine 76–80 °C thermostat) or simply not enough heat in frost at low load. " +
                                    "A 15–20 min drive at 60–80 km/h with the cabin heater at minimum will tell: a healthy stock thermostat will give 82–90 °C.",
                                    "Жүріс кезінде СС шамамен %.0f °C деңгейінде тұрды — термостаттың штаттық ашылуынан сәл төмен (≈82 °C)%s. Бұл ашылудың басы болуы мүмкін " +
                                    "(соның ішінде 76–80 °C-қа арналған түпнұсқа емес термостат) немесе жай ғана аязда және аз жүктемеде жылудың жетіспеуі. " +
                                    "Ажырату үшін пешті ең азға қойып, 60–80 км/сағ жылдамдықпен 15–20 мин жүріңіз: ақаусыз штаттық термостат 82–90 °C береді.",
                                    R.openTemp, ok(R.ambientEst) ? L.trf(", на улице ≈%.0f °C", ", outside ≈%.0f °C", ", сыртта ≈%.0f °C", R.ambientEst) : "")));
                else
                    R.findings.add(new Analyzer.Finding(Analyzer.SEV_OK, L.tr("Термостат открывается вовремя", "Thermostat opens on time", "Термостат уақытында ашылады"),
                            L.trf("Переход с малого круга на большой — около %.0f °C, в пределах нормы (штатно ≈82 °C).",
                                    "Switch from the small circuit to the big circuit at about %.0f °C — within normal limits (stock ≈82 °C).",
                                    "Кіші шеңберден үлкен шеңберге өту — шамамен %.0f °C, қалыпты шекте (штаттық ≈82 °C).", R.openTemp)));
            } else R.metrics.put(L.tr("Открытие термостата", "Thermostat opening", "Термостаттың ашылуы"), L.tr("мотор был уже прогрет на старте", "engine was already warm at start", "қозғалтқыш старт кезінде қызып тұрған"));
        } else {
            for (int i = 0; i < n; i++) R.phase[i] = ok(ect[i]) ? 0 : -1;
            String ambTxt = ok(R.ambientEst) ? L.trf(" при ≈%.0f °C на улице", " at ≈%.0f °C outside", " (сыртта ≈%.0f °C)", R.ambientEst) : "";
            if (maxE > 98)
                R.findings.add(new Analyzer.Finding(Analyzer.SEV_HIGH, L.tr("Термостат не открылся — признаки перегрева", "Thermostat did not open — signs of overheating", "Термостат ашылмады — қызып кету белгілері"),
                        L.trf("Температура дошла до %.0f °C без признаков открытия термостата. Возможна заклинившая в закрытом положении заслонка, " +
                                "воздушная пробка или неисправность циркуляции (помпа). Опасно для двигателя.",
                                "The temperature reached %.0f °C with no sign of the thermostat opening. Possibly the valve is stuck closed, " +
                                "an air lock or a circulation fault (water pump). Dangerous for the engine.",
                                "Температура термостаттың ашылу белгілерінсіз %.0f °C-қа жетті. Жапқыштың жабық күйде кептеліп қалуы, " +
                                "ауа тығыны немесе айналымның ақауы (помпа) мүмкін. Қозғалтқышқа қауіпті.", maxE)));
            else if (leakAtSpeed) { /* already reported */ }
            else if (heatLimited && maxE >= 65)
                R.findings.add(new Analyzer.Finding(Analyzer.SEV_INFO, L.tr("Мотору не хватает тепла дойти до 82 °C", "Engine lacks the heat to reach 82 °C", "Қозғалтқышқа 82 °C-қа жету үшін жылу жетпейді"),
                        L.trf("За запись ОЖ дошла до %.0f °C%s. На ходу температура растёт (%+.1f °C/мин), на месте — %s. Так ведёт себя закрытый термостат, " +
                                "когда мороз, печка и малая нагрузка забирают почти всё тепло: признаков открытого термостата нет. Помогут утеплитель решётки радиатора, " +
                                "более длинные поездки и меньше холостого хода. Для уверенности проверьте рукой верхний патрубок радиатора при ОЖ 70–75 °C — он должен быть холодным.",
                                "During the log coolant reached %.0f °C%s. While driving the temperature rises (%+.1f °C/min), when stationary — %s. This is how a closed thermostat behaves " +
                                "when frost, the cabin heater and low load take almost all the heat: there are no signs of an open thermostat. A radiator grille cover, " +
                                "longer trips and less idling will help. To be sure, feel the upper radiator hose by hand at 70–75 °C coolant — it should be cold.",
                                "Жазба барысында СС %.0f °C-қа дейін жетті%s. Жүріс кезінде температура өседі (%+.1f °C/мин), орнында — %s. Аяз, пеш және аз жүктеме жылудың барлығын дерлік " +
                                "алып кеткенде жабық термостат осылай әрекет етеді: ашық термостаттың белгілері жоқ. Радиатор торының жапқышы, " +
                                "ұзағырақ сапарлар және бос жүрісті азайту көмектеседі. Сенімді болу үшін СС 70–75 °C болғанда радиатордың жоғарғы патрубогын қолмен тексеріңіз — ол суық болуы тиіс.",
                                maxE, ambTxt, rateMove, ok(rateIdle) ? L.trf("%+.1f °C/мин", "%+.1f °C/min", "%+.1f °C/мин", rateIdle) : L.tr("нет данных", "no data", "деректер жоқ"))));
            else if (runT > 20 * 60 && maxE < 70)
                R.findings.add(new Analyzer.Finding(Analyzer.SEV_HIGH, L.tr("Двигатель не выходит на рабочую температуру", "Engine does not reach operating temperature", "Қозғалтқыш жұмыс температурасына шықпайды"),
                        L.trf("За %.0f мин работы ОЖ прогрелась только до %.0f °C%s. Наиболее вероятно — термостат постоянно открыт " +
                                "(жидкость сразу идёт на большой круг), реже — датчик температуры.",
                                "In %.0f min of running, coolant warmed up only to %.0f °C%s. Most likely the thermostat is stuck open " +
                                "(coolant goes straight to the big circuit), less often the temperature sensor.",
                                "%.0f мин жұмыс ішінде СС тек %.0f °C-қа дейін қызды%s. Ең ықтималы — термостат үнемі ашық " +
                                "(сұйықтық бірден үлкен шеңберге кетеді), сирегірек — температура датчигі.", runT / 60, maxE, ambTxt)));
            else
                R.findings.add(new Analyzer.Finding(Analyzer.SEV_INFO, L.tr("Мотор не успел выйти на рабочий режим", "Engine did not have time to reach operating temperature", "Қозғалтқыш жұмыс режиміне шығып үлгермеді"),
                        L.trf("За запись ОЖ дошла до %.0f °C%s — момент открытия термостата не зафиксирован. Для проверки системы охлаждения нужна поездка 25+ минут, лучше с участком 60–80 км/ч.",
                                "During the log coolant reached %.0f °C%s — the thermostat opening was not detected. Checking the cooling system needs a trip of 25+ minutes, preferably with a stretch at 60–80 km/h.",
                                "Жазба барысында СС %.0f °C-қа дейін жетті%s — термостаттың ашылу сәті тіркелмеді. Салқындату жүйесін тексеру үшін 25+ минуттық сапар қажет, жақсысы 60–80 км/сағ жылдамдықтағы бөлігімен.", maxE, ambTxt)));
        }
        R.metrics.put(L.tr("Максимальная температура ОЖ", "Maximum ECT", "СС максималды температурасы"), f("%.0f °C", maxE));

        // --- regulation in the big circuit
        if (openIdx >= 0) {
            List<Double> all = new ArrayList<>(), fastV = new ArrayList<>(), slowV = new ArrayList<>(), xs = new ArrayList<>(), ys = new ArrayList<>();
            double regT = 0, inBand = 0, over100 = 0, driveT = 0;
            List<Double> driveV = new ArrayList<>();
            for (int i = Math.max(1, openIdx); i < n; i++) {
                if (!ok(ect[i]) || !(rpm[i] > 300)) continue;
                double dt = Math.min(5, tSec[i] - tSec[i - 1]);
                regT += dt; all.add(ect[i]);
                if (ect[i] >= 80 && ect[i] <= 100) inBand += dt;
                if (ect[i] > 100) over100 += dt;
                if (ok(spd[i]) && spd[i] > 5) { driveV.add(ect[i]); driveT += dt; }
                if (ok(spd[i])) {
                    if (spd[i] >= 70) fastV.add(ect[i]); else if (spd[i] < 30) slowV.add(ect[i]);
                    if (spd[i] > 5) { xs.add(spd[i]); ys.add(ect[i]); }
                }
            }
            if (regT > 120) {
                double mean = mean(all), sd = sd(all), p5 = pct(all, 5), p95 = pct(all, 95);
                R.metrics.put(L.tr("Рабочий режим (большой круг)", "Operating mode (big circuit)", "Жұмыс режимі (үлкен шеңбер)"), L.trf("средн. %.0f °C, диапазон %.0f…%.0f °C (5–95%%), σ %.1f", "avg. %.0f °C, range %.0f…%.0f °C (5–95%%), σ %.1f", "орт. %.0f °C, ауқым %.0f…%.0f °C (5–95%%), σ %.1f", mean, p5, p95, sd));
                R.metrics.put(L.tr("Время в норме 80–100 °C", "Time within normal 80–100 °C", "Қалыпты 80–100 °C шегіндегі уақыт"), f("%.0f%%", inBand / regT * 100));
                double mFast = mean(fastV), mSlow = mean(slowV);
                if (fastV.size() > 20 && slowV.size() > 20) R.metrics.put(L.tr("ОЖ при ≥70 км/ч / <30 км/ч", "ECT at ≥70 km/h / <30 km/h", "СС ≥70 км/сағ / <30 км/сағ кезінде"), f("%.0f / %.0f °C", mFast, mSlow));
                double corr = corr(xs, ys);
                double drop = (fastV.size() > 20 && slowV.size() > 20) ? mSlow - mFast : Double.NaN;
                if (xs.size() > 30 && ok(corr)) R.metrics.put(L.tr("Зависимость температуры от скорости", "Temperature vs speed", "Температураның жылдамдыққа тәуелділігі"),
                        ok(drop) ? L.trf("на скорости ниже на %.1f °C (r = %.2f) — %s", "%.1f °C lower at speed (r = %.2f) — %s", "жылдамдықта %.1f °C төмен (r = %.2f) — %s", drop, corr, drop > 6 ? L.tr("термостат не держит", "thermostat not holding", "термостат ұстамайды") : drop > 3 ? L.tr("заметно", "noticeable", "байқалады") : L.tr("норма", "normal", "қалыпты"))
                                : f("r = %.2f", corr));

                boolean coolsAtSpeed = fastV.size() > 20 && slowV.size() > 20 && mSlow - mFast > 6;
                if (coolsAtSpeed || (ok(corr) && corr < -0.5 && p5 < 78 && (!ok(drop) || drop > 3)))
                    R.findings.add(new Analyzer.Finding(Analyzer.SEV_HIGH, L.tr("Термостат не удерживает температуру", "Thermostat does not hold temperature", "Термостат температураны ұстап тұрмайды"),
                            L.trf("После прогрева температура зависит от скорости: на ходу ≥70 км/ч ≈%.0f °C, медленно ≈%.0f °C. Исправный термостат прикрывается и держит " +
                                    "ОЖ ≈85–95 °C независимо от обдува радиатора. Значит заслонка не закрывается полностью и большой круг открыт постоянно. " +
                                    "Мотор недогрет, смесь обогащается — типично +1…3 л/100 км зимой.",
                                    "After warm-up the temperature depends on speed: ≈%.0f °C at ≥70 km/h, ≈%.0f °C when driving slowly. A healthy thermostat partly closes and holds " +
                                    "coolant at ≈85–95 °C regardless of radiator airflow. So the valve does not close fully and the big circuit is open all the time. " +
                                    "The engine runs too cold and the mixture is enriched — typically +1…3 L/100 km in winter.",
                                    "Қызғаннан кейін температура жылдамдыққа тәуелді: ≥70 км/сағ жүрісте ≈%.0f °C, баяу жүрісте ≈%.0f °C. Ақаусыз термостат жартылай жабылып, " +
                                    "радиаторды ауа үрлеуіне қарамастан СС-ны ≈85–95 °C деңгейінде ұстайды. Демек, жапқыш толық жабылмайды және үлкен шеңбер үнемі ашық. " +
                                    "Қозғалтқыш жеткілікті қызбаған, қоспа байиды — қыста әдетте +1…3 л/100 км.", mFast, mSlow)));
                else if (p95 - p5 <= 10 && mean >= 82 && mean <= 98)
                    R.findings.add(new Analyzer.Finding(Analyzer.SEV_OK, L.tr("Регулирование температуры в норме", "Temperature regulation normal", "Температураны реттеу қалыпты"),
                            L.trf("На большом круге ОЖ держится %.0f…%.0f °C (среднее %.0f) — термостат регулирует нормально.",
                                    "In the big circuit coolant stays at %.0f…%.0f °C (average %.0f) — the thermostat regulates normally.",
                                    "Үлкен шеңберде СС %.0f…%.0f °C деңгейінде тұрады (орташа %.0f) — термостат қалыпты реттейді.", p5, p95, mean)));
                else if (driveT >= 180 && mean(driveV) < 80) {
                    double md = mean(driveV);
                    boolean cold = ok(R.ambientEst) && R.ambientEst <= -10;
                    if (heatLimited || cold)
                        R.findings.add(new Analyzer.Finding(Analyzer.SEV_INFO, L.tr("Рабочая температура ниже нормы из-за мороза", "Operating temperature below normal due to frost", "Аязға байланысты жұмыс температурасы қалыптан төмен"),
                                L.trf("В движении после прогрева в среднем %.0f °C (норма ≈85–95)%s. На ходу температура растёт, на стоянке с печкой падает — " +
                                        "так работает закрытый термостат при нехватке тепла, а не открытый. Утеплитель решётки радиатора и более длинные поездки поднимут температуру. " +
                                        "Для уверенности: при ОЖ 70–75 °C верхний патрубок радиатора должен быть холодным.",
                                        "While driving after warm-up the average is %.0f °C (normal ≈85–95)%s. The temperature rises while driving and drops when parked with the cabin heater on — " +
                                        "this is a closed thermostat short of heat, not an open one. A radiator grille cover and longer trips will raise the temperature. " +
                                        "To be sure: at 70–75 °C coolant the upper radiator hose should be cold.",
                                        "Қызғаннан кейін қозғалыста орташа %.0f °C (қалыпты ≈85–95)%s. Жүріс кезінде температура өседі, тұрақта пеш қосулы кезде төмендейді — " +
                                        "ашық емес, жылу жетіспегендегі жабық термостат осылай жұмыс істейді. Радиатор торының жапқышы және ұзағырақ сапарлар температураны көтереді. " +
                                        "Сенімді болу үшін: СС 70–75 °C болғанда радиатордың жоғарғы патрубогы суық болуы тиіс.", md,
                                        ok(R.ambientEst) ? L.trf(", на улице ≈%.0f °C", ", outside ≈%.0f °C", ", сыртта ≈%.0f °C", R.ambientEst) : "")));
                    else
                        R.findings.add(new Analyzer.Finding(Analyzer.SEV_WARN, L.tr("Рабочая температура занижена", "Operating temperature too low", "Жұмыс температурасы төмен"),
                                L.trf("В движении после прогрева в среднем %.0f °C (норма ≈85–95). Возможен частично открытый или низкотемпературный термостат. " +
                                        "Проверьте рукой верхний патрубок радиатора при ОЖ 70–75 °C: горячий — термостат пропускает.",
                                        "While driving after warm-up the average is %.0f °C (normal ≈85–95). The thermostat may be partly open or a low-temperature type. " +
                                        "Feel the upper radiator hose by hand at 70–75 °C coolant: if it is hot, the thermostat is leaking.",
                                        "Қызғаннан кейін қозғалыста орташа %.0f °C (қалыпты ≈85–95). Термостат ішінара ашық немесе төмен температуралы болуы мүмкін. " +
                                        "СС 70–75 °C болғанда радиатордың жоғарғы патрубогын қолмен тексеріңіз: ыстық болса — термостат өткізеді.", md)));
                }

                if (over100 > 60 || maxE > 105)
                    R.findings.add(new Analyzer.Finding(maxE > 105 ? Analyzer.SEV_HIGH : Analyzer.SEV_WARN, L.tr("Высокая температура ОЖ", "High coolant temperature", "СС температурасы жоғары"),
                            L.trf("Выше 100 °C %.1f мин, максимум %.0f °C. Проверьте уровень антифриза, работу вентилятора радиатора, чистоту радиатора, " +
                                    "отсутствие воздушной пробки и газов в системе.",
                                    "Above 100 °C for %.1f min, maximum %.0f °C. Check the coolant level, radiator fan operation, radiator cleanliness, " +
                                    "and that there is no air lock or combustion gas in the system.",
                                    "100 °C-тан жоғары %.1f мин, ең көбі %.0f °C. Антифриз деңгейін, радиатор желдеткішінің жұмысын, радиатордың тазалығын, " +
                                    "жүйеде ауа тығыны мен газдардың жоқтығын тексеріңіз.", over100 / 60, maxE)));
            }

            // --- closing behaviour: episodes when ECT fell below the opening point, did it recover?
            double ref = ok(R.openTemp) ? R.openTemp : 82;
            int recovered = 0, notRecovered = 0;
            double worstLowMin = 0;
            int i = Math.max(openIdx, first);
            while (i < n) {
                if (ok(es[i]) && es[i] < ref - 5 && rpm[i] > 300) {
                    int s = i;
                    while (i < n && (!ok(es[i]) || es[i] < ref - 2)) i++;
                    double dur = tSec[Math.min(i, n - 1)] - tSec[s];
                    if (dur < 45) continue;
                    boolean rec = i < n;
                    if (rec) recovered++; else { notRecovered++; }
                    worstLowMin = Math.max(worstLowMin, dur / 60);
                } else i++;
            }
            if (recovered + notRecovered > 0) {
                R.metrics.put(L.tr("Падения ниже точки открытия", "Drops below opening point", "Ашылу нүктесінен төмен түсулер"), L.trf("%d раз(а), восстановилась: %d, самое долгое %.1f мин", "%d time(s), recovered: %d, longest %.1f min", "%d рет, қалпына келді: %d, ең ұзағы %.1f мин", recovered + notRecovered, recovered, worstLowMin));
                if (notRecovered > 0 && worstLowMin > 3)
                    R.findings.add(new Analyzer.Finding(Analyzer.SEV_HIGH, L.tr("Термостат не закрывается", "Thermostat does not close", "Термостат жабылмайды"),
                            L.trf("Температура опустилась ниже точки открытия и не вернулась (%.1f мин до конца записи). Исправный термостат при остывании " +
                                    "закрывается, жидкость уходит на малый круг и температура быстро восстанавливается.",
                                    "The temperature fell below the opening point and did not come back (%.1f min until the end of the log). A healthy thermostat closes " +
                                    "as the engine cools, coolant goes to the small circuit and the temperature recovers quickly.",
                                    "Температура ашылу нүктесінен төмен түсіп, қайта көтерілмеді (жазба соңына дейін %.1f мин). Ақаусыз термостат суығанда " +
                                    "жабылады, сұйықтық кіші шеңберге кетеді де, температура тез қалпына келеді.", worstLowMin)));
                else if (recovered > 0 && worstLowMin <= 4)
                    R.findings.add(new Analyzer.Finding(Analyzer.SEV_OK, L.tr("Термостат закрывается", "Thermostat closes", "Термостат жабылады"),
                            L.trf("После кратковременных падений температуры (%d) она возвращалась к рабочей за ≤%.0f мин — термостат прикрывается.",
                                    "After brief temperature drops (%d) it returned to operating temperature within ≤%.0f min — the thermostat partly closes as it should.",
                                    "Температураның қысқа төмендеулерінен (%d) кейін ол ≤%.0f мин ішінде жұмыс деңгейіне қайтты — термостат жартылай жабылады.", recovered, Math.ceil(worstLowMin))));
            } else if (regT > 300) {
                R.metrics.put(L.tr("Падения ниже точки открытия", "Drops below opening point", "Ашылу нүктесінен төмен түсулер"), L.tr("не было", "none", "болған жоқ"));
            }

            // --- radiator fan cycling at idle (sawtooth 94–102 °C)
            int cycles = 0; boolean up = false; double lastMin = Double.POSITIVE_INFINITY, lastMax = Double.NEGATIVE_INFINITY;
            for (int k = Math.max(1, openIdx); k < n; k++) {
                if (!ok(es[k]) || !ok(spd[k]) || spd[k] > 2 || es[k] < 90) { up = false; lastMin = Double.POSITIVE_INFINITY; lastMax = Double.NEGATIVE_INFINITY; continue; }
                lastMin = Math.min(lastMin, es[k]); lastMax = Math.max(lastMax, es[k]);
                if (!up && es[k] - lastMin >= 2.5) { up = true; lastMax = es[k]; }
                else if (up && lastMax - es[k] >= 2.5) { cycles++; up = false; lastMin = es[k]; }
            }
            if (cycles > 0) R.metrics.put(L.tr("Циклы вентилятора на ХХ (оценка)", "Radiator fan cycles at idle (estimate)", "Бос жүрістегі радиатор желдеткішінің циклдері (бағалау)"), f("%d", cycles));
        }
        return R;
    }

    private static boolean sustained(double[] t, double[] sl, int i, double sec, double lim) {
        for (int j = i; j < sl.length && t[j] - t[i] <= sec; j++) if (ok(sl[j]) && sl[j] > lim) return false;
        return true;
    }

    private static double maxAround(double[] y, double[] t, int i, double sec) {
        double m = Double.NEGATIVE_INFINITY;
        for (int j = 0; j < y.length; j++) if (Math.abs(t[j] - t[i]) <= sec && ok(y[j])) m = Math.max(m, y[j]);
        return m;
    }

    private static double timeTo(double[] t, double[] e, double[] rpm, int first, double target) {
        double tt = 0;
        for (int i = first + 1; i < e.length; i++) {
            if (rpm[i] > 300) tt += Math.min(5, t[i] - t[i - 1]);
            if (ok(e[i]) && e[i] >= target) return tt;
        }
        return Double.NaN;
    }

    static double median(List<Double> l) {
        if (l.isEmpty()) return Double.NaN;
        List<Double> c = new ArrayList<>(l); java.util.Collections.sort(c);
        return c.get(c.size() / 2);
    }
    static double pct(List<Double> l, double p) {
        if (l.isEmpty()) return Double.NaN;
        List<Double> c = new ArrayList<>(l); java.util.Collections.sort(c);
        return c.get((int) Math.min(c.size() - 1, Math.max(0, Math.round(p / 100.0 * (c.size() - 1)))));
    }
    static double mean(List<Double> l) { double s = 0; for (double v : l) s += v; return l.isEmpty() ? Double.NaN : s / l.size(); }
    static double sd(List<Double> l) { double m = mean(l), s = 0; for (double v : l) s += (v - m) * (v - m); return l.size() < 2 ? 0 : Math.sqrt(s / (l.size() - 1)); }
    static double corr(List<Double> x, List<Double> y) {
        if (x.size() < 3) return Double.NaN;
        double mx = mean(x), my = mean(y), sxy = 0, sxx = 0, syy = 0;
        for (int i = 0; i < x.size(); i++) { double a = x.get(i) - mx, b = y.get(i) - my; sxy += a * b; sxx += a * a; syy += b * b; }
        return (sxx < 1e-9 || syy < 1e-9) ? Double.NaN : sxy / Math.sqrt(sxx * syy);
    }
}

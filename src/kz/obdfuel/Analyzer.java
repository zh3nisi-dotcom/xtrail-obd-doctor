package kz.obdfuel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Rule-based analysis of a log for causes of increased fuel consumption.
 * Tuned for Nissan X-Trail T32 2.5 (QR25DE, CVT JF016E); thresholds are approximate guides.
 */
public class Analyzer {

    public static final int SEV_OK = 0, SEV_INFO = 1, SEV_WARN = 2, SEV_HIGH = 3;
    public static final double DISPLACEMENT_L = 2.488;

    public static class Finding {
        public final int severity;
        public final String title;
        public final String text;
        Finding(int s, String t, String x) { severity = s; title = t; text = x; }
    }

    public static class Line {
        public final String name; public final double[] y; public final int color;
        Line(String name, double[] y, int color) { this.name = name; this.y = y; this.color = color; }
    }

    public static class Series {
        public final String title, unit;
        public final double[] x;
        public final List<Line> lines = new ArrayList<>();
        public final List<Double> refs = new ArrayList<>();
        public double[] band; // optional {lo, hi} shaded normal range
        Series(String title, String unit, double[] x) { this.title = title; this.unit = unit; this.x = x; }
        Series(String title, String unit, double[] x, double[] y, int color, double refLine) {
            this(title, unit, x); lines.add(new Line(title, y, color)); if (!Double.isNaN(refLine)) refs.add(refLine);
        }
        Series line(String name, double[] y, int color) { lines.add(new Line(name, y, color)); return this; }
        Series ref(double v) { refs.add(v); return this; }
    }

    /** min / mean / max of one logged parameter. */
    public static class Stat {
        public final String label, unit, fmt; public final double min, mean, max; public final int count;
        Stat(String label, String unit, String fmt, double min, double mean, double max, int count) {
            this.label = label; this.unit = unit; this.fmt = fmt; this.min = min; this.mean = mean; this.max = max; this.count = count;
        }
    }

    public static class Report {
        public final Map<String, String> summary = new LinkedHashMap<>();
        public final List<Finding> findings = new ArrayList<>();
        public final Map<String, String> cooling = new LinkedHashMap<>();
        public final List<Finding> coolingFindings = new ArrayList<>();
        public final Map<String, String> meta = new LinkedHashMap<>();
        public final List<Stat> stats = new ArrayList<>();
        public final List<Series> charts = new ArrayList<>();
    }

    private static String f(String fmt, Object... a) { return String.format(Locale.US, fmt, a); }

    private static boolean ok(double v) { return !Double.isNaN(v); }

    /** Weighted accumulator. */
    private static class Acc {
        double sw, s, min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY; int n;
        void add(double v, double w) { if (!ok(v)) return; sw += w; s += v * w; n++; min = Math.min(min, v); max = Math.max(max, v); }
        double mean() { return sw > 0 ? s / sw : Double.NaN; }
    }

    public static Report analyze(LogData d, double calib) {
        Report r = new Report();
        int n = d.n;
        if (n < 5) {
            r.findings.add(new Finding(SEV_HIGH, L.tr("Слишком короткая запись", "Log too short", "Жазба тым қысқа"), L.tr("В записи меньше 5 строк — анализировать нечего.", "The log has fewer than 5 rows — nothing to analyze.", "Жазбада 5 жолдан аз — талдайтын ештеңе жоқ.")));
            return r;
        }
        double[] t = d.get("t_ms"), rpm = d.get("rpm"), spd = d.get("speed"), maf = d.get("maf"),
                load = d.get("load"), stft = d.get("stft"), ltft = d.get("ltft"), ect = d.get("coolant"),
                iat = d.get("iat"), map = d.get("map"), fss = d.get("fuel_status"), lamCmd = d.get("lambda_cmd"),
                o2l = d.get("o2_lambda"), volt = d.get("volt"), fuelLvl = d.get("fuel_level"),
                amb = d.get("ambient"), ecuRate = d.get("fuel_rate_ecu"), pedal = d.get("pedal");

        // carry forward slow PIDs so each row has the last known value
        for (double[] a : new double[][]{ltft, ect, iat, map, fss, lamCmd, o2l, volt, fuelLvl, amb, stft, load, maf, pedal}) {
            double last = Double.NaN;
            for (int i = 0; i < n; i++) { if (ok(a[i])) last = a[i]; else a[i] = last; }
        }

        double[] dt = new double[n];
        double[] lph = new double[n];
        boolean[] cut = new boolean[n];
        for (int i = 0; i < n; i++) {
            dt[i] = i == 0 ? 0 : Math.max(0, Math.min(5.0, (t[i] - t[i - 1]) / 1000.0));
            cut[i] = LogData.isFuelCut(rpm[i], spd[i], load[i], fss[i])
                    || (ok(pedal[i]) && pedal[i] <= 1 && ok(spd[i]) && spd[i] > 15 && ok(rpm[i]) && rpm[i] > 1000 && ok(load[i]) && load[i] < 25);
            lph[i] = LogData.fuelLph(maf[i], stft[i], ltft[i], lamCmd[i], rpm[i], spd[i], load[i], fss[i], ecuRate[i], calib);
        }

        // ---------------- totals ----------------
        double runT = 0, idleT = 0, distKm = 0, fuelL = 0, idleFuel = 0, movingT = 0;
        for (int i = 1; i < n; i++) {
            boolean running = ok(rpm[i]) && rpm[i] > 300;
            if (!running) continue;
            runT += dt[i];
            double v = ok(spd[i]) ? spd[i] : 0;
            distKm += v * dt[i] / 3600.0;
            double fl = ok(lph[i]) ? lph[i] * dt[i] / 3600.0 : 0;
            fuelL += fl;
            if (v < 1) { idleT += dt[i]; idleFuel += fl; } else movingT += dt[i];
        }
        double avgMoving = movingT > 0 ? distKm / (movingT / 3600.0) : 0;
        r.summary.put(L.tr("Время работы двигателя", "Engine running time", "Қозғалтқыштың жұмыс уақыты"), L.trf("%.1f мин", "%.1f min", "%.1f мин", runT / 60));
        r.summary.put(L.tr("Пробег по записи", "Distance in log", "Жазба бойынша жүрілген жол"), L.trf("%.1f км", "%.1f km", "%.1f км", distKm));
        r.summary.put(L.tr("Топливо (оценка)", "Fuel used (estimate)", "Отын (бағалау)"), L.trf("%.2f л", "%.2f L", "%.2f л", fuelL));
        if (distKm >= 1) r.summary.put(L.tr("Средний расход", "Average consumption", "Орташа шығын"), L.trf("%.1f л/100 км", "%.1f L/100 km", "%.1f л/100 км", fuelL / distKm * 100));
        r.summary.put(L.tr("Холостой ход", "Idle", "Бос жүріс"), L.trf("%.0f%% времени, %.2f л", "%.0f%% of time, %.2f L", "уақыттың %.0f%%, %.2f л", runT > 0 ? idleT / runT * 100 : 0, idleFuel));
        if (avgMoving > 0) r.summary.put(L.tr("Средняя скорость в движении", "Average moving speed", "Қозғалыстағы орташа жылдамдық"), L.trf("%.0f км/ч", "%.0f km/h", "%.0f км/сағ", avgMoving));
        r.summary.put(L.tr("Источник расхода", "Consumption source", "Шығын көзі"), d.has("fuel_rate_ecu") ? L.tr("PID 5E (данные ЭБУ)", "PID 5E (ECU data)", "PID 5E (қозғалтқышты басқару блогының деректері)") : L.trf("расчёт по ДМРВ, коэфф. %.2f", "calculated from MAF, correction factor %.2f", "ДМРВ бойынша есеп, түзету коэффициенті %.2f", calib));
        String startTs = d.meta.get("start");
        if (startTs != null) r.summary.put(L.tr("Начало записи", "Log start", "Жазбаның басталуы"), startTs);

        // ---------------- DTCs ----------------
        String dtcS = d.meta.containsKey("dtc_stored") ? d.meta.get("dtc_stored") : "";
        String dtcP = d.meta.containsKey("dtc_pending") ? d.meta.get("dtc_pending") : "";
        if (!dtcS.isEmpty() || !dtcP.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            if (!dtcS.isEmpty()) sb.append(L.tr("Сохранённые: ", "Stored: ", "Сақталған: ")).append(dtcS).append("\n");
            if (!dtcP.isEmpty()) sb.append(L.tr("Ожидающие (pending): ", "Pending: ", "Күтудегі (pending): ")).append(dtcP).append("\n");
            sb.append(dtcHints(dtcS + "," + dtcP));
            r.findings.add(new Finding(SEV_HIGH, L.tr("Есть коды ошибок", "Trouble codes present", "Қате кодтары бар"), sb.toString().trim()));
        } else if (d.meta.containsKey("dtc_stored")) {
            r.findings.add(new Finding(SEV_OK, L.tr("Коды ошибок", "Trouble codes (DTC)", "Қате кодтары"), L.tr("Сохранённых и ожидающих ошибок двигателя нет.", "No stored or pending engine codes.", "Қозғалтқыштың сақталған және күтудегі қателері жоқ.")));
        }

        // ---------------- consumption level ----------------
        if (distKm >= 3) {
            double l100 = fuelL / distKm * 100;
            double ref = avgMoving < 30 ? 12.5 : avgMoving < 60 ? 10.0 : 8.5;
            String kind = avgMoving < 30 ? L.tr("городской/пробки", "city/traffic jams", "қала/кептеліс") : avgMoving < 60 ? L.tr("смешанный", "mixed", "аралас") : L.tr("трасса", "highway", "трасса");
            double idleShareFuel = fuelL > 0 ? idleFuel / fuelL * 100 : 0;
            String txt = L.trf("Средний расход %.1f л/100 км, режим «%s» (средняя скорость в движении %.0f км/ч). " +
                    "Ориентир для исправного T32 2.5 в этом режиме ≈ %.1f л/100 км летом; зимой нормально +15–30%%. " +
                    "На холостой ход ушло %.0f%% топлива.",
                    "Average consumption %.1f L/100 km, “%s” driving (average moving speed %.0f km/h). " +
                    "Reference for a healthy T32 2.5 in this mode ≈ %.1f L/100 km in summer; +15–30%% is normal in winter. " +
                    "Idling used %.0f%% of the fuel.",
                    "Орташа шығын %.1f л/100 км, режим «%s» (қозғалыстағы орташа жылдамдық %.0f км/сағ). " +
                    "Осы режимде ақаусыз T32 2.5 үшін бағдар — жазда ≈ %.1f л/100 км; қыста +15–30%% қалыпты. " +
                    "Бос жүріске отынның %.0f%% жұмсалды.", l100, kind, avgMoving, ref, idleShareFuel);
            int sev = l100 > ref * 1.45 ? SEV_WARN : l100 > ref * 1.2 ? SEV_INFO : SEV_OK;
            r.findings.add(new Finding(sev, L.tr("Уровень расхода", "Consumption level", "Шығын деңгейі"), txt));
        }

        // ---------------- idle share ----------------
        if (runT > 300) {
            double idleShare = idleT / runT;
            if (idleShare > 0.35) {
                r.findings.add(new Finding(SEV_WARN, L.tr("Много холостого хода", "A lot of idling", "Бос жүріс көп"),
                        L.trf("%.0f%% времени двигатель работал на месте (%.1f мин, ≈%.2f л). Прогрев, автозапуск и пробки " +
                                "заметно поднимают средний расход на 100 км, даже если мотор исправен. Холостой ход 2.5 зимой — ≈0,8–1,3 л/ч.",
                                "The engine ran while stationary %.0f%% of the time (%.1f min, ≈%.2f L). Warm-up, remote start and traffic jams " +
                                "noticeably raise the average consumption per 100 km even with a healthy engine. Idle consumption of the 2.5 in winter is ≈0.8–1.3 L/h.",
                                "Уақыттың %.0f%% қозғалтқыш орнында тұрып жұмыс істеді (%.1f мин, ≈%.2f л). Қызу, автоқосу және кептелістер " +
                                "қозғалтқыш ақаусыз болса да 100 км-ге орташа шығынды едәуір арттырады. Қыста 2.5 қозғалтқышының бос жүрістегі шығыны — ≈0,8–1,3 л/сағ.",
                                idleShare * 100, idleT / 60, idleFuel)));
            }
        }

        // ---------------- warm-up & thermostat ----------------
        double[] tSec = new double[n];
        for (int i = 0; i < n; i++) tSec[i] = t[i] / 1000.0;
        CoolingModel.Result cool = null;
        if (d.has("coolant")) {
            double[] ectRaw = d.raw("coolant");
            cool = CoolingModel.analyze(tSec, ectRaw, spd, rpm, d.raw("iat"), d.raw("ambient"));
            r.cooling.putAll(cool.metrics);
            r.coolingFindings.addAll(cool.findings);
            Collections.sort(r.coolingFindings, (a, b) -> b.severity - a.severity);
            for (Finding x : cool.findings) if (x.severity >= SEV_WARN) r.findings.add(x);
        }
        analyzeExtras(r, d, n, dt, rpm, spd, load, stft, ltft, ect, iat, amb, cut, cool);

        // ---------------- fuel trims ----------------
        if (d.has("stft") || d.has("ltft")) analyzeTrims(r, n, dt, rpm, spd, load, stft, ltft, ect, fss, cut, maf);

        // ---------------- open loop ----------------
        if (d.has("fuel_status")) {
            double warmT = 0, olT = 0, ol4T = 0;
            for (int i = 1; i < n; i++) {
                if (!(rpm[i] > 300) || !(ect[i] >= 75) || cut[i] || !ok(fss[i])) continue;
                if (ok(load[i]) && load[i] > 70) continue;
                warmT += dt[i];
                int s = (int) fss[i];
                if ((s & 1) != 0 || (s & 8) != 0) olT += dt[i];   // open loop "cold" or "fault" on a warm engine
                if ((s & 4) != 0) ol4T += dt[i];                  // open loop for load / decel fuel cut: normal
            }
            boolean fault = false;
            for (int i = 0; i < n; i++) if (ok(fss[i]) && (((int) fss[i]) & (8 | 16)) != 0) { fault = true; break; }
            if (fault) r.findings.add(new Finding(SEV_HIGH, L.tr("Система подачи топлива сообщает о неисправности", "Fuel system reports a fault", "Отын беру жүйесі ақау туралы хабарлайды"),
                    L.tr("Статус топливной системы (PID 03) показывал «открытый/закрытый контур из-за неисправности». " +
                            "Обычно это связано с датчиком кислорода/AF-сенсором — проверьте коды ошибок и датчики.",
                            "Fuel system status (PID 03) reported “open/closed loop due to a fault”. " +
                            "This is usually related to the oxygen sensor / AF sensor — check the trouble codes and the sensors.",
                            "Отын жүйесінің күйі (PID 03) «ақауға байланысты ашық/тұйық контур» деп көрсетті. " +
                            "Әдетте бұл оттегі датчигіне/AF-датчигіне байланысты — қате кодтары мен датчиктерді тексеріңіз.")));
            if (warmT > 120) {
                double frac = olT / warmT;
                r.summary.put(L.tr("Открытый контур на прогретом моторе", "Open loop on a warm engine", "Қызған қозғалтқыштағы ашық контур"), L.trf("%.0f%% отсечка/нагрузка (норма), %.0f%% «холодный/неисправность»", "%.0f%% fuel cut-off/load (normal), %.0f%% “cold/fault”", "%.0f%% отынды ажырату/жүктеме (қалыпты), %.0f%% «суық/ақау»", ol4T / warmT * 100, frac * 100));
                if (frac > 0.10) r.findings.add(new Finding(SEV_WARN, L.tr("Прогретый мотор работает в режиме «холодного» открытого контура", "Warm engine runs in “cold” open loop", "Қызған қозғалтқыш «суық» ашық контур режимінде жұмыс істейді"),
                        L.trf("%.0f%% времени на прогретом двигателе ЭБУ сообщал «открытый контур — холодный двигатель/неисправность» и не использовал AF-сенсор. " +
                                "Возможен медленный AF-сенсор или его подогрев, либо ЭБУ считает двигатель холодным. Отсечка топлива при сбросе газа сюда не входит.",
                                "For %.0f%% of the time on a warm engine the ECU reported “open loop — cold engine/fault” and did not use the AF sensor. " +
                                "Possibly a slow AF sensor or its heater, or the ECU considers the engine cold. Fuel cut-off on throttle lift-off is not counted here.",
                                "Қызған қозғалтқышта уақыттың %.0f%% қозғалтқышты басқару блогы «ашық контур — суық қозғалтқыш/ақау» деп хабарлап, AF-датчигін пайдаланбады. " +
                                "AF-датчигі баяу жұмыс істеуі немесе оның қыздырғышы ақаулы болуы мүмкін, не басқару блогы қозғалтқышты суық деп есептейді. Газды босатқандағы отынды ажырату бұған кірмейді.", frac * 100)));
                else r.findings.add(new Finding(SEV_OK, L.tr("Замкнутый контур", "Closed loop", "Тұйық контур"),
                        L.trf("На прогретом двигателе ЭБУ работает по AF-сенсору; переходы в открытый контур — это отсечка топлива при сбросе газа и разгоны (%.0f%% времени), что нормально.",
                                "On a warm engine the ECU runs on the AF sensor; switches to open loop are fuel cut-off on throttle lift-off and acceleration (%.0f%% of the time), which is normal.",
                                "Қызған қозғалтқышта басқару блогы AF-датчигі бойынша жұмыс істейді; ашық контурға өтулер — газды босатқандағы отынды ажырату мен үдеу (уақыттың %.0f%%), бұл қалыпты.", ol4T / warmT * 100)));
            }
        }

        // ---------------- upstream lambda ----------------
        if (d.has("o2_lambda")) {
            double[] o2raw = d.raw("o2_lambda");
            List<Double> lv = new ArrayList<>();
            for (int i = 1; i < n; i++)
                if (ok(o2raw[i]) && o2raw[i] > 0.5 && o2raw[i] < 1.3 && rpm[i] > 300 && ect[i] >= 75 && !cut[i] && ok(fss[i]) && (((int) fss[i]) & 2) != 0) lv.add(o2raw[i]);
            if (lv.size() >= 15) {
                Collections.sort(lv);
                double m = lv.get(lv.size() / 2);
                r.summary.put(L.tr("λ по AF-сенсору (замкн. контур, медиана)", "λ from AF sensor (closed loop, median)", "AF-датчигі бойынша λ (тұйық контур, медиана)"), f("%.3f", m));
                if (m < 0.97 || m > 1.03)
                    r.findings.add(new Finding(SEV_WARN, L.tr("AF-сенсор: лямбда смещена от 1.0", "AF sensor: lambda offset from 1.0", "AF-датчигі: лямбда 1.0-ден ауытқыған"),
                            L.trf("В замкнутом контуре медиана λ = %.3f (норма ≈ 0,99–1,01). %s", "In closed loop the median λ = %.3f (normal ≈ 0.99–1.01). %s", "Тұйық контурда λ медианасы = %.3f (қалыпты ≈ 0,99–1,01). %s", m,
                                    m < 1 ? L.tr("Смесь стабильно богатая — проверьте AF-сенсор, форсунки, давление топлива, клапан адсорбера.",
                                                 "The mixture is consistently rich — check the AF sensor, injectors, fuel pressure, EVAP purge valve.",
                                                 "Қоспа тұрақты бай — AF-датчигін, форсункаларды, отын қысымын, адсорберді үрлеу клапанын тексеріңіз.") :
                                            L.tr("Смесь стабильно бедная — возможен подсос воздуха или неточный AF-сенсор.",
                                                 "The mixture is consistently lean — possibly an air leak or an inaccurate AF sensor.",
                                                 "Қоспа тұрақты кедей — ауа сорылуы немесе AF-датчигінің дәлсіздігі мүмкін."))));
            }
        }

        // ---------------- idle rpm / MAF ----------------
        {
            Acc idleRpm = new Acc(), idleMaf = new Acc();
            for (int i = 1; i < n; i++)
                if (rpm[i] > 300 && ok(spd[i]) && spd[i] < 1 && ect[i] >= 80) { idleRpm.add(rpm[i], dt[i]); idleMaf.add(maf[i], dt[i]); }
            if (idleRpm.sw > 30) {
                double m = idleRpm.mean();
                if (m > 900) r.findings.add(new Finding(SEV_WARN, L.tr("Повышенные обороты ХХ на прогретом моторе", "High idle speed on a warm engine", "Қызған қозғалтқышта бос жүріс айналымы жоғары"),
                        L.trf("Средние обороты холостого хода %.0f об/мин (норма для QR25DE ≈ 650–750, с кондиционером/обогревами до ~800). " +
                                "Причины: загрязнённая дроссельная заслонка (нужна чистка и «обучение» ХХ), подсос воздуха, ошибка датчика температуры.",
                                "Average idle speed %.0f rpm (normal for QR25DE ≈ 650–750, up to ~800 with A/C or heaters on). " +
                                "Causes: dirty throttle body (needs cleaning and an idle relearn), air leak, faulty temperature sensor.",
                                "Бос жүрістің орташа айналымы %.0f айн/мин (QR25DE үшін қалыпты ≈ 650–750, кондиционер/жылытқыштар қосулы болса ~800-ге дейін). " +
                                "Себептері: дроссель жапқышының ластануы (тазалау және бос жүрісті «үйрету» қажет), ауа сорылуы, температура датчигінің ақауы.", m)));
                else r.findings.add(new Finding(SEV_OK, L.tr("Обороты ХХ", "Idle speed", "Бос жүріс айналымы"), L.trf("Средние обороты прогретого ХХ %.0f об/мин — в норме.", "Average warm idle speed %.0f rpm — normal.", "Қызған бос жүрістің орташа айналымы %.0f айн/мин — қалыпты.", m)));
            }
            if (idleMaf.sw > 30 && d.has("maf")) {
                double m = idleMaf.mean();
                String txt = L.trf("Расход воздуха на прогретом ХХ %.2f г/с (ориентир для 2.5 л ≈ 2,2–3,5 г/с; с нагрузками — до ~4). ",
                        "Airflow at warm idle %.2f g/s (reference for the 2.5 L ≈ 2.2–3.5 g/s; up to ~4 with loads on). ",
                        "Қызған бос жүрістегі ауа шығыны %.2f г/с (2.5 л үшін бағдар ≈ 2,2–3,5 г/с; жүктемелермен — ~4-ке дейін). ", m);
                if (m < 2.0) r.findings.add(new Finding(SEV_WARN, L.tr("ДМРВ показывает мало воздуха на ХХ", "MAF reads low airflow at idle", "ДМРВ бос жүрісте ауаны аз көрсетеді"),
                        txt + L.tr("Заниженные показания характерны для загрязнённого ДМРВ или подсоса воздуха после него. Если коррекции положительные — почистите ДМРВ спреем.",
                                "Low readings are typical of a dirty MAF or an air leak after it. If the fuel trims are positive, clean the MAF with spray cleaner.",
                                "Төмен көрсеткіштер ластанған ДМРВ-ға немесе одан кейінгі ауа сорылуына тән. Түзетулер оң болса — ДМРВ-ны спреймен тазалаңыз."))) ;
                else if (m > 4.5) r.findings.add(new Finding(SEV_INFO, L.tr("Много воздуха на ХХ", "High airflow at idle", "Бос жүрісте ауа көп"),
                        txt + L.tr("Высокое значение: включённые потребители (кондиционер, обогревы), повышенные обороты или завышающий ДМРВ.",
                                "High value: electrical loads on (A/C, heaters), raised idle speed or a MAF that over-reads.",
                                "Жоғары мән: қосулы тұтынушылар (кондиционер, жылытқыштар), жоғары айналым немесе көрсеткішті асыратын ДМРВ.")));
                else r.findings.add(new Finding(SEV_OK, L.tr("ДМРВ на ХХ", "MAF at idle", "Бос жүрістегі ДМРВ"), txt + L.tr("В пределах ориентира.", "Within the reference range.", "Бағдар шегінде.")));
            }
        }

        // ---------------- volumetric efficiency (needs MAP) ----------------
        if (d.has("map") && d.has("maf") && d.has("iat")) {
            Acc ve = new Acc();
            for (int i = 1; i < n; i++) {
                if (!(rpm[i] > 1500) || !(ect[i] >= 75) || cut[i] || !ok(map[i]) || !ok(maf[i]) || !ok(iat[i])) continue;
                if (map[i] < 50) continue;
                double rho = map[i] * 1000.0 / (287.05 * (iat[i] + 273.15)); // kg/m3
                double theo = DISPLACEMENT_L / 1000.0 * rpm[i] / 120.0 * rho * 1000.0; // g/s at VE=1
                if (theo > 0) ve.add(maf[i] / theo, dt[i]);
            }
            if (ve.sw > 30) {
                double m = ve.mean();
                if (m < 0.70) r.findings.add(new Finding(SEV_WARN, L.tr("ДМРВ, вероятно, занижает", "MAF probably under-reads", "ДМРВ, шамасы, көрсеткішті төмендетеді"),
                        L.trf("Расчётный объёмный КПД при нагрузке ≈ %.0f%% (ожидается ~75–95%%). Похоже, ДМРВ недосчитывает воздух — " +
                                "ЭБУ компенсирует топливными коррекциями, точность смеси падает. Почистите/проверьте ДМРВ и воздушный фильтр.",
                                "Calculated volumetric efficiency under load ≈ %.0f%% (expected ~75–95%%). The MAF seems to under-measure the air — " +
                                "the ECU compensates with fuel trims and mixture accuracy drops. Clean/check the MAF and the air filter.",
                                "Жүктеме кезіндегі есептік көлемдік ПӘК ≈ %.0f%% (күтілетіні ~75–95%%). ДМРВ ауаны толық есептемейтін сияқты — " +
                                "қозғалтқышты басқару блогы мұны отын түзетулерімен өтейді, қоспаның дәлдігі төмендейді. ДМРВ мен ауа сүзгісін тазалаңыз/тексеріңіз.", m * 100)));
                else if (m > 1.05) r.findings.add(new Finding(SEV_INFO, L.tr("ДМРВ, возможно, завышает", "MAF may over-read", "ДМРВ көрсеткішті асыруы мүмкін"),
                        L.trf("Расчётный объёмный КПД ≈ %.0f%% — выше физически ожидаемого. Возможна погрешность ДМРВ или датчика давления.",
                                "Calculated volumetric efficiency ≈ %.0f%% — higher than physically expected. Possible MAF or pressure sensor error.",
                                "Есептік көлемдік ПӘК ≈ %.0f%% — физикалық тұрғыдан күтілгеннен жоғары. ДМРВ немесе қысым датчигінің қателігі мүмкін.", m * 100)));
                else r.findings.add(new Finding(SEV_OK, L.tr("Согласованность ДМРВ и ДАД", "MAF and MAP consistency", "ДМРВ мен ДАД сәйкестігі"), L.trf("Объёмный КПД ≈ %.0f%% — правдоподобно.", "Volumetric efficiency ≈ %.0f%% — plausible.", "Көлемдік ПӘК ≈ %.0f%% — шынайы.", m * 100)));
            }
        }

        // ---------------- CVT / steady cruise ----------------
        analyzeCvt(r, n, t, dt, rpm, spd, load, ect);

        // ---------------- voltage ----------------
        if (d.has("volt")) {
            Acc v = new Acc();
            for (int i = 1; i < n; i++) if (rpm[i] > 600) v.add(volt[i], dt[i]);
            if (v.sw > 30) {
                double m = v.mean();
                if (m < 13.2) r.findings.add(new Finding(SEV_INFO, L.tr("Низкое напряжение бортсети", "Low system voltage", "Борттық желі кернеуі төмен"),
                        L.trf("Среднее напряжение на работающем моторе %.1f В (норма ~13,6–14,6). На расход влияет слабо, но проверьте генератор и АКБ.",
                                "Average voltage with the engine running %.1f V (normal ~13.6–14.6). Little effect on consumption, but check the alternator and battery.",
                                "Қозғалтқыш жұмыс істеп тұрғандағы орташа кернеу %.1f В (қалыпты ~13,6–14,6). Шығынға әсері аз, бірақ генератор мен аккумуляторды тексеріңіз.", m)));
                else if (m > 14.9) r.findings.add(new Finding(SEV_INFO, L.tr("Высокое напряжение бортсети", "High system voltage", "Борттық желі кернеуі жоғары"), L.trf("Среднее %.1f В — проверьте регулятор генератора.", "Average %.1f V — check the alternator voltage regulator.", "Орташа %.1f В — генератордың кернеу реттегішін тексеріңіз.", m)));
            }
        }

        // ---------------- fuel level cross-check ----------------
        if (d.has("fuel_level") && distKm > 20) {
            double first = Double.NaN, last = Double.NaN;
            for (int i = 0; i < Math.min(n, 30); i++) if (ok(fuelLvl[i])) { first = fuelLvl[i]; break; }
            for (int i = n - 1; i >= Math.max(0, n - 30); i--) if (ok(fuelLvl[i])) { last = fuelLvl[i]; break; }
            if (ok(first) && ok(last) && first - last >= 4) {
                double byTank = (first - last) / 100.0 * 60.0;
                r.findings.add(new Finding(SEV_INFO, L.tr("Сверка с датчиком уровня топлива", "Cross-check with fuel level sensor", "Отын деңгейі датчигімен салыстыру"),
                        L.trf("По датчику уровня ушло ≈ %.1f л (бак 60 л, точность низкая), по расчёту — %.1f л. " +
                                "Для точной калибровки сделайте замер «полный бак — полный бак» и задайте коэффициент.",
                                "The fuel level sensor shows ≈ %.1f L used (60 L tank, low accuracy), the calculation — %.1f L. " +
                                "For accurate calibration, do a full-tank-to-full-tank test and set the correction factor.",
                                "Деңгей датчигі бойынша ≈ %.1f л жұмсалды (бак 60 л, дәлдігі төмен), есеп бойынша — %.1f л. " +
                                "Дәл калибрлеу үшін «толық бак — толық бак» өлшемін жасап, түзету коэффициентін орнатыңыз.", byTank, fuelL)));
            }
        }

        if (r.findings.isEmpty() || maxSev(r) < SEV_WARN) {
            r.findings.add(new Finding(SEV_INFO, L.tr("Явных неисправностей не видно", "No obvious faults found", "Айқын ақаулар көрінбейді"),
                    L.tr("По этой записи явных технических причин повышенного расхода не найдено. Проверьте вне диагностики: давление в шинах, " +
                            "подклинивание суппортов (нагрев дисков), тип и стиль поездок, время прогрева/автозапуска. Сделайте запись подлиннее " +
                            "(≥20–30 мин, с городом и трассой) — так анализ точнее.",
                            "This log shows no obvious technical causes of increased consumption. Check outside of diagnostics: tyre pressure, " +
                            "sticking brake calipers (hot discs), trip type and driving style, warm-up/remote-start time. Make a longer log " +
                            "(≥20–30 min, with city and highway driving) — the analysis will be more accurate.",
                            "Бұл жазба бойынша шығынның артуының айқын техникалық себептері табылмады. Диагностикадан тыс тексеріңіз: шиналардағы қысым, " +
                            "суппорттардың кептелуі (дискілердің қызуы), сапар түрі мен жүргізу стилі, қызу/автоқосу уақыты. Ұзағырақ жазба жасаңыз " +
                            "(≥20–30 мин, қала және трасса) — талдау дәлірек болады.")));
        }

        Collections.sort(r.findings, (a, b) -> b.severity - a.severity);

        // ---------------- per-parameter statistics ----------------
        for (Params.P p : Params.ALL) {
            if (p.col.equals("t_ms") || p.col.equals("fuel_status")) continue;
            double[] a = p.col.equals("fuel_lph") ? lph : d.raw(p.col);
            double mn = Double.POSITIVE_INFINITY, mx = Double.NEGATIVE_INFINITY, sum = 0; int c = 0;
            boolean o2 = p.col.equals("o2_lambda") || p.col.equals("o2s2_v") || p.col.equals("o2s1_v") || p.col.equals("lambda_cmd");
            for (int i = 0; i < n; i++) {
                if (!ok(a[i]) || !(rpm[i] > 300)) continue;
                if (p.col.equals("timing") && a[i] >= 63) continue;          // 0xFF = invalid read
                if (o2 && cut[i]) continue;                                   // fuel cut saturates sensors
                if (p.col.equals("lambda_cmd") && a[i] < 0.5) continue;       // 0 reported during cut
                if (p.col.equals("o2_lambda") && a[i] >= 1.99) continue;      // sensor at its limit
                mn = Math.min(mn, a[i]); mx = Math.max(mx, a[i]); sum += a[i]; c++;
            }
            if (c > 0) r.stats.add(new Stat(p.label, p.unit, p.fmt, mn, sum / c, mx, c));
        }
        for (String k : new String[]{"protocol", "adapter", "supported", "dist_since_clear_km", "warmups_since_clear", "dist_mil_km"})
            if (d.meta.containsKey(k)) r.meta.put(k, d.meta.get(k));

        // ---------------- charts ----------------
        double[] tm = new double[n];
        for (int i = 0; i < n; i++) tm[i] = (t[i] - t[0]) / 60000.0;
        double[] trimTot = new double[n];
        for (int i = 0; i < n; i++) {
            trimTot[i] = (ok(stft[i]) ? stft[i] : 0) + (ok(ltft[i]) ? ltft[i] : 0);
            if (!ok(stft[i]) && !ok(ltft[i])) trimTot[i] = Double.NaN;
        }
        if (d.has("coolant")) {
            Series c = new Series(L.tr("Температуры", "Temperatures", "Температуралар"), "°C", tm).line(L.tr("ОЖ", "Coolant", "СС"), d.raw("coolant"), 0xFFE53935);
            if (d.has("iat")) c.line(L.tr("Впуск", "Intake", "Кіріс"), d.raw("iat"), 0xFF1E88E5);
            if (d.has("ambient")) c.line(L.tr("Улица", "Outside", "Сыртта"), d.raw("ambient"), 0xFF757575);
            if (d.has("oil_temp")) c.line(L.tr("Масло", "Oil", "Май"), d.raw("oil_temp"), 0xFF6D4C41);
            c.ref(82).ref(100);
            c.band = new double[]{85, 95};
            r.charts.add(c);
            if (cool != null) {
                double[] ph = new double[n];
                for (int i = 0; i < n; i++) ph[i] = cool.phase[i] < 0 ? Double.NaN : cool.phase[i];
                r.charts.add(new Series(L.tr("Термостат: 0 — малый круг, 1 — большой", "Thermostat: 0 — small circuit, 1 — big circuit", "Термостат: 0 — кіші шеңбер, 1 — үлкен шеңбер"), "", tm, ph, 0xFF5E35B1, Double.NaN));
            }
        }
        r.charts.add(new Series(L.tr("Скорость", "Speed", "Жылдамдық"), L.tr("км/ч", "km/h", "км/сағ"), tm, spd, 0xFF1E88E5, Double.NaN));
        r.charts.add(new Series(L.tr("Обороты", "Engine speed", "Айналым саны"), L.tr("об/мин", "rpm", "айн/мин"), tm, rpm, 0xFF8E24AA, Double.NaN));
        r.charts.add(new Series(L.tr("Расход топлива", "Fuel consumption", "Отын шығыны"), L.tr("л/ч", "L/h", "л/сағ"), tm, lph, 0xFFFB8C00, Double.NaN));
        if (d.has("stft") || d.has("ltft")) {
            Series c = new Series(L.tr("Топливные коррекции", "Fuel trims", "Отын түзетулері"), "%", tm).line("STFT+LTFT", trimTot, 0xFF43A047);
            if (d.has("ltft")) c.line("LTFT", d.raw("ltft"), 0xFF1B5E20);
            r.charts.add(c.ref(10).ref(-10).ref(0));
        }
        if (d.has("maf")) {
            Series c = new Series(L.tr("Воздух и нагрузка", "Airflow and load", "Ауа және жүктеме"), L.tr("г/с · %", "g/s · %", "г/с · %"), tm).line(L.tr("ДМРВ г/с", "MAF g/s", "ДМРВ г/с"), maf, 0xFF00897B);
            if (d.has("load")) c.line(L.tr("Нагрузка %", "Load %", "Жүктеме %"), d.raw("load"), 0xFFAD1457);
            r.charts.add(c);
        }
        if (d.has("throttle") || d.has("pedal")) {
            Series c = new Series(L.tr("Дроссель и педаль", "Throttle and pedal", "Дроссель және педаль"), "%", tm);
            if (d.has("throttle")) c.line(L.tr("Дроссель", "Throttle", "Дроссель"), d.raw("throttle"), 0xFF3949AB);
            if (d.has("pedal")) c.line(L.tr("Педаль", "Pedal", "Педаль"), d.raw("pedal"), 0xFFFF7043);
            r.charts.add(c);
        }
        if (d.has("o2_lambda") || d.has("lambda_cmd")) {
            Series c = new Series(L.tr("Лямбда", "Lambda", "Лямбда"), "λ", tm);
            if (d.has("o2_lambda")) c.line(L.tr("AF-сенсор", "AF sensor", "AF-датчигі"), d.raw("o2_lambda"), 0xFF00ACC1);
            if (d.has("lambda_cmd")) c.line(L.tr("Заданная", "Commanded", "Берілген"), d.raw("lambda_cmd"), 0xFF546E7A);
            r.charts.add(c.ref(1.0));
        }
        if (d.has("o2s2_v") || d.has("o2s1_v")) {
            Series c = new Series(L.tr("Датчики O2", "O2 sensors", "O2 датчиктері"), L.tr("В", "V", "В"), tm);
            if (d.has("o2s1_v")) c.line("B1S1", d.raw("o2s1_v"), 0xFF26A69A);
            if (d.has("o2s2_v")) c.line("B1S2", d.raw("o2s2_v"), 0xFF8D6E63);
            r.charts.add(c);
        }
        if (d.has("timing")) r.charts.add(new Series(L.tr("Угол опережения зажигания", "Ignition timing advance", "Тұтандырудың озу бұрышы"), "°", tm, d.raw("timing"), 0xFF7CB342, Double.NaN));
        if (d.has("map")) r.charts.add(new Series(L.tr("Давление во впуске", "Intake manifold pressure", "Кіріс коллекторындағы қысым"), L.tr("кПа", "kPa", "кПа"), tm, d.raw("map"), 0xFF5C6BC0, Double.NaN));
        if (d.has("purge")) r.charts.add(new Series(L.tr("Продувка адсорбера", "EVAP purge", "Адсорберді үрлеу"), "%", tm, d.raw("purge"), 0xFF9E9D24, Double.NaN));
        if (d.has("volt")) r.charts.add(new Series(L.tr("Напряжение бортсети", "System voltage", "Борттық желі кернеуі"), L.tr("В", "V", "В"), tm, d.raw("volt"), 0xFFFFB300, 13.5));
        if (d.has("fuel_level")) r.charts.add(new Series(L.tr("Уровень топлива", "Fuel level", "Отын деңгейі"), "%", tm, d.raw("fuel_level"), 0xFF6D4C41, Double.NaN));
        if (d.has("cat_temp")) r.charts.add(new Series(L.tr("Темп. катализатора", "Catalyst temp.", "Катализатор темп."), "°C", tm, d.raw("cat_temp"), 0xFFD84315, Double.NaN));
        return r;
    }

    private static int maxSev(Report r) {
        int m = 0;
        for (Finding x : r.findings) m = Math.max(m, x.severity);
        return m;
    }

    private static void analyzeExtras(Report r, LogData d, int n, double[] dt, double[] rpm, double[] spd, double[] load,
                                      double[] stft, double[] ltft, double[] ect, double[] iat, double[] amb, boolean[] cut,
                                      CoolingModel.Result cool) {
        double[] t = d.get("t_ms");
        // ---- intake air temperature vs outside
        double ambRef = Double.NaN;
        if (d.has("ambient")) { Acc a = new Acc(); for (int i = 0; i < n; i++) a.add(amb[i], 1); ambRef = a.mean(); }
        else if (cool != null) ambRef = cool.ambientEst;
        if (d.has("iat")) {
            Acc moving = new Acc(), idle = new Acc(); double drive = 0;
            for (int i = 1; i < n; i++) {
                if (!(rpm[i] > 300)) continue;
                if (spd[i] > 1) drive += dt[i];
                if (drive < 300) continue; // skip first 5 min of driving
                if (spd[i] >= 40) moving.add(iat[i], dt[i]); else if (spd[i] < 1) idle.add(iat[i], dt[i]);
            }
            if (moving.sw > 60) {
                r.summary.put(L.tr("Темп. впуска на ходу ≥40 км/ч", "Intake air temp. while driving ≥40 km/h", "Жүріс кезіндегі кіріс ауасы темп. (≥40 км/сағ)"), f("%.0f °C%s", moving.mean(), ok(ambRef) ? L.trf(" (улица ≈%.0f °C, разница %+.0f)", " (outside ≈%.0f °C, difference %+.0f)", " (сыртта ≈%.0f °C, айырма %+.0f)", ambRef, moving.mean() - ambRef) : ""));
                if (idle.sw > 60) r.summary.put(L.tr("Темп. впуска на ХХ", "Intake air temp. at idle", "Бос жүрістегі кіріс ауасы темп."), L.trf("%.0f °C (рост на стоянке — нормальный подогрев от мотора)", "%.0f °C (a rise when stationary is normal heating from the engine)", "%.0f °C (тұрақта өсуі — қозғалтқыштан болатын қалыпты жылыну)", idle.mean()));
                if (ok(ambRef)) {
                    double diff = moving.mean() - ambRef;
                    if (diff > 20) r.findings.add(new Finding(SEV_WARN, L.tr("Горячий воздух на впуске", "Hot intake air", "Кірістегі ауа ыстық"),
                            L.trf("На ходу воздух во впуске теплее улицы на %.0f °C (норма для T32 ≈ +3…+12 °C). Мотор подсасывает воздух из подкапотного пространства: " +
                                    "проверьте воздухозаборник и патрубок до фильтра, корпус фильтра, или неисправен датчик впуска (он встроен в ДМРВ).",
                                    "While driving, intake air is %.0f °C warmer than outside (normal for T32 ≈ +3…+12 °C). The engine is drawing air from the engine bay: " +
                                    "check the air intake and the duct before the filter, the filter housing, or the intake air temperature sensor is faulty (it is built into the MAF).",
                                    "Жүріс кезінде кірістегі ауа сыртқы ауадан %.0f °C жылы (T32 үшін қалыпты ≈ +3…+12 °C). Қозғалтқыш ауаны капот астынан сорып жатыр: " +
                                    "ауа қабылдағышты және сүзгіге дейінгі патрубокты, сүзгі корпусын тексеріңіз, әйтпесе кіріс ауасы температурасының датчигі ақаулы (ол ДМРВ-ға кірістірілген).", diff)));
                    else if (diff < -5) r.findings.add(new Finding(SEV_INFO, L.tr("Темп. впуска ниже уличной", "Intake air temp. below outside", "Кіріс ауасы темп. сыртқыдан төмен"),
                            L.trf("Впуск холоднее улицы на %.0f °C — физически маловероятно, проверьте датчик впуска или наружной температуры.",
                                    "Intake air is %.0f °C colder than outside — physically unlikely; check the intake air temperature or outside temperature sensor.",
                                    "Кіріс ауасы сыртқыдан %.0f °C суық — физикалық тұрғыдан екіталай, кіріс ауасы немесе сыртқы температура датчигін тексеріңіз.", -diff)));
                    else r.findings.add(new Finding(SEV_OK, L.tr("Температура впуска", "Intake air temperature", "Кірістегі ауа температурасы"), L.trf("На ходу впуск теплее улицы на %.0f °C — норма.", "While driving, intake air is %.0f °C warmer than outside — normal.", "Жүріс кезінде кіріс ауасы сыртқыдан %.0f °C жылы — қалыпты.", diff)));
                }
            }
        }
        // ---- EVAP purge
        if (d.has("purge")) {
            double[] pg = d.get("purge");
            Acc p = new Acc(), trimHi = new Acc(), trimLo = new Acc();
            for (int i = 1; i < n; i++) {
                if (!(rpm[i] > 300) || !(ect[i] >= 75) || cut[i]) continue;
                p.add(pg[i], dt[i]);
                double tot = (ok(stft[i]) ? stft[i] : 0) + (ok(ltft[i]) ? ltft[i] : 0);
                if (ok(pg[i]) && pg[i] > 30) trimHi.add(tot, dt[i]); else if (ok(pg[i]) && pg[i] < 5) trimLo.add(tot, dt[i]);
            }
            if (p.sw > 60) {
                r.summary.put(L.tr("Продувка адсорбера (средн.)", "EVAP purge (avg.)", "Адсорберді үрлеу (орт.)"), f("%.0f%%", p.mean()));
                if (trimHi.sw > 30 && trimLo.sw > 30 && trimHi.mean() - trimLo.mean() < -8)
                    r.findings.add(new Finding(SEV_WARN, L.tr("Клапан продувки адсорбера обогащает смесь", "EVAP purge valve enriches the mixture", "Адсорберді үрлеу клапаны қоспаны байытады"),
                            L.trf("Когда ЭБУ открывает продувку, коррекции уходят в минус на %.0f%% (с продувкой %+.0f%%, без %+.0f%%). Адсорбер насыщен парами " +
                                    "(частая заправка «под горлышко») или клапан продувки пропускает. Само по себе это не потеря топлива, но если клапан залип открытым — смесь богаче постоянно.",
                                    "When the ECU opens the purge, fuel trims go %.0f%% more negative (with purge %+.0f%%, without %+.0f%%). The canister is saturated with vapour " +
                                    "(frequent filling to the brim) or the purge valve leaks. This alone is not a fuel loss, but if the valve is stuck open the mixture is constantly richer.",
                                    "Қозғалтқышты басқару блогы үрлеуді ашқанда, түзетулер %.0f%% минусқа кетеді (үрлеумен %+.0f%%, үрлеусіз %+.0f%%). Адсорбер буға қаныққан " +
                                    "(жиі «аузына дейін» құю) немесе үрлеу клапаны өткізеді. Мұның өзі отын шығыны емес, бірақ клапан ашық күйде қалып қойса — қоспа үнемі бай болады.",
                                    trimLo.mean() - trimHi.mean(), trimHi.mean(), trimLo.mean())));
            }
        }
        // ---- ignition timing on light cruise
        if (d.has("timing")) {
            double[] tim = d.get("timing");
            Acc a = new Acc();
            for (int i = 1; i < n; i++)
                if (ok(tim[i]) && tim[i] < 63 && !cut[i] && rpm[i] >= 1100 && rpm[i] <= 2600 && ok(load[i]) && load[i] >= 25 && load[i] < 60 && ect[i] >= 70 && spd[i] > 20) a.add(tim[i], dt[i]);
            if (a.sw > 60) {
                r.summary.put(L.tr("УОЗ под нагрузкой 25–60 %", "Ignition timing at 25–60 % load", "Тұтандырудың озу бұрышы (25–60 % жүктеме)"), f("%.0f°", a.mean()));
                if (a.mean() < 15) r.findings.add(new Finding(SEV_INFO, L.tr("Низкий угол опережения зажигания", "Low ignition timing advance", "Тұтандырудың озу бұрышы аз"),
                        L.trf("Под нагрузкой УОЗ в среднем %.0f° (у исправного QR25DE обычно заметно больше 20°). ЭБУ может убирать угол из-за детонации: " +
                                "некачественный бензин, нагар, датчик детонации. Поздний угол снижает КПД и повышает расход.",
                                "Under load the ignition timing advance averages %.0f° (a healthy QR25DE usually has well over 20°). The ECU may be retarding timing because of knock: " +
                                "poor-quality petrol, carbon deposits, knock sensor. Retarded timing lowers efficiency and increases consumption.",
                                "Жүктеме кезінде тұтандырудың озу бұрышы орташа %.0f° (ақаусыз QR25DE-де әдетте 20°-дан едәуір көп). Қозғалтқышты басқару блогы детонацияға байланысты бұрышты азайтуы мүмкін: " +
                                "сапасыз бензин, күйе, детонация датчигі. Кеш бұрыш ПӘК-ті төмендетіп, шығынды арттырады.", a.mean())));
            }
        }
        // ---- driving style
        {
            double hard = 0, hiLoad = 0, drive = 0;
            for (int i = 1; i < n; i++) {
                if (!(rpm[i] > 300) || !(spd[i] > 3)) continue;
                drive += dt[i];
                double dv = (spd[i] - spd[i - 1]) / Math.max(0.3, (t[i] - t[i - 1]) / 1000.0);
                if (dv > 2.5) hard += dt[i];
                if (ok(load[i]) && load[i] > 70) hiLoad += dt[i];
            }
            if (drive > 300) {
                r.summary.put(L.tr("Резкие разгоны / высокая нагрузка", "Hard acceleration / high load", "Күрт үдеу / жоғары жүктеме"), L.trf("%.0f%% / %.0f%% времени в движении", "%.0f%% / %.0f%% of driving time", "қозғалыс уақытының %.0f%% / %.0f%%", hard / drive * 100, hiLoad / drive * 100));
                if (hard / drive > 0.10 || hiLoad / drive > 0.15)
                    r.findings.add(new Finding(SEV_INFO, L.tr("Динамичный стиль езды", "Dynamic driving style", "Серпінді жүргізу стилі"),
                            L.trf("Резкие разгоны %.0f%%, высокая нагрузка %.0f%% времени. На вариаторе это заметно поднимает обороты и расход — " +
                                    "плавный разгон экономит 5–15%%.",
                                    "Hard acceleration %.0f%%, high load %.0f%% of the time. With a CVT this noticeably raises engine speed and consumption — " +
                                    "smooth acceleration saves 5–15%%.",
                                    "Күрт үдеу %.0f%%, жоғары жүктеме уақыттың %.0f%%. Вариаторда бұл айналым мен шығынды едәуір арттырады — " +
                                    "бірқалыпты үдеу 5–15%% үнемдейді.", hard / drive * 100, hiLoad / drive * 100)));
            }
        }
        // ---- engine oil temperature
        if (d.has("oil_temp")) {
            Acc a = new Acc(); for (int i = 0; i < n; i++) if (rpm[i] > 300) a.add(d.get("oil_temp")[i], 1);
            r.summary.put(L.tr("Темп. масла (средн./макс.)", "Oil temp. (avg./max)", "Май темп. (орт./макс.)"), f("%.0f / %.0f °C", a.mean(), a.max));
        }
        // ---- recently cleared codes
        try {
            double km = Double.parseDouble(d.meta.getOrDefault("dist_since_clear_km", "NaN"));
            if (ok(km)) {
                r.summary.put(L.tr("Пробег после сброса ошибок", "Distance since codes cleared", "Қателер өшірілгеннен кейінгі жүріс"), L.trf("%.0f км", "%.0f km", "%.0f км", km));
                if (km < 200) r.findings.add(new Finding(SEV_INFO, L.tr("Ошибки недавно сбрасывали", "Codes were cleared recently", "Қателер жақында өшірілген"),
                        L.trf("После сброса ошибок/отключения АКБ прошло всего %.0f км. Долгосрочные коррекции и адаптации ещё обучаются, а неисправность может пока не проявиться кодом.",
                                "Only %.0f km since the codes were cleared / battery disconnected. Long-term fuel trims and adaptations are still being learned, and a fault may not have set a code yet.",
                                "Қателер өшірілгеннен/аккумулятор ажыратылғаннан бері небәрі %.0f км жүрілді. Ұзақ мерзімді түзетулер мен бейімделулер әлі үйретілуде, ал ақау әзірге код түрінде білінбеуі мүмкін.", km)));
            }
        } catch (NumberFormatException ignored) { }
    }

    private static void analyzeTrims(Report r, int n, double[] dt, double[] rpm, double[] spd, double[] load,
                                     double[] stft, double[] ltft, double[] ect, double[] fss, boolean[] cut, double[] maf) {
        Acc idle = new Acc(), cruise = new Acc(), high = new Acc(), all = new Acc(), lt = new Acc(), st = new Acc();
        for (int i = 1; i < n; i++) {
            if (!(rpm[i] > 300) || !(ect[i] >= 75) || cut[i]) continue;
            if (ok(fss[i]) && (((int) fss[i]) & 2) == 0) continue; // closed loop only
            double tot = (ok(stft[i]) ? stft[i] : 0) + (ok(ltft[i]) ? ltft[i] : 0);
            if (!ok(stft[i]) && !ok(ltft[i])) continue;
            all.add(tot, dt[i]); lt.add(ltft[i], dt[i]); st.add(stft[i], dt[i]);
            if (ok(spd[i]) && spd[i] < 1 && rpm[i] < 1100) idle.add(tot, dt[i]);
            else if (rpm[i] >= 1400 && rpm[i] <= 3200 && ok(spd[i]) && spd[i] > 20) cruise.add(tot, dt[i]);
            if (ok(load[i]) && load[i] > 55) high.add(tot, dt[i]);
        }
        if (all.sw < 30) {
            r.findings.add(new Finding(SEV_INFO, L.tr("Мало данных по топливным коррекциям", "Not enough fuel trim data", "Отын түзетулері бойынша деректер аз"),
                    L.tr("Недостаточно данных на прогретом моторе в замкнутом контуре. Сделайте поездку 20+ минут.",
                            "Not enough data on a warm engine in closed loop. Make a trip of 20+ minutes.",
                            "Қызған қозғалтқышта тұйық контурда деректер жеткіліксіз. 20+ минуттық сапар жасаңыз.")));
            return;
        }
        r.summary.put(L.tr("Коррекции (прогретый, замкн. контур)", "Fuel trims (warm, closed loop)", "Түзетулер (қызған, тұйық контур)"), L.trf("STFT %.1f%%, LTFT %.1f%%, сумма %.1f%%", "STFT %.1f%%, LTFT %.1f%%, total %.1f%%", "STFT %.1f%%, LTFT %.1f%%, қосындысы %.1f%%", st.mean(), lt.mean(), all.mean()));
        String zones = L.trf("ХХ: %s, движение 1400–3200 об/мин: %s, высокая нагрузка: %s.",
                "Idle: %s, driving at 1400–3200 rpm: %s, high load: %s.",
                "Бос жүріс: %s, 1400–3200 айн/мин қозғалыс: %s, жоғары жүктеме: %s.",
                idle.sw > 20 ? f("%+.1f%%", idle.mean()) : L.tr("нет данных", "no data", "деректер жоқ"),
                cruise.sw > 20 ? f("%+.1f%%", cruise.mean()) : L.tr("нет данных", "no data", "деректер жоқ"),
                high.sw > 10 ? f("%+.1f%%", high.mean()) : L.tr("нет данных", "no data", "деректер жоқ"));
        double mi = idle.sw > 20 ? idle.mean() : Double.NaN, mc = cruise.sw > 20 ? cruise.mean() : Double.NaN, ma = all.mean();

        if (ok(mi) && ok(mc) && mi > 8 && mi - mc >= 4) {
            r.findings.add(new Finding(mi > 12 ? SEV_HIGH : SEV_WARN, L.tr("Похоже на подсос воздуха", "Looks like an air leak", "Ауа сорылуына ұқсайды"),
                    L.tr("Смесь бедная на холостом ходу и выравнивается под нагрузкой. ", "The mixture is lean at idle and evens out under load. ", "Қоспа бос жүрісте кедей, ал жүктеме кезінде теңеледі. ") + zones +
                            L.tr(" Классический признак подсоса " +
                            "неучтённого воздуха после ДМРВ: трещины гофры впуска, шланги вентиляции картера (PCV), прокладка впускного коллектора, вакуумный усилитель.",
                            " A classic sign of unmetered air leaking in after the MAF: cracked intake boot, crankcase ventilation (PCV) hoses, intake manifold gasket, brake booster.",
                            " ДМРВ-дан кейін есепке алынбаған ауа сорылуының классикалық белгісі: кіріс гофрасының жарықтары, картер желдеткішінің шлангілері (PCV), кіріс коллекторының төсемі, вакуумдық күшейткіш.")));
        } else if (ma > 10) {
            r.findings.add(new Finding(SEV_HIGH, L.tr("Бедная смесь во всех режимах", "Lean mixture in all modes", "Барлық режимде кедей қоспа"),
                    L.tr("ЭБУ постоянно добавляет топливо. ", "The ECU keeps adding fuel. ", "Қозғалтқышты басқару блогы үнемі отын қосады. ") + zones +
                            L.tr(" Вероятные причины: загрязнённый ДМРВ (занижает воздух), " +
                            "слабый топливный насос или засорённый сетчатый фильтр в баке, загрязнённые форсунки. Сам по себе ДМРВ, " +
                            "недосчитывающий воздух, увеличивает расход косвенно — из-за неточной смеси и работы в открытом контуре.",
                            " Likely causes: dirty MAF (under-reads air), " +
                            "weak fuel pump or clogged in-tank strainer, dirty injectors. A MAF that " +
                            "under-measures air raises consumption only indirectly — through inaccurate mixture and running in open loop.",
                            " Ықтимал себептері: ластанған ДМРВ (ауаны төмендетіп көрсетеді), " +
                            "әлсіз отын сорғысы немесе бактағы торлы сүзгінің бітелуі, ластанған форсункалар. Ауаны толық " +
                            "есептемейтін ДМРВ шығынды жанама түрде арттырады — қоспаның дәлсіздігі мен ашық контурда жұмыс істеу салдарынан.")));
        } else if (ma < -10) {
            r.findings.add(new Finding(SEV_HIGH, L.tr("Богатая смесь — ЭБУ убирает топливо", "Rich mixture — the ECU is pulling fuel", "Бай қоспа — басқару блогы отынды азайтады"),
                    L.tr("Сумма коррекций стабильно отрицательная. ", "The total fuel trim is consistently negative. ", "Түзетулер қосындысы тұрақты теріс. ") + zones +
                            L.tr(" Значит, в цилиндры попадает лишнее топливо — это прямая причина высокого расхода. " +
                            "Проверьте: подтекающие форсунки, давление топлива (регулятор), клапан продувки адсорбера (EVAP purge) — не залип ли открытым, " +
                            "ДМРВ (завышает), AF-сенсор, масло в картере с запахом бензина.",
                            " So excess fuel is getting into the cylinders — a direct cause of high consumption. " +
                            "Check: leaking injectors, fuel pressure (regulator), EVAP purge valve — whether it is stuck open, " +
                            "MAF (over-reads), AF sensor, engine oil smelling of petrol.",
                            " Демек, цилиндрлерге артық отын түседі — бұл жоғары шығынның тікелей себебі. " +
                            "Тексеріңіз: ағатын форсункалар, отын қысымы (реттегіш), адсорберді үрлеу клапаны (EVAP purge) — ашық күйде қалып қоймады ма, " +
                            "ДМРВ (көрсеткішті асырады), AF-датчигі, картердегі майдан бензин иісі шыға ма.")));
        } else if (Math.abs(ma) > 5) {
            r.findings.add(new Finding(SEV_WARN, L.tr("Коррекции слегка смещены", "Fuel trims slightly offset", "Түзетулер сәл ығысқан"),
                    L.trf("Средняя сумма %.1f%% — в допуске, но заметно смещена (%s). ", "Average total %.1f%% — within tolerance but noticeably offset (%s). ", "Орташа қосынды %.1f%% — рұқсат шегінде, бірақ айтарлықтай ығысқан (%s). ", ma,
                            ma > 0 ? L.tr("бедная сторона", "lean side", "кедей жағына") : L.tr("богатая сторона", "rich side", "бай жағына")) + zones +
                            L.tr(" Стоит повторить запись после прогрева и почистить ДМРВ.", " It is worth repeating the log after warm-up and cleaning the MAF.", " Қызғаннан кейін жазбаны қайталап, ДМРВ-ны тазалаған жөн.")));
        } else {
            r.findings.add(new Finding(SEV_OK, L.tr("Топливные коррекции в норме", "Fuel trims normal", "Отын түзетулері қалыпты"), L.trf("Средняя сумма %.1f%% (норма ±5%%). ", "Average total %.1f%% (normal ±5%%). ", "Орташа қосынды %.1f%% (қалыпты ±5%%). ", ma) + zones));
        }
    }

    private static void analyzeCvt(Report r, int n, double[] t, double[] dt, double[] rpm, double[] spd, double[] load, double[] ect) {
        Acc b60 = new Acc(), b90 = new Acc();
        int w = 0;
        for (int i = 1; i < n; i++) {
            if (!(rpm[i] > 300) || !ok(spd[i]) || (ok(ect[i]) && ect[i] < 60)) continue;
            // steady: speed within +-3 km/h over the previous 8 s
            int j = i; boolean steady = true;
            while (j > 0 && (t[i] - t[j]) < 8000) {
                j--;
                if (!ok(spd[j]) || Math.abs(spd[j] - spd[i]) > 3) { steady = false; break; }
            }
            if (!steady || (t[i] - t[j]) < 6000) continue;
            if (ok(load[i]) && load[i] > 60) continue;
            if (spd[i] >= 55 && spd[i] <= 65) b60.add(rpm[i], dt[i]);
            if (spd[i] >= 85 && spd[i] <= 100) b90.add(rpm[i], dt[i]);
            w++;
        }
        StringBuilder sb = new StringBuilder(); int sev = SEV_OK;
        if (b60.sw > 20) {
            sb.append(L.trf("Ровно 55–65 км/ч: %.0f об/мин (ориентир ~1300–1700). ", "Steady 55–65 km/h: %.0f rpm (reference ~1300–1700). ", "Тұрақты 55–65 км/сағ: %.0f айн/мин (бағдар ~1300–1700). ", b60.mean()));
            if (b60.mean() > 1900) sev = SEV_WARN;
        }
        if (b90.sw > 20) {
            sb.append(L.trf("Ровно 85–100 км/ч: %.0f об/мин (ориентир ~1700–2100). ", "Steady 85–100 km/h: %.0f rpm (reference ~1700–2100). ", "Тұрақты 85–100 км/сағ: %.0f айн/мин (бағдар ~1700–2100). ", b90.mean()));
            if (b90.mean() > 2350) sev = SEV_WARN;
        }
        if (sb.length() == 0) return;
        if (sev == SEV_WARN) {
            sb.append(L.tr("Обороты при равномерном движении повышены: вариатор не уходит в высокие передаточные числа. Возможные причины: " +
                    "старое/неподходящее масло CVT (NS-2/NS-3), режим защиты по температуре, проскальзывание ремня, а также холодный вариатор зимой. " +
                    "Проверьте ошибки блока вариатора и состояние масла.",
                    "Engine speed at steady cruise is high: the CVT does not shift up to its overdrive ratios. Possible causes: " +
                    "old or wrong CVT fluid (NS-2/NS-3), temperature protection mode, belt slip, or simply a cold CVT in winter. " +
                    "Check the CVT control unit codes and the fluid condition.",
                    "Бірқалыпты қозғалыстағы айналым жоғары: вариатор жоғары берілістік қатынастарға өтпейді. Ықтимал себептері: " +
                    "ескі/сәйкес емес CVT майы (NS-2/NS-3), температура бойынша қорғаныс режимі, белдіктің тайғанауы, сондай-ақ қыста вариатордың суық болуы. " +
                    "Вариатор блогының қателерін және май күйін тексеріңіз."));
            r.findings.add(new Finding(SEV_WARN, L.tr("Вариатор держит высокие обороты", "CVT holds high engine speed", "Вариатор жоғары айналымды ұстап тұр"), sb.toString()));
        } else {
            r.findings.add(new Finding(SEV_OK, L.tr("Вариатор (обороты в крейсерском режиме)", "CVT (engine speed at cruise)", "Вариатор (круиздік режимдегі айналым)"), sb.toString() + L.tr("В пределах ориентира.", "Within the reference range.", "Бағдар шегінде.")));
        }
    }

    private static String dtcHints(String codes) {
        StringBuilder sb = new StringBuilder();
        String[][] h = {
                {"P0171", L.tr("P0171 — бедная смесь: подсос воздуха, ДМРВ, топливный насос/фильтр.", "P0171 — lean mixture: air leak, MAF, fuel pump/filter.", "P0171 — кедей қоспа: ауа сорылуы, ДМРВ, отын сорғысы/сүзгісі.")},
                {"P0172", L.tr("P0172 — богатая смесь: форсунки, давление топлива, ДМРВ, клапан адсорбера.", "P0172 — rich mixture: injectors, fuel pressure, MAF, EVAP purge valve.", "P0172 — бай қоспа: форсункалар, отын қысымы, ДМРВ, адсорбер клапаны.")},
                {"P0128", L.tr("P0128 — двигатель медленно прогревается: почти всегда термостат.", "P0128 — engine warms up slowly: almost always the thermostat.", "P0128 — қозғалтқыш баяу қызады: әрдайым дерлік термостат.")},
                {"P0101", L.tr("P0101/P0102/P0103 — ДМРВ.", "P0101/P0102/P0103 — MAF.", "P0101/P0102/P0103 — ДМРВ.")}, {"P0102", ""}, {"P0103", ""},
                {"P0130", L.tr("P0130–P0134 / P2A00 — датчик кислорода/AF-сенсор банка 1.", "P0130–P0134 / P2A00 — oxygen sensor / AF sensor, bank 1.", "P0130–P0134 / P2A00 — 1-банктің оттегі датчигі/AF-датчигі.")}, {"P2A00", ""},
                {"P0031", L.tr("P0031/P0032 — подогрев AF-сенсора.", "P0031/P0032 — AF sensor heater.", "P0031/P0032 — AF-датчигінің қыздырғышы.")}, {"P0037", L.tr("P0037/P0038 — подогрев нижнего датчика кислорода.", "P0037/P0038 — downstream oxygen sensor heater.", "P0037/P0038 — төменгі оттегі датчигінің қыздырғышы.")},
                {"P0420", L.tr("P0420 — эффективность катализатора.", "P0420 — catalyst efficiency.", "P0420 — катализатордың тиімділігі.")},
                {"P0300", L.tr("P0300–P0304 — пропуски зажигания: свечи, катушки, форсунки.", "P0300–P0304 — misfires: spark plugs, coils, injectors.", "P0300–P0304 — тұтанудың іркілуі: свечалар, катушкалар, форсункалар.")}, {"P0301", ""}, {"P0302", ""}, {"P0303", ""}, {"P0304", ""},
                {"P0455", L.tr("P0455/P0456/P0441 — система улавливания паров (EVAP).", "P0455/P0456/P0441 — evaporative emission system (EVAP).", "P0455/P0456/P0441 — отын буларын ұстау жүйесі (EVAP).")}, {"P0441", ""},
                {"P0117", L.tr("P0117/P0118 — датчик температуры ОЖ.", "P0117/P0118 — coolant temperature (ECT) sensor.", "P0117/P0118 — СС температурасының датчигі.")}, {"P0118", ""},
                {"P0507", L.tr("P0507 — обороты ХХ выше нормы: дроссель, подсос.", "P0507 — idle speed above normal: throttle, air leak.", "P0507 — бос жүріс айналымы қалыптан жоғары: дроссель, ауа сорылуы.")},
                {"P17F0", L.tr("P17F0/P17F1 — проскальзывание ремня вариатора.", "P17F0/P17F1 — CVT belt slip.", "P17F0/P17F1 — вариатор белдігінің тайғанауы.")}, {"P0744", L.tr("P0744 — муфта блокировки гидротрансформатора.", "P0744 — torque converter lock-up clutch.", "P0744 — гидротрансформатордың бұғаттау муфтасы.")},
        };
        for (String[] x : h) if (codes.contains(x[0]) && !x[1].isEmpty()) sb.append("• ").append(x[1]).append("\n");
        return sb.toString();
    }
}

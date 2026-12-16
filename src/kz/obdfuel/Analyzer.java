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
            r.findings.add(new Finding(SEV_HIGH, "Слишком короткая запись", "В записи меньше 5 строк — анализировать нечего."));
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
        r.summary.put("Время работы двигателя", f("%.1f мин", runT / 60));
        r.summary.put("Пробег по записи", f("%.1f км", distKm));
        r.summary.put("Топливо (оценка)", f("%.2f л", fuelL));
        if (distKm >= 1) r.summary.put("Средний расход", f("%.1f л/100 км", fuelL / distKm * 100));
        r.summary.put("Холостой ход", f("%.0f%% времени, %.2f л", runT > 0 ? idleT / runT * 100 : 0, idleFuel));
        if (avgMoving > 0) r.summary.put("Средняя скорость в движении", f("%.0f км/ч", avgMoving));
        r.summary.put("Источник расхода", d.has("fuel_rate_ecu") ? "PID 5E (данные ЭБУ)" : f("расчёт по ДМРВ, коэфф. %.2f", calib));
        String startTs = d.meta.get("start");
        if (startTs != null) r.summary.put("Начало записи", startTs);

        // ---------------- DTCs ----------------
        String dtcS = d.meta.containsKey("dtc_stored") ? d.meta.get("dtc_stored") : "";
        String dtcP = d.meta.containsKey("dtc_pending") ? d.meta.get("dtc_pending") : "";
        if (!dtcS.isEmpty() || !dtcP.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            if (!dtcS.isEmpty()) sb.append("Сохранённые: ").append(dtcS).append("\n");
            if (!dtcP.isEmpty()) sb.append("Ожидающие (pending): ").append(dtcP).append("\n");
            sb.append(dtcHints(dtcS + "," + dtcP));
            r.findings.add(new Finding(SEV_HIGH, "Есть коды ошибок", sb.toString().trim()));
        } else if (d.meta.containsKey("dtc_stored")) {
            r.findings.add(new Finding(SEV_OK, "Коды ошибок", "Сохранённых и ожидающих ошибок двигателя нет."));
        }

        // ---------------- consumption level ----------------
        if (distKm >= 3) {
            double l100 = fuelL / distKm * 100;
            double ref = avgMoving < 30 ? 12.5 : avgMoving < 60 ? 10.0 : 8.5;
            String kind = avgMoving < 30 ? "городской/пробки" : avgMoving < 60 ? "смешанный" : "трасса";
            double idleShareFuel = fuelL > 0 ? idleFuel / fuelL * 100 : 0;
            String txt = f("Средний расход %.1f л/100 км, режим «%s» (средняя скорость в движении %.0f км/ч). " +
                    "Ориентир для исправного T32 2.5 в этом режиме ≈ %.1f л/100 км летом; зимой нормально +15–30%%. " +
                    "На холостой ход ушло %.0f%% топлива.", l100, kind, avgMoving, ref, idleShareFuel);
            int sev = l100 > ref * 1.45 ? SEV_WARN : l100 > ref * 1.2 ? SEV_INFO : SEV_OK;
            r.findings.add(new Finding(sev, "Уровень расхода", txt));
        }

        // ---------------- idle share ----------------
        if (runT > 300) {
            double idleShare = idleT / runT;
            if (idleShare > 0.35) {
                r.findings.add(new Finding(SEV_WARN, "Много холостого хода",
                        f("%.0f%% времени двигатель работал на месте (%.1f мин, ≈%.2f л). Прогрев, автозапуск и пробки " +
                                "заметно поднимают средний расход на 100 км, даже если мотор исправен. Холостой ход 2.5 зимой — ≈0,8–1,3 л/ч.",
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
            if (fault) r.findings.add(new Finding(SEV_HIGH, "Система подачи топлива сообщает о неисправности",
                    "Статус топливной системы (PID 03) показывал «открытый/закрытый контур из-за неисправности». " +
                            "Обычно это связано с датчиком кислорода/AF-сенсором — проверьте коды ошибок и датчики."));
            if (warmT > 120) {
                double frac = olT / warmT;
                r.summary.put("Открытый контур на прогретом моторе", f("%.0f%% отсечка/нагрузка (норма), %.0f%% «холодный/неисправность»", ol4T / warmT * 100, frac * 100));
                if (frac > 0.10) r.findings.add(new Finding(SEV_WARN, "Прогретый мотор работает в режиме «холодного» открытого контура",
                        f("%.0f%% времени на прогретом двигателе ЭБУ сообщал «открытый контур — холодный двигатель/неисправность» и не использовал AF-сенсор. " +
                                "Возможен медленный AF-сенсор или его подогрев, либо ЭБУ считает двигатель холодным. Отсечка топлива при сбросе газа сюда не входит.", frac * 100)));
                else r.findings.add(new Finding(SEV_OK, "Замкнутый контур",
                        f("На прогретом двигателе ЭБУ работает по AF-сенсору; переходы в открытый контур — это отсечка топлива при сбросе газа и разгоны (%.0f%% времени), что нормально.", ol4T / warmT * 100)));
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
                r.summary.put("λ по AF-сенсору (замкн. контур, медиана)", f("%.3f", m));
                if (m < 0.97 || m > 1.03)
                    r.findings.add(new Finding(SEV_WARN, "AF-сенсор: лямбда смещена от 1.0",
                            f("В замкнутом контуре медиана λ = %.3f (норма ≈ 0,99–1,01). %s", m,
                                    m < 1 ? "Смесь стабильно богатая — проверьте AF-сенсор, форсунки, давление топлива, клапан адсорбера." :
                                            "Смесь стабильно бедная — возможен подсос воздуха или неточный AF-сенсор.")));
            }
        }

        // ---------------- idle rpm / MAF ----------------
        {
            Acc idleRpm = new Acc(), idleMaf = new Acc();
            for (int i = 1; i < n; i++)
                if (rpm[i] > 300 && ok(spd[i]) && spd[i] < 1 && ect[i] >= 80) { idleRpm.add(rpm[i], dt[i]); idleMaf.add(maf[i], dt[i]); }
            if (idleRpm.sw > 30) {
                double m = idleRpm.mean();
                if (m > 900) r.findings.add(new Finding(SEV_WARN, "Повышенные обороты ХХ на прогретом моторе",
                        f("Средние обороты холостого хода %.0f об/мин (норма для QR25DE ≈ 650–750, с кондиционером/обогревами до ~800). " +
                                "Причины: загрязнённая дроссельная заслонка (нужна чистка и «обучение» ХХ), подсос воздуха, ошибка датчика температуры.", m)));
                else r.findings.add(new Finding(SEV_OK, "Обороты ХХ", f("Средние обороты прогретого ХХ %.0f об/мин — в норме.", m)));
            }
            if (idleMaf.sw > 30 && d.has("maf")) {
                double m = idleMaf.mean();
                String txt = f("Расход воздуха на прогретом ХХ %.2f г/с (ориентир для 2.5 л ≈ 2,2–3,5 г/с; с нагрузками — до ~4). ", m);
                if (m < 2.0) r.findings.add(new Finding(SEV_WARN, "ДМРВ показывает мало воздуха на ХХ",
                        txt + "Заниженные показания характерны для загрязнённого ДМРВ или подсоса воздуха после него. Если коррекции положительные — почистите ДМРВ спреем.")) ;
                else if (m > 4.5) r.findings.add(new Finding(SEV_INFO, "Много воздуха на ХХ",
                        txt + "Высокое значение: включённые потребители (кондиционер, обогревы), повышенные обороты или завышающий ДМРВ."));
                else r.findings.add(new Finding(SEV_OK, "ДМРВ на ХХ", txt + "В пределах ориентира."));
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
                if (m < 0.70) r.findings.add(new Finding(SEV_WARN, "ДМРВ, вероятно, занижает",
                        f("Расчётный объёмный КПД при нагрузке ≈ %.0f%% (ожидается ~75–95%%). Похоже, ДМРВ недосчитывает воздух — " +
                                "ЭБУ компенсирует топливными коррекциями, точность смеси падает. Почистите/проверьте ДМРВ и воздушный фильтр.", m * 100)));
                else if (m > 1.05) r.findings.add(new Finding(SEV_INFO, "ДМРВ, возможно, завышает",
                        f("Расчётный объёмный КПД ≈ %.0f%% — выше физически ожидаемого. Возможна погрешность ДМРВ или датчика давления.", m * 100)));
                else r.findings.add(new Finding(SEV_OK, "Согласованность ДМРВ и ДАД", f("Объёмный КПД ≈ %.0f%% — правдоподобно.", m * 100)));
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
                if (m < 13.2) r.findings.add(new Finding(SEV_INFO, "Низкое напряжение бортсети",
                        f("Среднее напряжение на работающем моторе %.1f В (норма ~13,6–14,6). На расход влияет слабо, но проверьте генератор и АКБ.", m)));
                else if (m > 14.9) r.findings.add(new Finding(SEV_INFO, "Высокое напряжение бортсети", f("Среднее %.1f В — проверьте регулятор генератора.", m)));
            }
        }

        // ---------------- fuel level cross-check ----------------
        if (d.has("fuel_level") && distKm > 20) {
            double first = Double.NaN, last = Double.NaN;
            for (int i = 0; i < Math.min(n, 30); i++) if (ok(fuelLvl[i])) { first = fuelLvl[i]; break; }
            for (int i = n - 1; i >= Math.max(0, n - 30); i--) if (ok(fuelLvl[i])) { last = fuelLvl[i]; break; }
            if (ok(first) && ok(last) && first - last >= 4) {
                double byTank = (first - last) / 100.0 * 60.0;
                r.findings.add(new Finding(SEV_INFO, "Сверка с датчиком уровня топлива",
                        f("По датчику уровня ушло ≈ %.1f л (бак 60 л, точность низкая), по расчёту — %.1f л. " +
                                "Для точной калибровки сделайте замер «полный бак — полный бак» и задайте коэффициент.", byTank, fuelL)));
            }
        }

        if (r.findings.isEmpty() || maxSev(r) < SEV_WARN) {
            r.findings.add(new Finding(SEV_INFO, "Явных неисправностей не видно",
                    "По этой записи явных технических причин повышенного расхода не найдено. Проверьте вне диагностики: давление в шинах, " +
                            "подклинивание суппортов (нагрев дисков), тип и стиль поездок, время прогрева/автозапуска. Сделайте запись подлиннее " +
                            "(≥20–30 мин, с городом и трассой) — так анализ точнее."));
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
            Series c = new Series("Температуры", "°C", tm).line("ОЖ", d.raw("coolant"), 0xFFE53935);
            if (d.has("iat")) c.line("Впуск", d.raw("iat"), 0xFF1E88E5);
            if (d.has("ambient")) c.line("Улица", d.raw("ambient"), 0xFF757575);
            if (d.has("oil_temp")) c.line("Масло", d.raw("oil_temp"), 0xFF6D4C41);
            c.ref(82).ref(100);
            c.band = new double[]{85, 95};
            r.charts.add(c);
            if (cool != null) {
                double[] ph = new double[n];
                for (int i = 0; i < n; i++) ph[i] = cool.phase[i] < 0 ? Double.NaN : cool.phase[i];
                r.charts.add(new Series("Термостат: 0 — малый круг, 1 — большой", "", tm, ph, 0xFF5E35B1, Double.NaN));
            }
        }
        r.charts.add(new Series("Скорость", "км/ч", tm, spd, 0xFF1E88E5, Double.NaN));
        r.charts.add(new Series("Обороты", "об/мин", tm, rpm, 0xFF8E24AA, Double.NaN));
        r.charts.add(new Series("Расход топлива", "л/ч", tm, lph, 0xFFFB8C00, Double.NaN));
        if (d.has("stft") || d.has("ltft")) {
            Series c = new Series("Топливные коррекции", "%", tm).line("STFT+LTFT", trimTot, 0xFF43A047);
            if (d.has("ltft")) c.line("LTFT", d.raw("ltft"), 0xFF1B5E20);
            r.charts.add(c.ref(10).ref(-10).ref(0));
        }
        if (d.has("maf")) {
            Series c = new Series("Воздух и нагрузка", "г/с · %", tm).line("ДМРВ г/с", maf, 0xFF00897B);
            if (d.has("load")) c.line("Нагрузка %", d.raw("load"), 0xFFAD1457);
            r.charts.add(c);
        }
        if (d.has("throttle") || d.has("pedal")) {
            Series c = new Series("Дроссель и педаль", "%", tm);
            if (d.has("throttle")) c.line("Дроссель", d.raw("throttle"), 0xFF3949AB);
            if (d.has("pedal")) c.line("Педаль", d.raw("pedal"), 0xFFFF7043);
            r.charts.add(c);
        }
        if (d.has("o2_lambda") || d.has("lambda_cmd")) {
            Series c = new Series("Лямбда", "λ", tm);
            if (d.has("o2_lambda")) c.line("AF-сенсор", d.raw("o2_lambda"), 0xFF00ACC1);
            if (d.has("lambda_cmd")) c.line("Заданная", d.raw("lambda_cmd"), 0xFF546E7A);
            r.charts.add(c.ref(1.0));
        }
        if (d.has("o2s2_v") || d.has("o2s1_v")) {
            Series c = new Series("Датчики O2", "В", tm);
            if (d.has("o2s1_v")) c.line("B1S1", d.raw("o2s1_v"), 0xFF26A69A);
            if (d.has("o2s2_v")) c.line("B1S2", d.raw("o2s2_v"), 0xFF8D6E63);
            r.charts.add(c);
        }
        if (d.has("timing")) r.charts.add(new Series("Угол опережения зажигания", "°", tm, d.raw("timing"), 0xFF7CB342, Double.NaN));
        if (d.has("map")) r.charts.add(new Series("Давление во впуске", "кПа", tm, d.raw("map"), 0xFF5C6BC0, Double.NaN));
        if (d.has("purge")) r.charts.add(new Series("Продувка адсорбера", "%", tm, d.raw("purge"), 0xFF9E9D24, Double.NaN));
        if (d.has("volt")) r.charts.add(new Series("Напряжение бортсети", "В", tm, d.raw("volt"), 0xFFFFB300, 13.5));
        if (d.has("fuel_level")) r.charts.add(new Series("Уровень топлива", "%", tm, d.raw("fuel_level"), 0xFF6D4C41, Double.NaN));
        if (d.has("cat_temp")) r.charts.add(new Series("Темп. катализатора", "°C", tm, d.raw("cat_temp"), 0xFFD84315, Double.NaN));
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
                r.summary.put("Темп. впуска на ходу ≥40 км/ч", f("%.0f °C%s", moving.mean(), ok(ambRef) ? f(" (улица ≈%.0f °C, разница %+.0f)", ambRef, moving.mean() - ambRef) : ""));
                if (idle.sw > 60) r.summary.put("Темп. впуска на ХХ", f("%.0f °C (рост на стоянке — нормальный подогрев от мотора)", idle.mean()));
                if (ok(ambRef)) {
                    double diff = moving.mean() - ambRef;
                    if (diff > 20) r.findings.add(new Finding(SEV_WARN, "Горячий воздух на впуске",
                            f("На ходу воздух во впуске теплее улицы на %.0f °C (норма для T32 ≈ +3…+12 °C). Мотор подсасывает воздух из подкапотного пространства: " +
                                    "проверьте воздухозаборник и патрубок до фильтра, корпус фильтра, или неисправен датчик впуска (он встроен в ДМРВ).", diff)));
                    else if (diff < -5) r.findings.add(new Finding(SEV_INFO, "Темп. впуска ниже уличной",
                            f("Впуск холоднее улицы на %.0f °C — физически маловероятно, проверьте датчик впуска или наружной температуры.", -diff)));
                    else r.findings.add(new Finding(SEV_OK, "Температура впуска", f("На ходу впуск теплее улицы на %.0f °C — норма.", diff)));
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
                r.summary.put("Продувка адсорбера (средн.)", f("%.0f%%", p.mean()));
                if (trimHi.sw > 30 && trimLo.sw > 30 && trimHi.mean() - trimLo.mean() < -8)
                    r.findings.add(new Finding(SEV_WARN, "Клапан продувки адсорбера обогащает смесь",
                            f("Когда ЭБУ открывает продувку, коррекции уходят в минус на %.0f%% (с продувкой %+.0f%%, без %+.0f%%). Адсорбер насыщен парами " +
                                    "(частая заправка «под горлышко») или клапан продувки пропускает. Само по себе это не потеря топлива, но если клапан залип открытым — смесь богаче постоянно.",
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
                r.summary.put("УОЗ под нагрузкой 25–60 %", f("%.0f°", a.mean()));
                if (a.mean() < 15) r.findings.add(new Finding(SEV_INFO, "Низкий угол опережения зажигания",
                        f("Под нагрузкой УОЗ в среднем %.0f° (у исправного QR25DE обычно заметно больше 20°). ЭБУ может убирать угол из-за детонации: " +
                                "некачественный бензин, нагар, датчик детонации. Поздний угол снижает КПД и повышает расход.", a.mean())));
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
                r.summary.put("Резкие разгоны / высокая нагрузка", f("%.0f%% / %.0f%% времени в движении", hard / drive * 100, hiLoad / drive * 100));
                if (hard / drive > 0.10 || hiLoad / drive > 0.15)
                    r.findings.add(new Finding(SEV_INFO, "Динамичный стиль езды",
                            f("Резкие разгоны %.0f%%, высокая нагрузка %.0f%% времени. На вариаторе это заметно поднимает обороты и расход — " +
                                    "плавный разгон экономит 5–15%%.", hard / drive * 100, hiLoad / drive * 100)));
            }
        }
        // ---- engine oil temperature
        if (d.has("oil_temp")) {
            Acc a = new Acc(); for (int i = 0; i < n; i++) if (rpm[i] > 300) a.add(d.get("oil_temp")[i], 1);
            r.summary.put("Темп. масла (средн./макс.)", f("%.0f / %.0f °C", a.mean(), a.max));
        }
        // ---- recently cleared codes
        try {
            double km = Double.parseDouble(d.meta.getOrDefault("dist_since_clear_km", "NaN"));
            if (ok(km)) {
                r.summary.put("Пробег после сброса ошибок", f("%.0f км", km));
                if (km < 200) r.findings.add(new Finding(SEV_INFO, "Ошибки недавно сбрасывали",
                        f("После сброса ошибок/отключения АКБ прошло всего %.0f км. Долгосрочные коррекции и адаптации ещё обучаются, а неисправность может пока не проявиться кодом.", km)));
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
            r.findings.add(new Finding(SEV_INFO, "Мало данных по топливным коррекциям",
                    "Недостаточно данных на прогретом моторе в замкнутом контуре. Сделайте поездку 20+ минут."));
            return;
        }
        r.summary.put("Коррекции (прогретый, замкн. контур)", f("STFT %.1f%%, LTFT %.1f%%, сумма %.1f%%", st.mean(), lt.mean(), all.mean()));
        String zones = f("ХХ: %s, движение 1400–3200 об/мин: %s, высокая нагрузка: %s.",
                idle.sw > 20 ? f("%+.1f%%", idle.mean()) : "нет данных",
                cruise.sw > 20 ? f("%+.1f%%", cruise.mean()) : "нет данных",
                high.sw > 10 ? f("%+.1f%%", high.mean()) : "нет данных");
        double mi = idle.sw > 20 ? idle.mean() : Double.NaN, mc = cruise.sw > 20 ? cruise.mean() : Double.NaN, ma = all.mean();

        if (ok(mi) && ok(mc) && mi > 8 && mi - mc >= 4) {
            r.findings.add(new Finding(mi > 12 ? SEV_HIGH : SEV_WARN, "Похоже на подсос воздуха",
                    "Смесь бедная на холостом ходу и выравнивается под нагрузкой. " + zones + " Классический признак подсоса " +
                            "неучтённого воздуха после ДМРВ: трещины гофры впуска, шланги вентиляции картера (PCV), прокладка впускного коллектора, вакуумный усилитель."));
        } else if (ma > 10) {
            r.findings.add(new Finding(SEV_HIGH, "Бедная смесь во всех режимах",
                    "ЭБУ постоянно добавляет топливо. " + zones + " Вероятные причины: загрязнённый ДМРВ (занижает воздух), " +
                            "слабый топливный насос или засорённый сетчатый фильтр в баке, загрязнённые форсунки. Сам по себе ДМРВ, " +
                            "недосчитывающий воздух, увеличивает расход косвенно — из-за неточной смеси и работы в открытом контуре."));
        } else if (ma < -10) {
            r.findings.add(new Finding(SEV_HIGH, "Богатая смесь — ЭБУ убирает топливо",
                    "Сумма коррекций стабильно отрицательная. " + zones + " Значит, в цилиндры попадает лишнее топливо — это прямая причина высокого расхода. " +
                            "Проверьте: подтекающие форсунки, давление топлива (регулятор), клапан продувки адсорбера (EVAP purge) — не залип ли открытым, " +
                            "ДМРВ (завышает), AF-сенсор, масло в картере с запахом бензина."));
        } else if (Math.abs(ma) > 5) {
            r.findings.add(new Finding(SEV_WARN, "Коррекции слегка смещены",
                    f("Средняя сумма %.1f%% — в допуске, но заметно смещена (%s). ", ma, ma > 0 ? "бедная сторона" : "богатая сторона") + zones +
                            " Стоит повторить запись после прогрева и почистить ДМРВ."));
        } else {
            r.findings.add(new Finding(SEV_OK, "Топливные коррекции в норме", f("Средняя сумма %.1f%% (норма ±5%%). ", ma) + zones));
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
            sb.append(f("Ровно 55–65 км/ч: %.0f об/мин (ориентир ~1300–1700). ", b60.mean()));
            if (b60.mean() > 1900) sev = SEV_WARN;
        }
        if (b90.sw > 20) {
            sb.append(f("Ровно 85–100 км/ч: %.0f об/мин (ориентир ~1700–2100). ", b90.mean()));
            if (b90.mean() > 2350) sev = SEV_WARN;
        }
        if (sb.length() == 0) return;
        if (sev == SEV_WARN) {
            sb.append("Обороты при равномерном движении повышены: вариатор не уходит в высокие передаточные числа. Возможные причины: " +
                    "старое/неподходящее масло CVT (NS-2/NS-3), режим защиты по температуре, проскальзывание ремня, а также холодный вариатор зимой. " +
                    "Проверьте ошибки блока вариатора и состояние масла.");
            r.findings.add(new Finding(SEV_WARN, "Вариатор держит высокие обороты", sb.toString()));
        } else {
            r.findings.add(new Finding(SEV_OK, "Вариатор (обороты в крейсерском режиме)", sb.toString() + "В пределах ориентира."));
        }
    }

    private static String dtcHints(String codes) {
        StringBuilder sb = new StringBuilder();
        String[][] h = {
                {"P0171", "P0171 — бедная смесь: подсос воздуха, ДМРВ, топливный насос/фильтр."},
                {"P0172", "P0172 — богатая смесь: форсунки, давление топлива, ДМРВ, клапан адсорбера."},
                {"P0128", "P0128 — двигатель медленно прогревается: почти всегда термостат."},
                {"P0101", "P0101/P0102/P0103 — ДМРВ."}, {"P0102", ""}, {"P0103", ""},
                {"P0130", "P0130–P0134 / P2A00 — датчик кислорода/AF-сенсор банка 1."}, {"P2A00", ""},
                {"P0031", "P0031/P0032 — подогрев AF-сенсора."}, {"P0037", "P0037/P0038 — подогрев нижнего датчика кислорода."},
                {"P0420", "P0420 — эффективность катализатора."},
                {"P0300", "P0300–P0304 — пропуски зажигания: свечи, катушки, форсунки."}, {"P0301", ""}, {"P0302", ""}, {"P0303", ""}, {"P0304", ""},
                {"P0455", "P0455/P0456/P0441 — система улавливания паров (EVAP)."}, {"P0441", ""},
                {"P0117", "P0117/P0118 — датчик температуры ОЖ."}, {"P0118", ""},
                {"P0507", "P0507 — обороты ХХ выше нормы: дроссель, подсос."},
                {"P17F0", "P17F0/P17F1 — проскальзывание ремня вариатора."}, {"P0744", "P0744 — муфта блокировки гидротрансформатора."},
        };
        for (String[] x : h) if (codes.contains(x[0]) && !x[1].isEmpty()) sb.append("• ").append(x[1]).append("\n");
        return sb.toString();
    }
}

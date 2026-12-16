package kz.obdfuel;

/** Registry of all logged parameters: CSV column, OBD PID, label, unit, display format, poll tier. */
public class Params {
    public static final int T_NONE = 0, T_FAST = 1, T_MED = 2, T_SLOW = 3;

    public static class P {
        public final String col, fmt; public final int pid, tier;
        /** Label and unit in the current language (see {@link #relabel()}). */
        public String label, unit;
        final String[] labels, units; // ru, en, kk
        P(String col, int pid, int tier, String lRu, String lEn, String lKk, String uRu, String uEn, String uKk, String fmt) {
            this.col = col; this.pid = pid; this.tier = tier; this.fmt = fmt;
            labels = new String[]{lRu, lEn, lKk}; units = new String[]{uRu, uEn, uKk};
            label = lEn; unit = uEn;
        }
        void apply() { label = L.tr(labels[0], labels[1], labels[2]); unit = L.tr(units[0], units[1], units[2]); }
    }

    /** Re-apply labels/units after {@link L#lang} changed. */
    public static void relabel() { for (P p : ALL) p.apply(); }

    public static final P[] ALL = {
            new P("t_ms", -1, T_NONE, "Время", "Time", "Уақыт", "мс", "ms", "мс", "%.0f"),
            new P("rpm", 0x0C, T_FAST, "Обороты", "Engine speed", "Айналым саны", "об/мин", "rpm", "айн/мин", "%.0f"),
            new P("speed", 0x0D, T_FAST, "Скорость", "Speed", "Жылдамдық", "км/ч", "km/h", "км/сағ", "%.0f"),
            new P("maf", 0x10, T_FAST, "ДМРВ (расход воздуха)", "MAF (air flow)", "ДМРВ (ауа шығыны)", "г/с", "g/s", "г/с", "%.2f"),
            new P("load", 0x04, T_FAST, "Нагрузка расчётная", "Calculated load", "Есептік жүктеме", "%", "%", "%", "%.0f"),
            new P("throttle", 0x11, T_FAST, "Дроссель", "Throttle", "Дроссель", "%", "%", "%", "%.1f"),
            new P("stft", 0x06, T_FAST, "Коррекция кратк. STFT", "Short-term trim STFT", "Қысқа мерзімді түзету STFT", "%", "%", "%", "%+.1f"),
            new P("ltft", 0x07, T_MED, "Коррекция долг. LTFT", "Long-term trim LTFT", "Ұзақ мерзімді түзету LTFT", "%", "%", "%", "%+.1f"),
            new P("coolant", 0x05, T_MED, "Темп. ОЖ", "Coolant temp", "СС температурасы", "°C", "°C", "°C", "%.0f"),
            new P("iat", 0x0F, T_MED, "Темп. впуска", "Intake air temp", "Кірістегі ауа темп.", "°C", "°C", "°C", "%.0f"),
            new P("map", 0x0B, T_MED, "Давление во впуске", "Intake pressure (MAP)", "Кіріс коллекторындағы қысым", "кПа", "kPa", "кПа", "%.0f"),
            new P("timing", 0x0E, T_MED, "Угол опережения", "Ignition timing", "Тұтандырудың озу бұрышы", "°", "°", "°", "%.1f"),
            new P("fuel_status", 0x03, T_MED, "Статус топл. системы", "Fuel system status", "Отын жүйесінің күйі", "", "", "", "%.0f"),
            new P("lambda_cmd", 0x44, T_MED, "λ заданная ЭБУ", "Commanded λ", "Берілген λ", "", "", "", "%.3f"),
            new P("o2_lambda", 0x34, T_SLOW, "λ по AF-сенсору", "λ (AF sensor)", "λ (AF-датчигі)", "", "", "", "%.3f"),
            new P("o2s1_v", 0x14, T_SLOW, "Датчик O2 B1S1", "O2 sensor B1S1", "O2 датчигі B1S1", "В", "V", "В", "%.2f"),
            new P("o2s2_v", 0x15, T_SLOW, "Датчик O2 B1S2 (после кат.)", "O2 sensor B1S2 (post-cat)", "O2 датчигі B1S2 (катализатордан кейін)", "В", "V", "В", "%.2f"),
            new P("volt", 0x42, T_SLOW, "Напряжение бортсети", "System voltage", "Борттық желі кернеуі", "В", "V", "В", "%.1f"),
            new P("fuel_level", 0x2F, T_SLOW, "Уровень топлива", "Fuel level", "Отын деңгейі", "%", "%", "%", "%.0f"),
            new P("ambient", 0x46, T_SLOW, "Наружная температура", "Outside temp", "Сыртқы температура", "°C", "°C", "°C", "%.0f"),
            new P("baro", 0x33, T_SLOW, "Атм. давление", "Barometric pressure", "Атмосфералық қысым", "кПа", "kPa", "кПа", "%.0f"),
            new P("fuel_rate_ecu", 0x5E, T_SLOW, "Расход по ЭБУ", "ECU fuel rate", "Басқару блогы бойынша шығын", "л/ч", "L/h", "л/сағ", "%.2f"),
            new P("run_time", 0x1F, T_SLOW, "Время с запуска", "Run time", "Іске қосылғаннан бергі уақыт", "с", "s", "с", "%.0f"),
            new P("purge", 0x2E, T_SLOW, "Продувка адсорбера (EVAP)", "EVAP purge", "Адсорберді үрлеу (EVAP)", "%", "%", "%", "%.0f"),
            new P("abs_load", 0x43, T_SLOW, "Нагрузка абсолютная", "Absolute load", "Абсолюттік жүктеме", "%", "%", "%", "%.0f"),
            new P("rel_throttle", 0x45, T_SLOW, "Дроссель относительный", "Relative throttle", "Салыстырмалы дроссель", "%", "%", "%", "%.1f"),
            new P("pedal", 0x49, T_SLOW, "Педаль газа", "Accelerator pedal", "Газ педалі", "%", "%", "%", "%.0f"),
            new P("cmd_throttle", 0x4C, T_SLOW, "Дроссель заданный", "Commanded throttle", "Берілген дроссель", "%", "%", "%", "%.1f"),
            new P("oil_temp", 0x5C, T_SLOW, "Темп. масла", "Oil temp", "Май температурасы", "°C", "°C", "°C", "%.0f"),
            new P("cat_temp", 0x3C, T_SLOW, "Темп. катализатора", "Catalyst temp", "Катализатор температурасы", "°C", "°C", "°C", "%.0f"),
            new P("fuel_press", 0x0A, T_SLOW, "Давление топлива", "Fuel pressure", "Отын қысымы", "кПа", "kPa", "кПа", "%.0f"),
            new P("fuel_lph", -1, T_NONE, "Расход топлива (расчёт)", "Fuel flow (calculated)", "Отын шығыны (есеп)", "л/ч", "L/h", "л/сағ", "%.2f"),
    };

    /** PIDs read once at start and stored in the log header. */
    public static final int[] ONCE = {0x21, 0x30, 0x31};

    public static String[] columns() {
        String[] c = new String[ALL.length];
        for (int i = 0; i < ALL.length; i++) c[i] = ALL[i].col;
        return c;
    }

    public static P byCol(String col) {
        for (P p : ALL) if (p.col.equals(col)) return p;
        return null;
    }

    public static P byPid(int pid) {
        if (pid == 0x24) pid = 0x34; // narrowband-current variant of wideband lambda → same column
        for (P p : ALL) if (p.pid == pid) return p;
        return null;
    }

    /** Decode mode-01 data bytes into the physical value; NaN if unknown. */
    public static double decode(int pid, int[] b) {
        int A = b[0], B = b.length > 1 ? b[1] : 0;
        boolean two = b.length > 1;
        switch (pid) {
            case 0x03: return A;
            case 0x04: case 0x11: case 0x2E: case 0x2F: case 0x45: case 0x49: case 0x4C: return A * 100.0 / 255;
            case 0x05: case 0x0F: case 0x46: case 0x5C: return A - 40;
            case 0x06: case 0x07: return (A - 128) * 100.0 / 128;
            case 0x0A: return A * 3.0;
            case 0x0B: case 0x0D: case 0x33: return A;
            case 0x0C: return two ? (256 * A + B) / 4.0 : Double.NaN;
            case 0x0E: return A == 0xFF ? Double.NaN : A / 2.0 - 64;   // 0xFF = invalid read on some ECUs
            case 0x10: return two ? (256 * A + B) / 100.0 : Double.NaN;
            case 0x14: case 0x15: return A / 200.0;
            case 0x1F: case 0x21: case 0x31: return two ? 256 * A + B : Double.NaN;
            case 0x30: return A;
            case 0x24: case 0x34: case 0x44: return two ? (256 * A + B) * 2.0 / 65536 : Double.NaN;
            case 0x3C: return two ? (256 * A + B) / 10.0 - 40 : Double.NaN;
            case 0x42: return two ? (256 * A + B) / 1000.0 : Double.NaN;
            case 0x43: return two ? (256 * A + B) * 100.0 / 255 : Double.NaN;
            case 0x5E: return two ? (256 * A + B) / 20.0 : Double.NaN;
            default: return Double.NaN;
        }
    }

    public static String fuelStatusText(double v) {
        if (Double.isNaN(v)) return "—";
        int s = (int) v;
        if ((s & 2) != 0) return L.tr("замкн. контур", "closed loop", "тұйық контур");
        if ((s & 1) != 0) return L.tr("откр. (холодный)", "open (cold)", "ашық (суық)");
        if ((s & 4) != 0) return L.tr("откр. (нагрузка/торм.)", "open (load/decel)", "ашық (жүктеме/тежеу)");
        if ((s & 8) != 0) return L.tr("откр. (неиспр.)", "open (fault)", "ашық (ақау)");
        if ((s & 16) != 0) return L.tr("замкн. (неиспр. O2)", "closed (O2 fault)", "тұйық (O2 ақауы)");
        return "—";
    }
}

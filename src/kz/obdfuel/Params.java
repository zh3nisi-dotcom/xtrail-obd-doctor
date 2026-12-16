package kz.obdfuel;

/** Registry of all logged parameters: CSV column, OBD PID, label, unit, display format, poll tier. */
public class Params {
    public static final int T_NONE = 0, T_FAST = 1, T_MED = 2, T_SLOW = 3;

    public static class P {
        public final String col, label, unit, fmt; public final int pid, tier;
        P(String col, int pid, int tier, String label, String unit, String fmt) {
            this.col = col; this.pid = pid; this.tier = tier; this.label = label; this.unit = unit; this.fmt = fmt;
        }
    }

    public static final P[] ALL = {
            new P("t_ms", -1, T_NONE, "Время", "мс", "%.0f"),
            new P("rpm", 0x0C, T_FAST, "Обороты", "об/мин", "%.0f"),
            new P("speed", 0x0D, T_FAST, "Скорость", "км/ч", "%.0f"),
            new P("maf", 0x10, T_FAST, "ДМРВ (расход воздуха)", "г/с", "%.2f"),
            new P("load", 0x04, T_FAST, "Нагрузка расчётная", "%", "%.0f"),
            new P("throttle", 0x11, T_FAST, "Дроссель", "%", "%.1f"),
            new P("stft", 0x06, T_FAST, "Коррекция кратк. STFT", "%", "%+.1f"),
            new P("ltft", 0x07, T_MED, "Коррекция долг. LTFT", "%", "%+.1f"),
            new P("coolant", 0x05, T_MED, "Темп. ОЖ", "°C", "%.0f"),
            new P("iat", 0x0F, T_MED, "Темп. впуска", "°C", "%.0f"),
            new P("map", 0x0B, T_MED, "Давление во впуске", "кПа", "%.0f"),
            new P("timing", 0x0E, T_MED, "Угол опережения", "°", "%.1f"),
            new P("fuel_status", 0x03, T_MED, "Статус топл. системы", "", "%.0f"),
            new P("lambda_cmd", 0x44, T_MED, "λ заданная ЭБУ", "", "%.3f"),
            new P("o2_lambda", 0x34, T_SLOW, "λ по AF-сенсору", "", "%.3f"),
            new P("o2s1_v", 0x14, T_SLOW, "Датчик O2 B1S1", "В", "%.2f"),
            new P("o2s2_v", 0x15, T_SLOW, "Датчик O2 B1S2 (после кат.)", "В", "%.2f"),
            new P("volt", 0x42, T_SLOW, "Напряжение бортсети", "В", "%.1f"),
            new P("fuel_level", 0x2F, T_SLOW, "Уровень топлива", "%", "%.0f"),
            new P("ambient", 0x46, T_SLOW, "Наружная температура", "°C", "%.0f"),
            new P("baro", 0x33, T_SLOW, "Атм. давление", "кПа", "%.0f"),
            new P("fuel_rate_ecu", 0x5E, T_SLOW, "Расход по ЭБУ", "л/ч", "%.2f"),
            new P("run_time", 0x1F, T_SLOW, "Время с запуска", "с", "%.0f"),
            new P("purge", 0x2E, T_SLOW, "Продувка адсорбера (EVAP)", "%", "%.0f"),
            new P("abs_load", 0x43, T_SLOW, "Нагрузка абсолютная", "%", "%.0f"),
            new P("rel_throttle", 0x45, T_SLOW, "Дроссель относительный", "%", "%.1f"),
            new P("pedal", 0x49, T_SLOW, "Педаль газа", "%", "%.0f"),
            new P("cmd_throttle", 0x4C, T_SLOW, "Дроссель заданный", "%", "%.1f"),
            new P("oil_temp", 0x5C, T_SLOW, "Темп. масла", "°C", "%.0f"),
            new P("cat_temp", 0x3C, T_SLOW, "Темп. катализатора", "°C", "%.0f"),
            new P("fuel_press", 0x0A, T_SLOW, "Давление топлива", "кПа", "%.0f"),
            new P("fuel_lph", -1, T_NONE, "Расход топлива (расчёт)", "л/ч", "%.2f"),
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
        if ((s & 2) != 0) return "замкн. контур";
        if ((s & 1) != 0) return "откр. (холодный)";
        if ((s & 4) != 0) return "откр. (нагрузка/торм.)";
        if ((s & 8) != 0) return "откр. (неиспр.)";
        if ((s & 16) != 0) return "замкн. (неиспр. O2)";
        return "—";
    }
}

package kz.obdfuel;

import java.io.IOException;
import java.io.Writer;
import java.util.Locale;
import java.util.Map;

/** Writes the CSV log format understood by {@link LogData}. */
public class LogWriter {
    private final Writer w;
    private int rows;

    public LogWriter(Writer w, Map<String, String> meta) throws IOException {
        this.w = w;
        w.write("# obdfuel=1\n");
        for (Map.Entry<String, String> e : meta.entrySet())
            w.write("# " + e.getKey() + "=" + e.getValue().replace('\n', ' ') + "\n");
        w.write(String.join(",", LogData.COLUMNS));
        w.write("\n");
    }

    /** values must be ordered as {@link LogData#COLUMNS}; NaN written as empty. */
    public void row(double[] v) throws IOException {
        StringBuilder sb = new StringBuilder(160);
        for (int i = 0; i < v.length; i++) {
            if (i > 0) sb.append(',');
            double x = v[i];
            if (Double.isNaN(x)) continue;
            if (i == 0 || x == Math.rint(x)) sb.append((long) x);
            else sb.append(String.format(Locale.US, "%.3f", x));
        }
        sb.append('\n');
        w.write(sb.toString());
        if (++rows % 20 == 0) w.flush();
    }

    public int rows() { return rows; }

    public void close() throws IOException { w.flush(); w.close(); }

    public static int idx(String name) {
        for (int i = 0; i < LogData.COLUMNS.length; i++) if (LogData.COLUMNS[i].equals(name)) return i;
        throw new IllegalArgumentException(name);
    }
}

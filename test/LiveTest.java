import kz.obdfuel.*;
import java.io.*;
public class LiveTest {
    public static void main(String[] a) throws Exception {
        for (int fault : new int[]{0, 1, 4}) {
            StringWriter sw = new StringWriter(); Simulator.generate(sw, fault, 7);
            LogData d = LogData.parse(new StringReader(sw.toString()));
            CoolingLive c = new CoolingLive(); double[] t = d.raw("t_ms"), e = d.raw("coolant"), v = d.raw("speed");
            String last = ""; System.out.println("== fault " + fault);
            for (int i = 0; i < d.n; i++) if (!Double.isNaN(e[i])) { c.add(t[i] / 1000, e[i], v[i]);
                String st = c.status().replaceAll(" ·  ?[+-][0-9.]+ °C/мин", "");
                if (!st.equals(last)) { System.out.printf("  %5.1f мин  ОЖ %3.0f  %s%n", t[i] / 60000, e[i], c.status()); last = st; } }
        }
    }
}

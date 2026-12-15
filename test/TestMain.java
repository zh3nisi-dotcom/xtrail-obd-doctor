import kz.obdfuel.*;
import java.io.*;

public class TestMain {
    public static void main(String[] a) throws Exception {
        String[] names = {"НОРМА", "ТЕРМОСТАТ ОТКРЫТ", "ПОДСОС", "БОГАТАЯ", "ТЕРМОСТАТ ПОЗДНО", "ГОРЯЧИЙ ВПУСК"};
        for (int fault = 0; fault < 6; fault++) {
            StringWriter sw = new StringWriter();
            Simulator.generate(sw, fault, 42);
            if (fault == 1) try (FileWriter fw = new FileWriter("/home/claude/test/demo_thermostat.csv")) { fw.write(sw.toString()); }
            LogData d = LogData.parse(new StringReader(sw.toString()));
            Analyzer.Report r = Analyzer.analyze(d, 1.0);
            System.out.println("=========== " + names[fault] + " (" + d.n + " rows)");
            r.summary.forEach((k, v) -> System.out.println("  " + k + ": " + v));
            System.out.println("  -- ОХЛАЖДЕНИЕ:");
            r.cooling.forEach((k, v) -> System.out.println("     " + k + ": " + v));
            for (Analyzer.Finding f : r.coolingFindings) System.out.println("     {" + f.severity + "} " + f.title);
            System.out.println("  -- статистика параметров: " + r.stats.size() + ", графиков: " + r.charts.size());
            for (Analyzer.Finding f : r.findings) System.out.println("  [" + f.severity + "] " + f.title + " — " + f.text.replace("\n", " | ").substring(0, Math.min(170, f.text.length())));
        }
    }
}

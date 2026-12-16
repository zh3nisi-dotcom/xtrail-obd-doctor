package kz.obdfuel;

import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class AnalysisActivity extends BaseActivity {
    private static final int REQ_OPEN = 7;
    private SharedPreferences prefs;
    private File current;
    private TextView tvSub, tvCal;
    private LinearLayout report;
    private double shownCalib = Double.NaN;

    static double getCalib(SharedPreferences p) {
        try { return Double.parseDouble(p.getString("calib", "1.0")); } catch (Exception e) { return 1.0; }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
        LinearLayout root = scaffold(1);
        tvSub = Ui.header(this, root, L.tr("Анализ", "Analysis", "Талдау"), "", Ui.gearButton(this));

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout bar = Ui.row(this, 8);
        bar.addView(action(L.tr("Выбрать запись", "Choose log", "Жазбаны таңдау"), true, v -> chooseFile()));
        bar.addView(action(L.tr("Импорт CSV", "Import CSV", "CSV импорттау"), false, v -> importCsv()));
        bar.addView(action(L.tr("В «Загрузки»", "To Downloads", "«Жүктеулерге»"), false, v -> export(false)));
        bar.addView(action(L.tr("Поделиться", "Share", "Бөлісу"), false, v -> export(true)));
        bar.addView(action(L.tr("Удалить", "Delete", "Жою"), false, v -> deleteCurrent()));
        hs.addView(bar);
        root.addView(hs, mt(hs, dp(16)));

        tvCal = Ui.text(this, "", 13, Ui.MUTED, false);
        tvCal.setPadding(dp(2), dp(10), 0, 0);
        tvCal.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        root.addView(tvCal);

        report = Ui.col(this, 0);
        root.addView(report);

        String f = getIntent().getStringExtra("file");
        if (f != null) current = new File(f);
        else { File[] all = files(); if (all.length > 0) current = all[0]; }
        analyze();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String f = intent.getStringExtra("file");
        if (f != null) { current = new File(f); analyze(); }
    }

    @Override
    protected void onResume() {
        super.onResume();
        double c = getCalib(prefs);
        if (tvCal != null) tvCal.setText(L.trf("Калибровка расхода × %.2f — изменить в настройках ›",
                "Fuel correction × %.2f — change in Settings ›", "Шығынды түзету × %.2f — баптауларда өзгерту ›", c));
        if (!Double.isNaN(shownCalib) && c != shownCalib) analyze();
    }

    private Button action(String label, boolean primary, View.OnClickListener l) {
        Button b = Ui.pill(this, label, primary ? Ui.ACCENT_DARK : 0, primary ? 0xFFFFFFFF : 0xFFC9D3DB, 44);
        b.setTextSize(14);
        b.setOnClickListener(l);
        return b;
    }

    private File[] files() {
        File[] a = MainActivity.logDir(this).listFiles((d, n) -> n.toLowerCase(Locale.US).endsWith(".csv"));
        if (a == null) return new File[0];
        Arrays.sort(a, (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
        return a;
    }

    private void chooseFile() {
        final File[] a = files();
        if (a.length == 0) { toast(L.tr("Записей пока нет", "No logs yet", "Әзірге жазбалар жоқ")); return; }
        String[] names = new String[a.length];
        for (int i = 0; i < a.length; i++) names[i] = a[i].getName() + String.format(Locale.US, "  (%.0f KB)", a[i].length() / 1024.0);
        new AlertDialog.Builder(this).setTitle(L.tr("Записи", "Logs", "Жазбалар")).setItems(names, (d, w) -> { current = a[w]; analyze(); }).show();
    }

    private void analyze() {
        report.removeAllViews();
        if (current == null || !current.exists()) {
            tvSub.setText(L.tr("нет записи", "no log", "жазба жоқ"));
            report.addView(note(L.tr("Сначала сделайте запись на экране «Запись» или создайте демо-запись в настройках.",
                    "Record a log on the Record screen first, or create a demo log in Settings.",
                    "Алдымен «Жазу» экранында жазба жасаңыз немесе баптауларда демо-жазба құрыңыз.")));
            return;
        }
        tvSub.setText(current.getName());
        report.addView(note(L.tr("Анализ…", "Analysing…", "Талдануда…")));
        final double calib = getCalib(prefs);
        shownCalib = calib;
        final File f = current;
        new Thread(() -> {
            try (InputStreamReader r = new InputStreamReader(new FileInputStream(f), "UTF-8")) {
                LogData d = LogData.parse(r);
                Analyzer.Report rep = Analyzer.analyze(d, calib);
                runOnUiThread(() -> show(rep));
            } catch (Exception e) {
                runOnUiThread(() -> { report.removeAllViews(); report.addView(note(L.tr("Ошибка чтения: ", "Read error: ", "Оқу қатесі: ") + e.getMessage())); });
            }
        }).start();
    }

    private void show(Analyzer.Report rep) {
        report.removeAllViews();

        report.addView(Ui.section(this, L.tr("Сводка", "Summary", "Қорытынды")));
        report.addView(kvCard(rep.summary));

        report.addView(Ui.section(this, L.tr("Что найдено", "Findings", "Табылғаны")));
        Set<Analyzer.Finding> coolSet = Collections.newSetFromMap(new IdentityHashMap<>());
        coolSet.addAll(rep.coolingFindings);
        for (Analyzer.Finding f : rep.findings) report.addView(finding(f, coolSet.contains(f) ? L.tr("Охлаждение · ", "Cooling · ", "Салқындату · ") : ""), cardLp());

        if (!rep.cooling.isEmpty()) {
            report.addView(Ui.section(this, L.tr("Система охлаждения", "Cooling system", "Салқындату жүйесі")));
            report.addView(note(L.tr(
                    "Малый круг — термостат закрыт, жидкость идёт через двигатель и печку. Большой круг — термостат открыт, жидкость проходит через радиатор. Датчика на радиаторе в OBD нет, поэтому термостат оценивается по поведению температуры ОЖ.",
                    "Small circuit — thermostat closed, coolant flows through the engine and heater. Big circuit — thermostat open, coolant flows through the radiator. OBD has no radiator sensor, so the thermostat is judged from how the coolant temperature behaves.",
                    "Кіші шеңбер — термостат жабық, сұйықтық қозғалтқыш пен пеш арқылы айналады. Үлкен шеңбер — термостат ашық, сұйықтық радиатор арқылы өтеді. OBD-де радиатор датчигі жоқ, сондықтан термостат СС температурасының өзгеруіне қарап бағаланады.")));
            report.addView(kvCard(rep.cooling), cardLp());
            for (Analyzer.Finding f : rep.coolingFindings) report.addView(finding(f, ""), cardLp());
        }

        report.addView(Ui.section(this, L.tr("Графики", "Charts", "Графиктер")));
        for (Analyzer.Series s : rep.charts) {
            LinearLayout c = Ui.card(this, 10);
            c.addView(new ChartView(this, s));
            report.addView(c, cardLp());
        }
        report.addView(note(L.tr(
                "Температуры: зелёная полоса — 85–95 °C, пунктир — 82 °C (начало открытия термостата) и 100 °C. Пороги анализа ориентировочные.",
                "Temperatures: green band — 85–95 °C, dashed lines — 82 °C (thermostat starts to open) and 100 °C. Analysis thresholds are approximate.",
                "Температуралар: жасыл жолақ — 85–95 °C, үзік сызық — 82 °C (термостат ашыла бастайды) және 100 °C. Талдау шектері шамамен алынған.")));

        report.addView(Ui.section(this, L.tr("Все параметры (мин / сред. / макс)", "All parameters (min / mean / max)", "Барлық көрсеткіштер (мин / орт. / макс)")));
        LinearLayout tc = Ui.card(this, 12);
        TableLayout tl = new TableLayout(this);
        tl.setStretchAllColumns(true);
        tl.setShrinkAllColumns(true);
        tl.addView(tr(true, L.tr("Параметр", "Parameter", "Көрсеткіш"), L.tr("мин", "min", "мин"), L.tr("сред.", "mean", "орт."), L.tr("макс", "max", "макс")));
        for (Analyzer.Stat st : rep.stats) {
            String u = st.unit.isEmpty() ? "" : ", " + st.unit;
            tl.addView(tr(false, st.label + u, String.format(Locale.US, st.fmt, st.min), String.format(Locale.US, st.fmt, st.mean), String.format(Locale.US, st.fmt, st.max)));
        }
        tc.addView(tl);
        report.addView(tc);
        List<String> missing = new ArrayList<>();
        Set<String> have = new HashSet<>();
        for (Analyzer.Stat st : rep.stats) have.add(st.label);
        for (Params.P p : Params.ALL) if (p.pid >= 0 && !p.col.equals("fuel_status") && !have.contains(p.label)) missing.add(p.label);
        if (!missing.isEmpty()) report.addView(note(L.tr("Нет данных (ЭБУ не поддерживает или не опрашивалось): ", "No data (not supported by the ECU or not polled): ", "Дерек жоқ (ЭБУ қолдамайды немесе сұралмады): ") + String.join(", ", missing)));

        if (!rep.meta.isEmpty()) {
            report.addView(Ui.section(this, L.tr("Сведения о записи", "Log details", "Жазба туралы")));
            Map<String, String> names = new LinkedHashMap<>();
            names.put("protocol", L.tr("Протокол", "Protocol", "Протокол"));
            names.put("adapter", L.tr("Адаптер", "Adapter", "Адаптер"));
            names.put("supported", L.tr("Поддерживаемые PID", "Supported PIDs", "Қолдау көрсетілетін PID"));
            names.put("dist_since_clear_km", L.tr("Пробег после сброса ошибок, км", "Distance since codes cleared, km", "Қателер өшірілгеннен бергі жол, км"));
            names.put("warmups_since_clear", L.tr("Прогревов после сброса", "Warm-ups since cleared", "Өшірілгеннен бергі қызулар"));
            names.put("dist_mil_km", L.tr("Пробег с горящим Check Engine, км", "Distance with Check Engine on, km", "Check Engine жанып тұрғандағы жол, км"));
            Map<String, String> m = new LinkedHashMap<>();
            for (Map.Entry<String, String> e : rep.meta.entrySet()) m.put(names.containsKey(e.getKey()) ? names.get(e.getKey()) : e.getKey(), e.getValue());
            report.addView(kvCard(m));
        }
    }

    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        return lp;
    }

    private TextView note(String s) {
        TextView t = Ui.text(this, s, 13, Ui.DIM, false);
        t.setPadding(dp(2), dp(8), dp(2), dp(4));
        return t;
    }

    private LinearLayout kvCard(Map<String, String> m) {
        LinearLayout c = Ui.card(this, 0);
        int i = 0;
        for (Map.Entry<String, String> e : m.entrySet()) {
            if (i++ > 0) { View d = new View(this); d.setBackgroundColor(Ui.LINE); c.addView(d, new LinearLayout.LayoutParams(-1, 1)); }
            LinearLayout r = Ui.col(this, 2);
            r.setPadding(dp(16), dp(10), dp(16), dp(10));
            r.addView(Ui.text(this, e.getKey(), 12, Ui.MUTED, false));
            r.addView(Ui.text(this, e.getValue(), 15, Ui.TEXT, false));
            c.addView(r);
        }
        return c;
    }

    private View finding(Analyzer.Finding f, String prefix) {
        String[] tag = {L.tr("Норма", "OK", "Қалыпты"), L.tr("Инфо", "Info", "Ақпарат"), L.tr("Внимание", "Attention", "Назар аударыңыз"), L.tr("Вероятная причина", "Likely cause", "Ықтимал себеп")};
        int s = Math.max(0, Math.min(3, f.severity));
        LinearLayout c = Ui.col(this, 4);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        c.setBackground(Ui.round(this, Ui.SEV_BG[s], 16, Ui.SEV_STROKE[s]));
        c.addView(Ui.text(this, tag[s].toUpperCase() + " · " + prefix + f.title, 15, Ui.SEV_TEXT[s], true));
        c.addView(Ui.text(this, f.text, 14, Ui.TEXT, false));
        return c;
    }

    private TableRow tr(boolean head, String... cells) {
        TableRow r = new TableRow(this);
        r.setPadding(0, dp(4), 0, dp(4));
        for (int i = 0; i < cells.length; i++) {
            TextView t = Ui.text(this, cells[i], i == 0 ? 13 : 12, head ? Ui.MUTED : (i == 0 ? Ui.TEXT : 0xFFC9D3DB), head);
            t.setPadding(dp(2), 0, dp(4), 0);
            if (i > 0) t.setGravity(Gravity.END);
            r.addView(t);
        }
        return r;
    }

    // ---------------- import / export ----------------

    private void importCsv() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/csv", "text/comma-separated-values", "text/plain", "application/octet-stream"});
        startActivityForResult(i, REQ_OPEN);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_OPEN && res == RESULT_OK && data != null && data.getData() != null) {
            Uri u = data.getData();
            String name = "import_" + System.currentTimeMillis() + ".csv";
            try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    String n = c.getString(0);
                    if (n != null) name = n.toLowerCase(Locale.US).endsWith(".csv") ? n : n + ".csv";
                }
            } catch (Exception ignored) { }
            File dst = new File(MainActivity.logDir(this), name);
            try (InputStream in = getContentResolver().openInputStream(u); OutputStream out = new FileOutputStream(dst)) {
                copy(in, out);
                current = dst;
                analyze();
            } catch (Exception e) { toast(L.tr("Не удалось импортировать: ", "Import failed: ", "Импорттау мүмкін болмады: ") + e.getMessage()); }
        }
    }

    private void export(boolean share) {
        if (current == null || !current.exists()) { toast(L.tr("Нет записи", "No log", "Жазба жоқ")); return; }
        try {
            Uri uri = null;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentResolver cr = getContentResolver();
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, current.getName());
                cv.put(MediaStore.MediaColumns.MIME_TYPE, "text/csv");
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/OBD");
                uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) throw new Exception("MediaStore");
                try (OutputStream out = cr.openOutputStream(uri); InputStream in = new FileInputStream(current)) { copy(in, out); }
                if (!share) toast(L.tr("Сохранено: Загрузки/OBD/", "Saved: Downloads/OBD/", "Сақталды: Жүктеулер/OBD/") + current.getName());
            } else {
                File dir = new File(getExternalFilesDir(null), "export");
                dir.mkdirs();
                File dst = new File(dir, current.getName());
                try (OutputStream out = new FileOutputStream(dst); InputStream in = new FileInputStream(current)) { copy(in, out); }
                toast(L.tr("Сохранено: ", "Saved: ", "Сақталды: ") + dst.getAbsolutePath());
            }
            if (share) {
                if (uri == null) { toast(L.tr("Поделиться на этой версии Android нельзя", "Sharing is not available on this Android version", "Android-тың бұл нұсқасында бөлісу мүмкін емес")); return; }
                Intent s = new Intent(Intent.ACTION_SEND);
                s.setType("text/csv");
                s.putExtra(Intent.EXTRA_STREAM, uri);
                s.putExtra(Intent.EXTRA_SUBJECT, "OBD log " + current.getName());
                s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(s, L.tr("Отправить CSV", "Send CSV", "CSV жіберу")));
            }
        } catch (Exception e) {
            toast(L.tr("Ошибка экспорта: ", "Export error: ", "Экспорт қатесі: ") + e.getMessage());
        }
    }

    private void deleteCurrent() {
        if (current == null) return;
        new AlertDialog.Builder(this).setTitle(L.tr("Удалить запись?", "Delete this log?", "Жазбаны жою керек пе?")).setMessage(current.getName())
                .setPositiveButton(L.tr("Удалить", "Delete", "Жою"), (d, w) -> {
                    current.delete();
                    File[] a = files();
                    current = a.length > 0 ? a[0] : null;
                    analyze();
                }).setNegativeButton(L.tr("Отмена", "Cancel", "Бас тарту"), null).show();
    }

    private static void copy(InputStream in, OutputStream out) throws java.io.IOException {
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}

package kz.obdfuel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.database.Cursor;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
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
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

public class AnalysisActivity extends Activity {
    private static final int REQ_OPEN = 7;
    private SharedPreferences prefs;
    private File current;
    private TextView tvFile;
    private EditText etCalib;
    private LinearLayout report;
    private Uri lastExport;

    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    static double getCalib(SharedPreferences p) {
        try { return Double.parseDouble(p.getString("calib", "1.0")); } catch (Exception e) { return 1.0; }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(10), dp(12), dp(30));
        sv.addView(root);

        tvFile = new TextView(this);
        tvFile.setTextSize(14);
        tvFile.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(tvFile);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        LinearLayout bar = new LinearLayout(this);
        hs.addView(bar);
        bar.addView(btn("Выбрать запись", v -> chooseFile()));
        bar.addView(btn("Импорт CSV", v -> importCsv()));
        bar.addView(btn("Экспорт в Загрузки", v -> export(false)));
        bar.addView(btn("Поделиться", v -> export(true)));
        bar.addView(btn("Удалить", v -> deleteCurrent()));
        root.addView(hs);

        LinearLayout cal = new LinearLayout(this);
        cal.setPadding(0, dp(6), 0, dp(6));
        TextView cl = new TextView(this);
        cl.setText("Коэффициент калибровки расхода:");
        cal.addView(cl, new LinearLayout.LayoutParams(0, -2, 1));
        etCalib = new EditText(this);
        etCalib.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        etCalib.setText(String.format(Locale.US, "%.2f", getCalib(prefs)));
        etCalib.setEms(4);
        cal.addView(etCalib);
        cal.addView(btn("OK", v -> {
            try {
                double c = Double.parseDouble(etCalib.getText().toString().replace(',', '.'));
                if (c < 0.5 || c > 2.0) throw new NumberFormatException();
                prefs.edit().putString("calib", String.valueOf(c)).apply();
                analyze();
            } catch (NumberFormatException e) { toast("Введите число от 0.5 до 2.0"); }
        }));
        root.addView(cal);

        report = new LinearLayout(this);
        report.setOrientation(LinearLayout.VERTICAL);
        root.addView(report);
        setContentView(sv);

        String f = getIntent().getStringExtra("file");
        if (f != null) current = new File(f);
        else {
            File[] all = files();
            if (all.length > 0) current = all[0];
        }
        analyze();
    }

    private Button btn(String t, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(t);
        b.setAllCaps(false);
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
        if (a.length == 0) { toast("Записей пока нет"); return; }
        String[] names = new String[a.length];
        for (int i = 0; i < a.length; i++) names[i] = a[i].getName() + String.format(Locale.US, "  (%.0f КБ)", a[i].length() / 1024.0);
        new AlertDialog.Builder(this).setTitle("Записи").setItems(names, (d, w) -> { current = a[w]; analyze(); }).show();
    }

    private void analyze() {
        report.removeAllViews();
        if (current == null || !current.exists()) {
            tvFile.setText("Нет записи для анализа");
            addText("Сначала сделайте запись на главном экране или создайте демо-запись.", 0xFF555555, false);
            return;
        }
        tvFile.setText(current.getName());
        addText("Анализ…", 0xFF555555, false);
        final double calib = getCalib(prefs);
        final File f = current;
        new Thread(() -> {
            try (InputStreamReader r = new InputStreamReader(new FileInputStream(f), "UTF-8")) {
                LogData d = LogData.parse(r);
                Analyzer.Report rep = Analyzer.analyze(d, calib);
                runOnUiThread(() -> show(rep, d));
            } catch (Exception e) {
                runOnUiThread(() -> { report.removeAllViews(); addText("Ошибка чтения: " + e.getMessage(), 0xFFC62828, true); });
            }
        }).start();
    }

    private void show(Analyzer.Report rep, LogData d) {
        report.removeAllViews();
        header("Сводка");
        addText(lines(rep.summary), 0xFF222222, false);

        header("Что найдено");
        java.util.Set<Analyzer.Finding> coolSet = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        coolSet.addAll(rep.coolingFindings);
        for (Analyzer.Finding f : rep.findings) card(f, coolSet.contains(f) ? "Охлаждение · " : "");

        if (!rep.cooling.isEmpty()) {
            header("Система охлаждения");
            addText("Малый круг — термостат закрыт, жидкость идёт только через двигатель и печку. Большой круг — термостат открыт, " +
                    "жидкость проходит через радиатор. Датчика на радиаторе в OBD нет, поэтому состояние термостата оценивается " +
                    "по поведению температуры ОЖ: скорость прогрева, момент остановки роста, удержание температуры на скорости и после остывания.", 0xFF666666, false);
            addText(lines(rep.cooling), 0xFF222222, false);
            for (Analyzer.Finding f : rep.coolingFindings) card(f, "");
        }

        header("Графики");
        for (Analyzer.Series s : rep.charts) {
            ChartView cv = new ChartView(this, s);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, dp(6), 0, dp(6));
            report.addView(cv, lp);
        }
        addText("Температуры: зелёная полоса — рабочий диапазон 85–95 °C, пунктир — 82 °C (начало открытия термостата) и 100 °C. " +
                "Коррекции: пунктир ±10 %. Пороги ориентировочные; диагноз подтверждайте проверкой узла.", 0xFF777777, false);

        header("Все параметры записи (мин / среднее / макс)");
        TableLayout tl = new TableLayout(this);
        tl.setStretchAllColumns(true);
        tl.setShrinkAllColumns(true);
        tl.addView(row(true, "Параметр", "мин", "сред.", "макс"));
        for (Analyzer.Stat st : rep.stats) {
            String u = st.unit.isEmpty() ? "" : ", " + st.unit;
            tl.addView(row(false, st.label + u, String.format(Locale.US, st.fmt, st.min), String.format(Locale.US, st.fmt, st.mean), String.format(Locale.US, st.fmt, st.max)));
        }
        report.addView(tl);
        java.util.List<String> missing = new java.util.ArrayList<>();
        java.util.Set<String> have = new java.util.HashSet<>();
        for (Analyzer.Stat st : rep.stats) have.add(st.label);
        for (Params.P p : Params.ALL) if (p.pid >= 0 && !p.col.equals("fuel_status") && !have.contains(p.label)) missing.add(p.label);
        if (!missing.isEmpty()) addText("Нет данных (ЭБУ не поддерживает или не опрашивалось): " + String.join(", ", missing), 0xFF888888, false);

        if (!rep.meta.isEmpty()) {
            header("Сведения о записи");
            java.util.Map<String, String> names = new java.util.LinkedHashMap<>();
            names.put("protocol", "Протокол"); names.put("adapter", "Адаптер"); names.put("supported", "Поддерживаемые PID");
            names.put("dist_since_clear_km", "Пробег после сброса ошибок, км"); names.put("warmups_since_clear", "Прогревов после сброса");
            names.put("dist_mil_km", "Пробег с горящим Check Engine, км");
            java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
            for (java.util.Map.Entry<String, String> e : rep.meta.entrySet()) m.put(names.containsKey(e.getKey()) ? names.get(e.getKey()) : e.getKey(), e.getValue());
            addText(lines(m), 0xFF444444, false);
        }
    }

    private static String lines(java.util.Map<String, String> m) {
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, String> e : m.entrySet()) sb.append("• ").append(e.getKey()).append(": ").append(e.getValue()).append('\n');
        return sb.toString().trim();
    }

    private TableRow row(boolean head, String... cells) {
        TableRow r = new TableRow(this);
        r.setPadding(0, dp(3), 0, dp(3));
        if (!head) r.setBackgroundColor(0x00000000);
        for (int i = 0; i < cells.length; i++) {
            TextView t = new TextView(this);
            t.setText(cells[i]);
            t.setTextSize(i == 0 ? 13 : 12);
            t.setPadding(dp(2), 0, dp(4), 0);
            if (i > 0) t.setGravity(android.view.Gravity.END);
            if (head) { t.setTypeface(Typeface.DEFAULT_BOLD); t.setTextColor(0xFF333333); }
            r.addView(t);
        }
        return r;
    }

    private void header(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextSize(17);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, dp(14), 0, dp(4));
        report.addView(tv);
    }

    private void card(Analyzer.Finding f, String prefix) {
        int[] colors = {0xFFE8F5E9, 0xFFE3F2FD, 0xFFFFF3E0, 0xFFFFEBEE};
        int[] edge = {0xFF2E7D32, 0xFF1565C0, 0xFFEF6C00, 0xFFC62828};
        String[] tag = {"✓ Норма", "ℹ Инфо", "⚠ Внимание", "‼ Вероятная причина"};
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(colors[f.severity]); bg.setCornerRadius(dp(8)); bg.setStroke(dp(1), edge[f.severity]);
        c.setBackground(bg);
        TextView t = new TextView(this);
        t.setText(tag[f.severity] + " · " + prefix + f.title);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(edge[f.severity]);
        t.setTextSize(15);
        c.addView(t);
        TextView x = new TextView(this);
        x.setText(f.text);
        x.setTextColor(0xFF222222);
        x.setPadding(0, dp(4), 0, 0);
        c.addView(x);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(4), 0, dp(4));
        report.addView(c, lp);
    }

    private void addText(String s, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, dp(4), 0, dp(4));
        report.addView(tv);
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
            } catch (Exception e) { toast("Не удалось импортировать: " + e.getMessage()); }
        }
    }

    private void export(boolean share) {
        if (current == null || !current.exists()) { toast("Нет записи"); return; }
        try {
            Uri uri;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentResolver cr = getContentResolver();
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, current.getName());
                cv.put(MediaStore.MediaColumns.MIME_TYPE, "text/csv");
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/OBD");
                uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) throw new Exception("MediaStore вернул null");
                try (OutputStream out = cr.openOutputStream(uri); InputStream in = new FileInputStream(current)) { copy(in, out); }
                if (!share) toast("Сохранено: Загрузки/OBD/" + current.getName());
            } else {
                File dir = new File(getExternalFilesDir(null), "export");
                dir.mkdirs();
                File dst = new File(dir, current.getName());
                try (OutputStream out = new FileOutputStream(dst); InputStream in = new FileInputStream(current)) { copy(in, out); }
                uri = null;
                toast("Сохранено: " + dst.getAbsolutePath());
            }
            if (share) {
                if (uri == null) { toast("Поделиться на этой версии Android нельзя — используйте файл из папки экспорта"); return; }
                Intent s = new Intent(Intent.ACTION_SEND);
                s.setType("text/csv");
                s.putExtra(Intent.EXTRA_STREAM, uri);
                s.putExtra(Intent.EXTRA_SUBJECT, "OBD лог " + current.getName());
                s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(s, "Отправить CSV"));
            }
        } catch (Exception e) {
            toast("Ошибка экспорта: " + e.getMessage());
        }
    }

    private void deleteCurrent() {
        if (current == null) return;
        new AlertDialog.Builder(this).setTitle("Удалить запись?").setMessage(current.getName())
                .setPositiveButton("Удалить", (d, w) -> {
                    current.delete();
                    File[] a = files();
                    current = a.length > 0 ? a[0] : null;
                    analyze();
                }).setNegativeButton("Отмена", null).show();
    }

    private static void copy(InputStream in, OutputStream out) throws java.io.IOException {
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}

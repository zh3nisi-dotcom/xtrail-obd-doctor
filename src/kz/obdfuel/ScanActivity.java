package kz.obdfuel;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class ScanActivity extends Activity {
    private SharedPreferences prefs;
    private Button btnScan, btnShare;
    private ProgressBar bar;
    private TextView tvStatus;
    private LinearLayout results;
    private volatile boolean cancel;
    private Thread worker;
    private String lastReport;
    private File lastFile;

    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(12), dp(14), dp(30));
        sv.addView(root);

        TextView info = new TextView(this);
        info.setText("Опрос блоков автомобиля (двигатель, вариатор, ABS, кузов, подушки и др.) и чтение их кодов ошибок.\n\n" +
                "• Только чтение — приложение ничего не стирает и не меняет.\n" +
                "• Включите зажигание или заведите двигатель, машина стоит.\n" +
                "• Опрос займёт 1–2 минуты. Блоки на шинах, не выведенных на разъём OBD, могут не найтись.\n" +
                "• Названия блоков, кроме двигателя и вариатора, определены по типичным адресам Nissan и помечены «вероятно».");
        info.setTextColor(0xFF444444);
        root.addView(info);

        btnScan = new Button(this);
        btnScan.setText("🔍  Сканировать блоки");
        btnScan.setTextSize(16);
        btnScan.setOnClickListener(v -> toggle());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(58));
        lp.setMargins(0, dp(12), 0, dp(6));
        root.addView(btnScan, lp);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        root.addView(bar);

        tvStatus = new TextView(this);
        tvStatus.setPadding(0, dp(6), 0, dp(6));
        root.addView(tvStatus);

        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        root.addView(results);

        btnShare = new Button(this);
        btnShare.setText("Поделиться отчётом");
        btnShare.setEnabled(false);
        btnShare.setOnClickListener(v -> share());
        root.addView(btnShare);

        setContentView(sv);
    }

    private void toggle() {
        if (worker != null && worker.isAlive()) { cancel = true; tvStatus.setText("Остановка…"); return; }
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1);
            return;
        }
        String addr = prefs.getString("dev_addr", null);
        BluetoothManager bm = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        BluetoothAdapter a = bm == null ? null : bm.getAdapter();
        if (addr == null || a == null) { toast("Сначала выберите адаптер на главном экране"); return; }
        if (!a.isEnabled()) { toast("Включите Bluetooth"); return; }
        final BluetoothDevice dev = a.getRemoteDevice(addr);
        cancel = false;
        results.removeAllViews();
        btnShare.setEnabled(false);
        btnScan.setText("■  Остановить");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        worker = new Thread(() -> run(dev), "module-scan");
        worker.start();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] res) {
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) toggle();
        else toast("Нужно разрешение «Устройства поблизости»");
    }

    private void status(String s) { runOnUiThread(() -> tvStatus.setText(s)); }

    private void run(BluetoothDevice dev) {
        Elm elm = new Elm();
        List<ModuleScanner.Module> mods = new ArrayList<>();
        String err = null;
        try {
            status("Подключение к адаптеру…");
            elm.connect(dev);
            status("Инициализация…");
            String proto = elm.init();
            if (!elm.isCan11bit())
                throw new java.io.IOException("Протокол «" + proto + "» — сканер блоков работает только с CAN 11 бит.");
            mods = ModuleScanner.scan(elm::cmd, new UiProgress(this));
        } catch (Exception e) {
            err = e.getMessage();
        } finally {
            elm.close();
        }
        final List<ModuleScanner.Module> fm = mods;
        final String fe = err;
        runOnUiThread(() -> done(fm, fe));
    }

    private void done(List<ModuleScanner.Module> mods, String err) {
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        btnScan.setText("🔍  Сканировать блоки");
        bar.setProgress(err == null && !cancel ? 100 : bar.getProgress());
        if (err != null) { tvStatus.setText("Ошибка: " + err); if (mods.isEmpty()) return; }
        else tvStatus.setText(cancel ? "Остановлено пользователем" : "Сканирование завершено");

        int total = 0;
        for (ModuleScanner.Module m : mods) total += m.dtcs.size();
        TextView sum = new TextView(this);
        sum.setText(String.format(Locale.US, "Найдено блоков: %d · кодов ошибок: %d", mods.size(), total));
        sum.setTypeface(Typeface.DEFAULT_BOLD);
        sum.setTextSize(16);
        sum.setPadding(0, dp(8), 0, dp(6));
        results.addView(sum);
        if (mods.isEmpty()) {
            TextView t = new TextView(this);
            t.setText("Ни один блок не ответил на диагностические запросы. Возможные причины: адаптер-клон не поддерживает смену заголовков (ATSH) " +
                    "или управление потоком CAN, либо зажигание выключено.");
            results.addView(t);
        }
        for (ModuleScanner.Module m : mods) card(m);

        lastReport = "Сканирование блоков " + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date()) +
                "\nNissan X-Trail T32 2.5\n" + ModuleScanner.report(mods);
        try {
            lastFile = new File(MainActivity.logDir(this), "modules_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".txt");
            try (OutputStream o = new FileOutputStream(lastFile)) { o.write(lastReport.getBytes("UTF-8")); }
            btnShare.setEnabled(true);
        } catch (Exception e) { toast("Не удалось сохранить отчёт: " + e.getMessage()); }
    }

    private void card(ModuleScanner.Module m) {
        boolean bad = !m.dtcs.isEmpty();
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bad ? 0xFFFFEBEE : m.error != null ? 0xFFF5F5F5 : 0xFFE8F5E9);
        bg.setStroke(dp(1), bad ? 0xFFC62828 : m.error != null ? 0xFF9E9E9E : 0xFF2E7D32);
        bg.setCornerRadius(dp(8));
        c.setBackground(bg);
        TextView t = new TextView(this);
        t.setText(m.name);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(15);
        c.addView(t);
        TextView sub = new TextView(this);
        sub.setText(String.format(Locale.US, "адрес 0x%03X → 0x%03X · %s", m.reqId, m.respId, m.protocol));
        sub.setTextColor(0xFF777777);
        sub.setTextSize(12);
        c.addView(sub);
        TextView body = new TextView(this);
        body.setPadding(0, dp(4), 0, 0);
        if (m.error != null) body.setText(m.error);
        else if (m.dtcs.isEmpty()) body.setText("✓ Ошибок нет");
        else {
            StringBuilder sb = new StringBuilder();
            for (ModuleScanner.Dtc d : m.dtcs) {
                List<String> fl = new ArrayList<>();
                if (d.active) fl.add("активна");
                if (d.confirmed) fl.add("сохранена");
                if (d.pending) fl.add("ожидающая");
                sb.append("• ").append(d.code).append(" — ").append(ModuleScanner.describe(d.code));
                if (!fl.isEmpty()) sb.append(" [").append(String.join(", ", fl)).append("]");
                sb.append('\n');
            }
            body.setText(sb.toString().trim());
            body.setTextColor(0xFFB71C1C);
        }
        c.addView(body);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(4), 0, dp(4));
        results.addView(c, lp);
    }

    private void share() {
        if (lastReport == null) return;
        Intent s = new Intent(Intent.ACTION_SEND);
        s.setType("text/plain");
        s.putExtra(Intent.EXTRA_SUBJECT, "Сканирование блоков X-Trail");
        s.putExtra(Intent.EXTRA_TEXT, lastReport);
        if (Build.VERSION.SDK_INT >= 29 && lastFile != null) {
            try {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, lastFile.getName());
                cv.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/OBD");
                Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (u != null) {
                    try (OutputStream o = getContentResolver().openOutputStream(u)) { o.write(lastReport.getBytes("UTF-8")); }
                    s.putExtra(Intent.EXTRA_STREAM, u);
                    s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                }
            } catch (Exception ignored) { }
        }
        startActivity(Intent.createChooser(s, "Отправить отчёт"));
    }

    void postProgress(final int pct, final String note) {
        runOnUiThread(() -> { bar.setProgress(pct); tvStatus.setText("Опрос " + note); });
    }

    boolean isCancelled() { return cancel; }

    static class UiProgress implements ModuleScanner.Progress {
        private final ScanActivity a;
        UiProgress(ScanActivity a) { this.a = a; }
        @Override public void onProgress(int done, int total, String note) {
            a.postProgress(done * 100 / Math.max(1, total), note);
        }
        @Override public boolean cancelled() { return a.isCancelled(); }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    @Override
    protected void onDestroy() { cancel = true; super.onDestroy(); }
}

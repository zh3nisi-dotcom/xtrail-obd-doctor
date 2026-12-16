package kz.obdfuel;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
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

public class ScanActivity extends BaseActivity {
    private Button btnScan, btnShare;
    private ProgressBar bar;
    private TextView tvStatus;
    private LinearLayout results;
    private volatile boolean cancel;
    private Thread worker;
    private String lastReport;
    private File lastFile;

    @Override
    protected boolean canRecreate() { return worker == null || !worker.isAlive(); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = scaffold(2);
        Ui.header(this, root, L.tr("Блоки", "Modules", "Блоктар"), L.tr("Коды ошибок всех блоков · только чтение", "Fault codes of all modules · read-only", "Барлық блоктардың қате кодтары · тек оқу"), Ui.gearButton(this));

        LinearLayout info = Ui.card(this, 16);
        info.addView(Ui.text(this, L.tr(
                "Опрос двигателя, вариатора, ABS, кузова, подушек и других блоков.\n\n• Приложение ничего не стирает и не меняет.\n• Включите зажигание или заведите двигатель, машина стоит.\n• Опрос займёт 1–2 минуты.\n• Блоки на шинах, не выведенных на разъём OBD, могут не найтись.\n• Названия блоков, кроме двигателя и вариатора, определены по типичным адресам Nissan («вероятно»).",
                "Polls the engine, CVT, ABS, body, airbag and other modules.\n\n• The app never clears or changes anything.\n• Ignition on or engine running, car standing still.\n• The scan takes 1–2 minutes.\n• Modules on buses not wired to the OBD port may not be found.\n• Module names other than engine and CVT are guessed from typical Nissan addresses (\"probably\").",
                "Қозғалтқышты, вариаторды, ABS-ты, шанақ, қауіпсіздік жастықтары және басқа блоктарды сұрау.\n\n• Қосымша ештеңені өшірмейді және өзгертпейді.\n• Тұтандыруды қосыңыз немесе қозғалтқышты оталдырыңыз, көлік тұрсын.\n• Сұрау 1–2 минутқа созылады.\n• OBD ұяшығына шығарылмаған шиналардағы блоктар табылмауы мүмкін.\n• Қозғалтқыш пен вариатордан басқа блоктардың атаулары Nissan-ның әдеттегі мекенжайлары бойынша анықталған («мүмкін»)."),
                14, 0xFFC9D3DB, false));
        root.addView(info, mt(info, dp(16)));

        btnScan = Ui.pill(this, "", Ui.ACCENT, Ui.ON_ACCENT, 56);
        btnScan.setTextSize(16);
        btnScan.setOnClickListener(v -> toggle());
        root.addView(btnScan, mt(btnScan, dp(16)));
        styleScan(false);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF1F272F));
        root.addView(bar, mt(bar, dp(12)));

        tvStatus = Ui.text(this, "", 13, Ui.MUTED, false);
        root.addView(tvStatus, mt(tvStatus, dp(6)));

        results = Ui.col(this, 8);
        root.addView(results, mt(results, dp(8)));

        btnShare = Ui.pill(this, L.tr("Поделиться отчётом", "Share report", "Есеппен бөлісу"), 0, 0xFFC9D3DB, 52);
        btnShare.setVisibility(View.GONE);
        btnShare.setOnClickListener(v -> share());
        root.addView(btnShare, mt(btnShare, dp(16)));
    }

    private void styleScan(boolean running) {
        if (running) { btnScan.setText(L.tr("Остановить", "Stop", "Тоқтату")); Ui.restylePill(this, btnScan, Ui.RED, 0xFFFFFFFF, 56); }
        else { btnScan.setText(L.tr("Сканировать блоки", "Scan modules", "Блоктарды сканерлеу")); Ui.restylePill(this, btnScan, Ui.ACCENT, Ui.ON_ACCENT, 56); }
    }

    private void toggle() {
        if (worker != null && worker.isAlive()) { cancel = true; tvStatus.setText(L.tr("Остановка…", "Stopping…", "Тоқтатылуда…")); return; }
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1);
            return;
        }
        String addr = Prefs.deviceAddr(this);
        BluetoothManager bm = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        BluetoothAdapter a = bm == null ? null : bm.getAdapter();
        if (addr == null || a == null) {
            toast(L.tr("Выберите адаптер ELM327 в настройках", "Choose the ELM327 adapter in Settings", "Баптауларда ELM327 адаптерін таңдаңыз"));
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        if (!a.isEnabled()) { toast(L.tr("Включите Bluetooth", "Turn Bluetooth on", "Bluetooth-ты қосыңыз")); return; }
        final BluetoothDevice dev = a.getRemoteDevice(addr);
        cancel = false;
        results.removeAllViews();
        btnShare.setVisibility(View.GONE);
        styleScan(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        worker = new Thread(() -> run(dev), "module-scan");
        worker.start();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] res) {
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) toggle();
        else toast(L.tr("Нужно разрешение «Устройства поблизости»", "The \"Nearby devices\" permission is needed", "«Жақын құрылғылар» рұқсаты қажет"));
    }

    private void status(String s) { runOnUiThread(() -> tvStatus.setText(s)); }

    void postProgress(final int pct, final String note) {
        runOnUiThread(() -> { bar.setProgress(pct); tvStatus.setText(L.tr("Опрос ", "Scanning ", "Сұрау ") + note); });
    }

    boolean isCancelled() { return cancel; }

    static class UiProgress implements ModuleScanner.Progress {
        private final ScanActivity a;
        UiProgress(ScanActivity a) { this.a = a; }
        @Override public void onProgress(int done, int total, String note) { a.postProgress(done * 100 / Math.max(1, total), note); }
        @Override public boolean cancelled() { return a.isCancelled(); }
    }

    private void run(BluetoothDevice dev) {
        Elm elm = new Elm();
        List<ModuleScanner.Module> mods = new ArrayList<>();
        String err = null;
        try {
            status(L.tr("Подключение к адаптеру…", "Connecting to the adapter…", "Адаптерге қосылуда…"));
            elm.connect(dev);
            status(L.tr("Инициализация…", "Initialising…", "Іске қосылуда…"));
            String proto = elm.init();
            if (!elm.isCan11bit())
                throw new java.io.IOException(L.trf("Протокол «%s» — сканер блоков работает только с CAN 11 бит.",
                        "Protocol \"%s\" — the module scanner works only with 11-bit CAN.",
                        "«%s» протоколы — блоктар сканері тек 11 биттік CAN-мен жұмыс істейді.", proto));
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
        styleScan(false);
        if (err == null && !cancel) bar.setProgress(100);
        if (err != null) { tvStatus.setText(L.tr("Ошибка: ", "Error: ", "Қате: ") + err); if (mods.isEmpty()) return; }
        else tvStatus.setText(cancel ? L.tr("Остановлено пользователем", "Stopped by user", "Пайдаланушы тоқтатты") : L.tr("Сканирование завершено", "Scan complete", "Сканерлеу аяқталды"));

        int total = 0;
        for (ModuleScanner.Module m : mods) total += m.dtcs.size();
        TextView sum = Ui.text(this, L.trf("Найдено блоков: %d · кодов ошибок: %d", "Modules found: %d · fault codes: %d", "Табылған блоктар: %d · қате кодтары: %d", mods.size(), total), 16, Ui.TEXT, true);
        results.addView(sum);
        if (mods.isEmpty()) {
            results.addView(Ui.text(this, L.tr(
                    "Ни один блок не ответил. Возможно, адаптер-клон не поддерживает смену заголовков (ATSH) или управление потоком CAN, либо зажигание выключено.",
                    "No module answered. The clone adapter may not support header changes (ATSH) or CAN flow control, or the ignition is off.",
                    "Бірде-бір блок жауап бермеді. Клон-адаптер тақырыптарды ауыстыруды (ATSH) немесе CAN ағынын басқаруды қолдамауы мүмкін, не тұтандыру сөндірулі."), 14, Ui.MUTED, false));
        }
        for (ModuleScanner.Module m : mods) results.addView(card(m));

        lastReport = L.tr("Сканирование блоков ", "Module scan ", "Блоктарды сканерлеу ") + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date())
                + "\nNissan X-Trail T32 2.5\n" + ModuleScanner.report(mods);
        try {
            lastFile = new File(MainActivity.logDir(this), "modules_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".txt");
            try (OutputStream o = new FileOutputStream(lastFile)) { o.write(lastReport.getBytes("UTF-8")); }
            btnShare.setVisibility(View.VISIBLE);
        } catch (Exception e) { toast(L.tr("Не удалось сохранить отчёт: ", "Could not save the report: ", "Есепті сақтау мүмкін болмады: ") + e.getMessage()); }
    }

    private View card(ModuleScanner.Module m) {
        boolean bad = !m.dtcs.isEmpty();
        int s = bad ? 3 : m.error != null ? 1 : 0;
        LinearLayout c = Ui.col(this, 4);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        c.setBackground(Ui.round(this, Ui.SEV_BG[s], 16, Ui.SEV_STROKE[s]));
        c.addView(Ui.text(this, m.name, 15, Ui.TEXT, true));
        c.addView(Ui.text(this, String.format(Locale.US, "0x%03X → 0x%03X · %s", m.reqId, m.respId, m.protocol), 12, Ui.MUTED, false));
        String body;
        if (m.error != null) body = m.error;
        else if (!bad) body = L.tr("✓ Ошибок нет", "✓ No fault codes", "✓ Қателер жоқ");
        else {
            StringBuilder sb = new StringBuilder();
            for (ModuleScanner.Dtc d : m.dtcs) {
                List<String> fl = new ArrayList<>();
                if (d.active) fl.add(L.tr("активна", "active", "белсенді"));
                if (d.confirmed) fl.add(L.tr("сохранена", "stored", "сақталған"));
                if (d.pending) fl.add(L.tr("ожидающая", "pending", "күтудегі"));
                sb.append("• ").append(d.code).append(" — ").append(ModuleScanner.describe(d.code));
                if (!fl.isEmpty()) sb.append(" [").append(String.join(", ", fl)).append("]");
                sb.append('\n');
            }
            body = sb.toString().trim();
        }
        c.addView(Ui.text(this, body, 14, Ui.SEV_TEXT[s], false));
        return c;
    }

    private void share() {
        if (lastReport == null) return;
        Intent s = new Intent(Intent.ACTION_SEND);
        s.setType("text/plain");
        s.putExtra(Intent.EXTRA_SUBJECT, L.tr("Сканирование блоков X-Trail", "X-Trail module scan", "X-Trail блоктарын сканерлеу"));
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
        startActivity(Intent.createChooser(s, L.tr("Отправить отчёт", "Send report", "Есепті жіберу")));
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    @Override
    protected void onDestroy() { cancel = true; super.onDestroy(); }
}

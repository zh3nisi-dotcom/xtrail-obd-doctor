package kz.obdfuel;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MainActivity extends Activity implements ObdLogger.Listener {

    static final String PREFS = "obdfuel";
    private static final int REQ_BT = 1;

    private SharedPreferences prefs;
    private TextView tvAdapter, tvStatus, tvDtc, tvRows;
    private Button btnStart;
    private final TextView[] tiles = new TextView[4];
    private final java.util.Map<String, TextView> paramTiles = new java.util.LinkedHashMap<>();
    private TextView tvCooling;
    private LinearLayout allParamsBox;
    private ObdLogger logger;
    private Runnable afterPermission;

    static File logDir(Context c) {
        File d = c.getExternalFilesDir("logs");
        if (d == null) d = new File(c.getFilesDir(), "logs");
        d.mkdirs();
        return d;
    }

    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);

        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(12), dp(14), dp(24));
        sv.addView(root);

        TextView h = new TextView(this);
        h.setText("X-Trail OBD Doctor\nДиагностика расхода · Nissan X-Trail T32 2.5 · ELM327 · v1.4");
        h.setTextSize(16); h.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(h);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(6));
        tvAdapter = new TextView(this);
        tvAdapter.setTextSize(14);
        row.addView(tvAdapter, new LinearLayout.LayoutParams(0, -2, 1));
        TextView gear = new TextView(this);
        gear.setText("⚙  Настройки");
        gear.setTextSize(15);
        gear.setTextColor(0xFF2F4FC4);
        gear.setPadding(dp(12), dp(12), dp(4), dp(12));
        gear.setContentDescription("Настройки");
        gear.setOnClickListener(v -> openSettings());
        row.addView(gear);
        tvAdapter.setOnClickListener(v -> openSettings());
        root.addView(row);
        updateAdapterLabel();

        btnStart = new Button(this);
        btnStart.setText("▶  Подключиться и начать запись");
        btnStart.setTextSize(16);
        btnStart.setOnClickListener(v -> toggle());
        root.addView(btnStart, new LinearLayout.LayoutParams(-1, dp(60)));

        tvStatus = new TextView(this);
        tvStatus.setPadding(0, dp(8), 0, dp(8));
        tvStatus.setText("Вставьте ELM327 в разъём OBD (под рулём слева), заведите двигатель, сопрягите адаптер в настройках Bluetooth телефона (PIN обычно 1234 или 0000).");
        root.addView(tvStatus);

        tvCooling = new TextView(this);
        tvCooling.setPadding(dp(12), dp(10), dp(12), dp(10));
        tvCooling.setTextSize(14);
        tvCooling.setTypeface(Typeface.DEFAULT_BOLD);
        tvCooling.setText("Система охлаждения: —");
        setCoolingColor(0xFFECEFF1, 0xFF455A64);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.setMargins(0, dp(4), 0, dp(6));
        root.addView(tvCooling, clp);

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        String[] labels = {"Расход сейчас", "Расход поездки", "Пробег / топливо", "Топливная система"};
        for (int i = 0; i < tiles.length; i++) {
            TextView t = tile(labels[i], 0xFFE3F2FD, 14);
            grid.addView(t, cell(i));
            tiles[i] = t;
        }
        root.addView(grid);
        tvRows = new TextView(this);
        tvRows.setPadding(0, dp(4), 0, 0);
        tvRows.setTextColor(0xFF777777);
        root.addView(tvRows);

        tvDtc = new TextView(this);
        tvDtc.setPadding(0, dp(8), 0, dp(8));
        root.addView(tvDtc);

        Button an = new Button(this);
        an.setText("📊  Анализ записей");
        an.setOnClickListener(v -> startActivity(new Intent(this, AnalysisActivity.class)));
        root.addView(an, new LinearLayout.LayoutParams(-1, dp(56)));

        Button scan = new Button(this);
        scan.setText("🔍  Ошибки всех блоков");
        scan.setOnClickListener(v -> {
            if (logger != null && logger.isRunning()) { toast("Сначала остановите запись — адаптер занят"); return; }
            startActivity(new Intent(this, ScanActivity.class));
        });
        root.addView(scan, new LinearLayout.LayoutParams(-1, dp(56)));


        TextView hdr = new TextView(this);
        hdr.setText("Все параметры (обновляются во время записи)");
        hdr.setTypeface(Typeface.DEFAULT_BOLD);
        hdr.setTextSize(15);
        hdr.setPadding(0, dp(14), 0, dp(4));
        root.addView(hdr);
        GridLayout all = new GridLayout(this);
        all.setColumnCount(2);
        int k = 0;
        for (Params.P p : Params.ALL) {
            if (p.pid < 0 || p.col.equals("fuel_status")) continue;
            TextView t = tile(p.label, 0xFFF1F4F8, 13);
            all.addView(t, cell(k++));
            paramTiles.put(p.col, t);
        }
        root.addView(all);
        TextView note = new TextView(this);
        note.setTextColor(0xFF888888);
        note.setTextSize(12);
        note.setText("«нет у ЭБУ» — параметр не поддерживается блоком двигателя. Быстрые параметры обновляются каждую секунду, температуры — раз в 2–8 с, редкие — раз в ~40 с.");
        root.addView(note);

        TextView tips = new TextView(this);
        tips.setPadding(0, dp(14), 0, 0);
        tips.setTextColor(0xFF555555);
        tips.setText("Как снять полезный лог:\n" +
                "1. Начните запись на холодном двигателе (простоял 6+ часов) — так видно прогрев, момент открытия термостата и проверяются датчики температуры.\n" +
                "2. Езжайте 25–40 минут: город, пробка, затем 10+ минут ровно 60 и 90 км/ч.\n" +
                "3. Экран не гасится во время записи — держите телефон на зарядке.\n" +
                "4. Для калибровки расхода: заправьтесь до полного, запишите все поездки до следующей полной заправки, " +
                "и в анализе задайте коэффициент = залито литров / посчитано приложением.\n" +
                "5. Файл CSV можно экспортировать и прислать для подробного разбора.");
        root.addView(tips);

        setContentView(sv);
    }

    private void updateAdapterLabel() {
        String name = prefs.getString("dev_name", null);
        tvAdapter.setText(name == null ? "Адаптер не выбран" : "Адаптер: " + name);
    }

    private BluetoothAdapter bt() {
        BluetoothManager m = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    private void withBtPermission(Runnable r) {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            afterPermission = r;
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQ_BT);
            return;
        }
        BluetoothAdapter a = bt();
        if (a == null) { toast("На устройстве нет Bluetooth"); return; }
        if (!a.isEnabled()) {
            toast("Включите Bluetooth");
            try { startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)); } catch (Exception ignored) { }
            return;
        }
        r.run();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] res) {
        if (code == REQ_BT && res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED && afterPermission != null) {
            Runnable r = afterPermission; afterPermission = null;
            withBtPermission(r);
        } else if (code == REQ_BT) {
            toast("Без разрешения «Устройства поблизости» подключиться к адаптеру нельзя");
        }
    }

    @SuppressWarnings("MissingPermission")
    private void pickDevice() {
        Set<BluetoothDevice> bonded = bt().getBondedDevices();
        final List<BluetoothDevice> list = new ArrayList<>(bonded);
        if (list.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("Нет сопряжённых устройств")
                    .setMessage("Сначала сопрягите ELM327 в настройках Bluetooth телефона (обычно называется OBDII, OBD2, V-LINK; PIN 1234 или 0000).")
                    .setPositiveButton("Открыть настройки", (d, w) -> startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)))
                    .setNegativeButton("Отмена", null).show();
            return;
        }
        // likely OBD adapters first
        list.sort((x, y) -> Boolean.compare(!looksObd(x), !looksObd(y)));
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) names[i] = (list.get(i).getName() == null ? "?" : list.get(i).getName()) + "\n" + list.get(i).getAddress();
        new AlertDialog.Builder(this).setTitle("Выберите ELM327").setItems(names, (d, w) -> {
            BluetoothDevice dev = list.get(w);
            prefs.edit().putString("dev_addr", dev.getAddress()).putString("dev_name", dev.getName() == null ? dev.getAddress() : dev.getName()).apply();
            updateAdapterLabel();
        }).show();
    }

    @SuppressWarnings("MissingPermission")
    private static boolean looksObd(BluetoothDevice d) {
        String n = d.getName() == null ? "" : d.getName().toUpperCase(Locale.US);
        return n.contains("OBD") || n.contains("ELM") || n.contains("LINK") || n.contains("VGATE") || n.contains("KONNWEI") || n.contains("CAR");
    }

    private void toggle() {
        if (logger != null && logger.isRunning()) {
            logger.stop();
            btnStart.setEnabled(false);
            tvStatus.setText("Остановка…");
            return;
        }
        withBtPermission(() -> {
            String addr = Prefs.deviceAddr(this);
            if (addr == null) { toast("Выберите адаптер ELM327 в настройках"); openSettings(); return; }
            BluetoothDevice dev = bt().getRemoteDevice(addr);
            logger = new ObdLogger(dev, logDir(this), Prefs.calib(this), Prefs.fullPoll(this), this);
            logger.start();
            btnStart.setText("■  Остановить запись");
            tvDtc.setText("");
            if (Prefs.keepScreen(this)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        });
    }

    // ---------------- Listener (called from worker thread) ----------------

    @Override public void onStatus(String s) { runOnUiThread(() -> tvStatus.setText(s)); }

    @Override public void onDtc(String stored, String pending) {
        runOnUiThread(() -> {
            if (stored.isEmpty() && pending.isEmpty()) {
                tvDtc.setTextColor(0xFF2E7D32);
                tvDtc.setText("Ошибок двигателя нет (сохранённых и ожидающих).");
            } else {
                tvDtc.setTextColor(0xFFC62828);
                tvDtc.setText("Коды ошибок — сохранённые: " + (stored.isEmpty() ? "нет" : stored) + "; ожидающие: " + (pending.isEmpty() ? "нет" : pending));
            }
        });
    }

    @Override public void onValues(double[] v, int rows, double km, double l, String cooling) {
        runOnUiThread(() -> {
            double lph = v[LogWriter.idx("fuel_lph")], spd = v[LogWriter.idx("speed")];
            String now = Double.isNaN(lph) ? "—" : String.format(Locale.US, "%.1f л/ч", lph);
            if (!Double.isNaN(lph) && spd > 5) now += String.format(Locale.US, " · %.1f л/100", lph / spd * 100);
            set(0, now);
            set(1, km > 0.5 ? String.format(Locale.US, "%.1f л/100 км", l / km * 100) : "—");
            set(2, String.format(Locale.US, "%.1f км · %.2f л", km, l));
            set(3, Params.fuelStatusText(v[LogWriter.idx("fuel_status")]));
            for (java.util.Map.Entry<String, TextView> e : paramTiles.entrySet()) {
                Params.P p = Params.byCol(e.getKey());
                double x = v[LogWriter.idx(e.getKey())];
                String val = Double.isNaN(x) ? (rows > 60 ? "нет у ЭБУ" : "—") : String.format(Locale.US, p.fmt, x) + (p.unit.isEmpty() ? "" : " " + p.unit);
                e.getValue().setText(p.label + "\n" + val);
                e.getValue().setAlpha(Double.isNaN(x) && rows > 60 ? 0.45f : 1f);
            }
            tvCooling.setText("Система охлаждения: " + cooling);
            if (cooling.startsWith("ПЕРЕГРЕВ") || cooling.startsWith("⚠")) setCoolingColor(0xFFFFEBEE, 0xFFC62828);
            else if (cooling.startsWith("Рабочий")) setCoolingColor(0xFFE8F5E9, 0xFF2E7D32);
            else if (cooling.startsWith("Горячо") || cooling.startsWith("Ниже") || cooling.contains("не хватает")) setCoolingColor(0xFFFFF3E0, 0xFFEF6C00);
            else setCoolingColor(0xFFE3F2FD, 0xFF1565C0);
            tvRows.setText("Записано строк: " + rows);
        });
    }

    @Override public void onStopped(String reason, File file) {
        runOnUiThread(() -> {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            btnStart.setEnabled(true);
            btnStart.setText("▶  Подключиться и начать запись");
            tvStatus.setText(reason + (file != null ? "\nФайл: " + file.getName() : ""));
            if (file != null && file.length() > 0) {
                new AlertDialog.Builder(this).setTitle("Запись завершена")
                        .setMessage(reason + "\n\nОткрыть анализ этой записи?")
                        .setPositiveButton("Анализ", (d, w) -> startActivity(new Intent(this, AnalysisActivity.class).putExtra("file", file.getAbsolutePath())))
                        .setNegativeButton("Позже", null).show();
            }
        });
    }

    private void set(int i, String val) { tiles[i].setText(tiles[i].getTag() + "\n" + val); }

    private TextView tile(String label, int color, int size) {
        TextView t = new TextView(this);
        t.setPadding(dp(10), dp(8), dp(10), dp(8));
        t.setTextSize(size);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color); bg.setCornerRadius(dp(8));
        t.setBackground(bg);
        t.setText(label + "\n—");
        t.setTag(label);
        return t;
    }

    private GridLayout.LayoutParams cell(int i) {
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(i / 2), GridLayout.spec(i % 2, 1f));
        lp.width = 0; lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        return lp;
    }

    private void setCoolingColor(int bgc, int fg) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgc); bg.setCornerRadius(dp(8)); bg.setStroke(dp(1), fg);
        tvCooling.setBackground(bg);
        tvCooling.setTextColor(fg);
    }

    private static String fmt(double[] v, String col, String f) {
        double x = v[LogWriter.idx(col)];
        return Double.isNaN(x) ? "—" : String.format(Locale.US, f, x);
    }

    private void makeDemo() {
        String[] opts = {"Исправный автомобиль", "Термостат не закрывается", "Подсос воздуха", "Богатая смесь", "Термостат открывается поздно (перегрев)", "Горячий воздух на впуске"};
        new AlertDialog.Builder(this).setTitle("Демо-запись").setItems(opts, (d, w) -> {
            try {
                File f = new File(logDir(this), "demo_" + w + "_" + new SimpleDateFormat("HHmmss", Locale.US).format(new Date()) + ".csv");
                Simulator.generate(new OutputStreamWriter(new FileOutputStream(f), "UTF-8"), w, System.currentTimeMillis());
                startActivity(new Intent(this, AnalysisActivity.class).putExtra("file", f.getAbsolutePath()));
            } catch (Exception e) { toast("Ошибка: " + e.getMessage()); }
        }).show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private void openSettings() {
        if (logger != null && logger.isRunning()) { toast("Настройки применятся к следующей записи"); }
        startActivity(new Intent(this, SettingsActivity.class));
    }

    @Override
    public boolean onCreateOptionsMenu(android.view.Menu menu) {
        android.view.MenuItem it = menu.add(0, 1, 0, "Настройки");
        it.setIcon(android.R.drawable.ic_menu_preferences);
        it.setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(android.view.MenuItem item) {
        if (item.getItemId() == 1) { openSettings(); return true; }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (tvAdapter != null) updateAdapterLabel();
    }

    @Override
    public void onBackPressed() {
        if (logger != null && logger.isRunning()) {
            new AlertDialog.Builder(this).setTitle("Идёт запись")
                    .setMessage("Выход остановит запись. Остановить и выйти?")
                    .setPositiveButton("Остановить", (d, w) -> { logger.stop(); finish(); })
                    .setNegativeButton("Продолжить запись", null).show();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (logger != null) logger.stop();
        super.onDestroy();
    }
}

package kz.obdfuel;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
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

/** All adjustable parameters in one screen. */
public class SettingsActivity extends Activity {
    private static final int REQ_BT = 11;
    private TextView tvAdapter, tvCalib;
    private LinearLayout root;

    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        ScrollView sv = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), dp(24));
        sv.addView(root);

        // --- connection
        section("ПОДКЛЮЧЕНИЕ");
        LinearLayout conn = card();
        tvAdapter = row(conn, "Адаптер ELM327", "", v -> withBt(this::pickDevice), true);
        LinearLayout poll = rowBox(conn, false);
        TextView pl = label("Режим опроса");
        poll.addView(pl);
        TextView ph = hint("«Расход» — только параметры для анализа расхода и охлаждения, обновляются чаще. «Полный» — все ~30 параметров.");
        poll.addView(ph);
        RadioGroup rg = new RadioGroup(this);
        rg.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton rFuel = radio("Расход"), rFull = radio("Полный");
        rg.addView(rFuel); rg.addView(rFull);
        (Prefs.fullPoll(this) ? rFull : rFuel).setChecked(true);
        rg.setOnCheckedChangeListener((g, id) -> Prefs.setFullPoll(this, id == rFull.getId()));
        poll.addView(rg);
        root.addView(conn);

        // --- fuel
        section("РАСХОД");
        LinearLayout fuel = card();
        tvCalib = row(fuel, "Коэффициент калибровки", "", v -> editCalib(), false);
        LinearLayout ch = rowBox(fuel, false);
        ch.addView(hint("Заправьтесь до полного, запишите все поездки до следующей полной заправки. Коэффициент = залито литров ÷ литры, посчитанные приложением. Обычно 0.8–1.2."));
        root.addView(fuel);

        // --- recording
        section("ЗАПИСЬ");
        LinearLayout rec = card();
        LinearLayout ks = rowBox(rec, false);
        ks.setOrientation(LinearLayout.HORIZONTAL);
        ks.setGravity(Gravity.CENTER_VERTICAL);
        TextView kl = label("Не гасить экран во время записи");
        ks.addView(kl, new LinearLayout.LayoutParams(0, -2, 1));
        Switch sw = new Switch(this);
        sw.setChecked(Prefs.keepScreen(this));
        sw.setContentDescription("Не гасить экран во время записи");
        sw.setOnCheckedChangeListener((x, on) -> Prefs.setKeepScreen(this, on));
        ks.addView(sw);
        root.addView(rec);

        // --- data
        section("ДАННЫЕ");
        LinearLayout data = card();
        row(data, "Демо-запись (без машины)", "›", v -> makeDemo(), true);
        TextView del = row(data, "Удалить все записи", "", v -> deleteAll(), false);
        ((TextView) ((LinearLayout) del.getParent()).getChildAt(0)).setTextColor(0xFFC62828);
        root.addView(data);

        // --- about
        section("О ПРИЛОЖЕНИИ");
        LinearLayout about = card();
        String ver = "?";
        try { ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
        row(about, "Версия", ver, null, false);
        row(about, "Исходники и описание", "GitHub ›", v -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/zh3nisi-dotcom/xtrail-obd-doctor"))); } catch (Exception ignored) { }
        }, false);
        root.addView(about);

        setContentView(sv);
        refresh();
    }

    @Override
    public boolean onNavigateUp() { finish(); return true; }

    private void refresh() {
        String n = Prefs.deviceName(this);
        tvAdapter.setText(n == null ? "не выбран ›" : n + " ›");
        tvCalib.setText(String.format(Locale.US, "× %.2f ›", Prefs.calib(this)));
    }

    // ---------------- building blocks ----------------

    private void section(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextSize(12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setLetterSpacing(0.06f);
        tv.setTextColor(0xFF5F6B7A);
        tv.setPadding(dp(4), dp(18), 0, dp(6));
        root.addView(tv);
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFF2F4F8); bg.setCornerRadius(dp(16));
        c.setBackground(bg);
        return c;
    }

    private LinearLayout rowBox(LinearLayout parent, boolean clickable) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(dp(16), dp(12), dp(16), dp(12));
        r.setMinimumHeight(dp(56));
        if (parent.getChildCount() > 0) {
            View div = new View(this);
            div.setBackgroundColor(0xFFE1E5EC);
            parent.addView(div, new LinearLayout.LayoutParams(-1, 1));
        }
        parent.addView(r);
        return r;
    }

    /** A label/value row; returns the value TextView. */
    private TextView row(LinearLayout parent, String title, String value, View.OnClickListener l, boolean unused) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(16), 0, dp(16), 0);
        r.setMinimumHeight(dp(56));
        if (parent.getChildCount() > 0) {
            View div = new View(this);
            div.setBackgroundColor(0xFFE1E5EC);
            parent.addView(div, new LinearLayout.LayoutParams(-1, 1));
        }
        TextView t = label(title);
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(15);
        v.setTextColor(0xFF4A5566);
        r.addView(v);
        if (l != null) { r.setOnClickListener(l); r.setClickable(true); r.setBackgroundResource(android.R.drawable.list_selector_background); }
        parent.addView(r);
        return v;
    }

    private TextView label(String s) { TextView t = new TextView(this); t.setText(s); t.setTextSize(16); t.setTextColor(0xFF161A23); return t; }

    private TextView hint(String s) { TextView t = new TextView(this); t.setText(s); t.setTextSize(13); t.setTextColor(0xFF5F6B7A); t.setPadding(0, dp(4), 0, dp(4)); return t; }

    private RadioButton radio(String s) {
        RadioButton r = new RadioButton(this);
        r.setText(s); r.setTextSize(15); r.setId(View.generateViewId());
        r.setMinHeight(dp(48)); r.setPadding(dp(4), 0, dp(20), 0);
        return r;
    }

    // ---------------- actions ----------------

    private void editCalib() {
        final EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        et.setText(String.format(Locale.US, "%.2f", Prefs.calib(this)));
        et.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this).setTitle("Коэффициент калибровки")
                .setMessage("От 0.5 до 2.0. 1.00 — без поправки.")
                .setView(et)
                .setPositiveButton("Сохранить", (d, w) -> {
                    try {
                        double c = Double.parseDouble(et.getText().toString().replace(',', '.'));
                        if (c < 0.5 || c > 2.0) throw new NumberFormatException();
                        Prefs.setCalib(this, c);
                        refresh();
                    } catch (NumberFormatException e) { toast("Введите число от 0.5 до 2.0"); }
                })
                .setNeutralButton("Сбросить", (d, w) -> { Prefs.setCalib(this, 1.0); refresh(); })
                .setNegativeButton("Отмена", null).show();
    }

    private BluetoothAdapter bt() {
        BluetoothManager m = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    private Runnable pending;

    private void withBt(Runnable r) {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            pending = r;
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
        if (code == REQ_BT && res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED && pending != null) {
            Runnable r = pending; pending = null; withBt(r);
        } else if (code == REQ_BT) toast("Без разрешения «Устройства поблизости» выбрать адаптер нельзя");
    }

    @SuppressWarnings("MissingPermission")
    private void pickDevice() {
        final List<BluetoothDevice> list = new ArrayList<>(bt().getBondedDevices());
        if (list.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("Нет сопряжённых устройств")
                    .setMessage("Сначала сопрягите ELM327 в настройках Bluetooth телефона (обычно OBDII, OBD2, V-LINK; PIN 1234 или 0000).")
                    .setPositiveButton("Открыть Bluetooth", (d, w) -> startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)))
                    .setNegativeButton("Отмена", null).show();
            return;
        }
        list.sort((x, y) -> Boolean.compare(!looksObd(x), !looksObd(y)));
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) names[i] = (list.get(i).getName() == null ? "?" : list.get(i).getName()) + "\n" + list.get(i).getAddress();
        new AlertDialog.Builder(this).setTitle("Выберите ELM327").setItems(names, (d, w) -> {
            BluetoothDevice dev = list.get(w);
            Prefs.setDevice(this, dev.getAddress(), dev.getName() == null ? dev.getAddress() : dev.getName());
            refresh();
        }).show();
    }

    @SuppressWarnings("MissingPermission")
    private static boolean looksObd(BluetoothDevice d) {
        String n = d.getName() == null ? "" : d.getName().toUpperCase(Locale.US);
        return n.contains("OBD") || n.contains("ELM") || n.contains("LINK") || n.contains("VGATE") || n.contains("KONNWEI") || n.contains("KWOK") || n.contains("CAR");
    }

    private void makeDemo() {
        String[] opts = {"Исправный автомобиль", "Термостат не закрывается", "Подсос воздуха", "Богатая смесь", "Термостат открывается поздно (перегрев)", "Горячий воздух на впуске"};
        new AlertDialog.Builder(this).setTitle("Демо-запись").setItems(opts, (d, w) -> {
            try {
                File f = new File(MainActivity.logDir(this), "demo_" + w + "_" + new SimpleDateFormat("HHmmss", Locale.US).format(new Date()) + ".csv");
                Simulator.generate(new OutputStreamWriter(new FileOutputStream(f), "UTF-8"), w, System.currentTimeMillis());
                startActivity(new Intent(this, AnalysisActivity.class).putExtra("file", f.getAbsolutePath()));
            } catch (Exception e) { toast("Ошибка: " + e.getMessage()); }
        }).show();
    }

    private void deleteAll() {
        final File[] files = MainActivity.logDir(this).listFiles();
        int n = files == null ? 0 : files.length;
        if (n == 0) { toast("Записей нет"); return; }
        new AlertDialog.Builder(this).setTitle("Удалить все записи?")
                .setMessage("Будет удалено файлов: " + n + ". Это нельзя отменить. Экспортированные в «Загрузки» копии останутся.")
                .setPositiveButton("Удалить", (d, w) -> {
                    int k = 0;
                    for (File f : files) if (f.delete()) k++;
                    toast("Удалено: " + k);
                })
                .setNegativeButton("Отмена", null).show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}

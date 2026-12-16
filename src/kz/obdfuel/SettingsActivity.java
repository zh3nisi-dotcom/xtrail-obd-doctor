package kz.obdfuel;

import android.Manifest;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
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

/** All adjustable parameters in one screen (variant A). */
public class SettingsActivity extends BaseActivity {
    private static final int REQ_BT = 11;
    private TextView tvAdapter, tvCalib, tvLang;
    private Button bFuel, bFull;
    private Runnable pending;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = scaffold(-1);

        LinearLayout head = Ui.row(this, 12);
        TextView back = Ui.iconButton(this, "‹", L.tr("Назад", "Back", "Артқа"));
        back.setTextSize(26);
        back.setOnClickListener(v -> finish());
        head.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));
        head.addView(Ui.title(this, L.tr("Настройки", "Settings", "Баптаулар"), 22));
        root.addView(head);

        // --- language
        root.addView(Ui.section(this, L.tr("Язык", "Language", "Тіл")));
        LinearLayout lang = Ui.card(this, 0);
        tvLang = row(lang, L.tr("Язык интерфейса", "App language", "Қосымша тілі"), "", v -> pickLang());
        root.addView(lang);

        // --- connection
        root.addView(Ui.section(this, L.tr("Подключение", "Connection", "Қосылу")));
        LinearLayout conn = Ui.card(this, 0);
        tvAdapter = row(conn, L.tr("Адаптер ELM327", "ELM327 adapter", "ELM327 адаптері"), "", v -> withBt(this::pickDevice));
        divider(conn);
        LinearLayout poll = Ui.col(this, 10);
        poll.setPadding(dp(16), dp(12), dp(16), dp(14));
        poll.addView(Ui.text(this, L.tr("Режим опроса", "Polling mode", "Сұрау режимі"), 15, Ui.TEXT, false));
        LinearLayout seg = Ui.row(this, 4);
        seg.setPadding(dp(4), dp(4), dp(4), dp(4));
        seg.setBackground(Ui.round(this, Ui.BG, 12, 0));
        bFuel = segButton(L.tr("Расход · быстро", "Fuel · fast", "Шығын · жылдам"));
        bFull = segButton(L.tr("Все ~30 PID", "All ~30 PIDs", "Барлық ~30 PID"));
        bFuel.setOnClickListener(v -> { Prefs.setFullPoll(this, false); refresh(); });
        bFull.setOnClickListener(v -> { Prefs.setFullPoll(this, true); refresh(); });
        seg.addView(bFuel, new LinearLayout.LayoutParams(0, dp(40), 1));
        seg.addView(bFull, new LinearLayout.LayoutParams(0, dp(40), 1));
        poll.addView(seg);
        poll.addView(Ui.text(this, L.tr(
                "«Расход» — только параметры для анализа расхода и охлаждения, обновляются чаще. «Все» — полный набор.",
                "\"Fuel\" — only the parameters for fuel and cooling analysis, updated more often. \"All\" — the full set.",
                "«Шығын» — тек отын шығыны мен салқындатуды талдауға қажеттілері, жиірек жаңартылады. «Барлығы» — толық жиынтық."), 13, Ui.MUTED, false));
        conn.addView(poll);
        root.addView(conn);

        // --- fuel
        root.addView(Ui.section(this, L.tr("Расход", "Fuel", "Отын шығыны")));
        LinearLayout fuel = Ui.card(this, 0);
        tvCalib = row(fuel, L.tr("Коэффициент калибровки", "Correction factor", "Түзету коэффициенті"), "", v -> editCalib());
        TextView ch = Ui.text(this, L.tr(
                "Залито литров ÷ посчитано приложением, по замеру «полный бак — полный бак». Обычно 0.8–1.2.",
                "Litres filled ÷ litres calculated by the app, from a full-tank-to-full-tank test. Usually 0.8–1.2.",
                "Құйылған литр ÷ қосымша есептеген литр, «толық бак — толық бак» өлшемі бойынша. Әдетте 0.8–1.2."), 13, Ui.MUTED, false);
        ch.setPadding(dp(16), 0, dp(16), dp(14));
        fuel.addView(ch);
        root.addView(fuel);

        // --- recording
        root.addView(Ui.section(this, L.tr("Запись и экран", "Recording & screen", "Жазу және экран")));
        LinearLayout rec = Ui.card(this, 0);
        LinearLayout ks = Ui.row(this, 8);
        ks.setPadding(dp(16), 0, dp(12), 0);
        ks.setMinimumHeight(dp(56));
        TextView kl = Ui.text(this, L.tr("Не гасить экран при записи", "Keep screen on while recording", "Жазу кезінде экранды сөндірмеу"), 15, Ui.TEXT, false);
        ks.addView(kl, new LinearLayout.LayoutParams(0, -2, 1));
        Switch sw = new Switch(this);
        sw.setChecked(Prefs.keepScreen(this));
        sw.setContentDescription(kl.getText());
        sw.setOnCheckedChangeListener((x, on) -> Prefs.setKeepScreen(this, on));
        ks.addView(sw);
        rec.addView(ks);
        root.addView(rec);

        // --- data
        root.addView(Ui.section(this, L.tr("Данные", "Data", "Деректер")));
        LinearLayout data = Ui.card(this, 0);
        row(data, L.tr("Демо-запись (без машины)", "Demo log (no car)", "Демо-жазба (көліксіз)"), "›", v -> makeDemo());
        divider(data);
        TextView del = Ui.text(this, L.tr("Удалить все записи", "Delete all logs", "Барлық жазбаларды жою"), 15, Ui.RED_TEXT, false);
        del.setGravity(Gravity.CENTER_VERTICAL);
        del.setMinHeight(dp(56));
        del.setPadding(dp(16), 0, dp(16), 0);
        del.setOnClickListener(v -> deleteAll());
        data.addView(del);
        root.addView(data);

        // --- about
        root.addView(Ui.section(this, L.tr("О приложении", "About", "Қосымша туралы")));
        LinearLayout about = Ui.card(this, 0);
        String ver = "?";
        try { ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
        row(about, L.tr("Версия", "Version", "Нұсқа"), ver, null);
        divider(about);
        row(about, L.tr("Исходники и описание", "Source & docs", "Бастапқы код және сипаттама"), "GitHub ›", v -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/zh3nisi-dotcom/xtrail-obd-doctor"))); } catch (Exception ignored) { }
        });
        root.addView(about);

        refresh();
    }

    private void refresh() {
        String n = Prefs.deviceName(this);
        tvAdapter.setText(n == null ? L.tr("не выбран ›", "not selected ›", "таңдалмаған ›") : n + " ›");
        tvCalib.setText(String.format(Locale.US, "× %.2f ›", Prefs.calib(this)));
        tvLang.setText(L.name(L.lang) + " ›");
        boolean full = Prefs.fullPoll(this);
        styleSeg(bFuel, !full);
        styleSeg(bFull, full);
    }

    private Button segButton(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setStateListAnimator(null);
        b.setPadding(dp(4), 0, dp(4), 0);
        return b;
    }

    private void styleSeg(Button b, boolean on) {
        b.setBackground(Ui.round(this, on ? Ui.ACCENT_DARK : 0x00000000, 9, 0));
        b.setTextColor(on ? 0xFFFFFFFF : Ui.MUTED);
    }

    private void divider(LinearLayout parent) {
        View d = new View(this);
        d.setBackgroundColor(Ui.LINE);
        parent.addView(d, new LinearLayout.LayoutParams(-1, 1));
    }

    /** A label/value row; returns the value TextView. */
    private TextView row(LinearLayout parent, String title, String value, View.OnClickListener l) {
        LinearLayout r = Ui.row(this, 8);
        r.setPadding(dp(16), 0, dp(16), 0);
        r.setMinimumHeight(dp(56));
        r.addView(Ui.text(this, title, 15, Ui.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1));
        TextView v = Ui.text(this, value, 15, Ui.MUTED, false);
        r.addView(v);
        if (l != null) { r.setOnClickListener(l); r.setClickable(true); r.setBackgroundResource(android.R.drawable.list_selector_background); }
        parent.addView(r);
        return v;
    }

    // ---------------- actions ----------------

    private void pickLang() {
        final String[] codes = {L.EN, L.RU, L.KK};
        String[] names = {L.name(L.EN), L.name(L.RU), L.name(L.KK)};
        int cur = 0;
        for (int i = 0; i < codes.length; i++) if (codes[i].equals(L.lang)) cur = i;
        new AlertDialog.Builder(this).setTitle(L.tr("Язык интерфейса", "App language", "Қосымша тілі"))
                .setSingleChoiceItems(names, cur, (d, w) -> {
                    d.dismiss();
                    if (!codes[w].equals(L.lang)) {
                        Prefs.setLang(this, codes[w]);
                        recreate();   // other screens rebuild when they are shown again
                    }
                }).show();
    }

    private void editCalib() {
        final EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        et.setText(String.format(Locale.US, "%.2f", Prefs.calib(this)));
        et.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this).setTitle(L.tr("Коэффициент калибровки", "Correction factor", "Түзету коэффициенті"))
                .setMessage(L.tr("От 0.5 до 2.0. 1.00 — без поправки.", "From 0.5 to 2.0. 1.00 = no correction.", "0.5-тен 2.0-ге дейін. 1.00 — түзетусіз."))
                .setView(et)
                .setPositiveButton(L.tr("Сохранить", "Save", "Сақтау"), (d, w) -> {
                    try {
                        double c = Double.parseDouble(et.getText().toString().replace(',', '.'));
                        if (c < 0.5 || c > 2.0) throw new NumberFormatException();
                        Prefs.setCalib(this, c);
                        refresh();
                    } catch (NumberFormatException e) { toast(L.tr("Введите число от 0.5 до 2.0", "Enter a number from 0.5 to 2.0", "0.5-тен 2.0-ге дейінгі сан енгізіңіз")); }
                })
                .setNeutralButton(L.tr("Сбросить", "Reset", "Қалпына келтіру"), (d, w) -> { Prefs.setCalib(this, 1.0); refresh(); })
                .setNegativeButton(L.tr("Отмена", "Cancel", "Бас тарту"), null).show();
    }

    private BluetoothAdapter bt() {
        BluetoothManager m = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    private void withBt(Runnable r) {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            pending = r;
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQ_BT);
            return;
        }
        BluetoothAdapter a = bt();
        if (a == null) { toast(L.tr("На устройстве нет Bluetooth", "This device has no Bluetooth", "Құрылғыда Bluetooth жоқ")); return; }
        if (!a.isEnabled()) {
            toast(L.tr("Включите Bluetooth", "Turn Bluetooth on", "Bluetooth-ты қосыңыз"));
            try { startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)); } catch (Exception ignored) { }
            return;
        }
        r.run();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] res) {
        if (code == REQ_BT && res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED && pending != null) {
            Runnable r = pending; pending = null; withBt(r);
        } else if (code == REQ_BT) toast(L.tr("Без разрешения «Устройства поблизости» выбрать адаптер нельзя",
                "The \"Nearby devices\" permission is needed to choose the adapter", "Адаптерді таңдау үшін «Жақын құрылғылар» рұқсаты қажет"));
    }

    @SuppressWarnings("MissingPermission")
    private void pickDevice() {
        final List<BluetoothDevice> list = new ArrayList<>(bt().getBondedDevices());
        if (list.isEmpty()) {
            new AlertDialog.Builder(this).setTitle(L.tr("Нет сопряжённых устройств", "No paired devices", "Жұптастырылған құрылғылар жоқ"))
                    .setMessage(L.tr("Сначала сопрягите ELM327 в настройках Bluetooth телефона (обычно OBDII, OBD2, V-LINK; PIN 1234 или 0000).",
                            "First pair the ELM327 in the phone's Bluetooth settings (usually OBDII, OBD2, V-LINK; PIN 1234 or 0000).",
                            "Алдымен ELM327-ді телефонның Bluetooth баптауларында жұптастырыңыз (әдетте OBDII, OBD2, V-LINK; PIN 1234 немесе 0000)."))
                    .setPositiveButton(L.tr("Открыть Bluetooth", "Open Bluetooth", "Bluetooth ашу"), (d, w) -> startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)))
                    .setNegativeButton(L.tr("Отмена", "Cancel", "Бас тарту"), null).show();
            return;
        }
        list.sort((x, y) -> Boolean.compare(!looksObd(x), !looksObd(y)));
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) names[i] = (list.get(i).getName() == null ? "?" : list.get(i).getName()) + "\n" + list.get(i).getAddress();
        new AlertDialog.Builder(this).setTitle(L.tr("Выберите ELM327", "Choose ELM327", "ELM327 таңдаңыз")).setItems(names, (d, w) -> {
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
        String[] opts = {
                L.tr("Исправный автомобиль", "Healthy car", "Ақаусыз көлік"),
                L.tr("Термостат не закрывается", "Thermostat stuck open", "Термостат жабылмайды"),
                L.tr("Подсос воздуха", "Vacuum leak", "Ауа сорылуы"),
                L.tr("Богатая смесь", "Rich mixture", "Бай қоспа"),
                L.tr("Термостат открывается поздно (перегрев)", "Thermostat opens late (overheating)", "Термостат кеш ашылады (қызып кету)"),
                L.tr("Горячий воздух на впуске", "Hot intake air", "Кірістегі ыстық ауа")};
        new AlertDialog.Builder(this).setTitle(L.tr("Демо-запись", "Demo log", "Демо-жазба")).setItems(opts, (d, w) -> {
            try {
                File f = new File(MainActivity.logDir(this), "demo_" + w + "_" + new SimpleDateFormat("HHmmss", Locale.US).format(new Date()) + ".csv");
                Simulator.generate(new OutputStreamWriter(new FileOutputStream(f), "UTF-8"), w, System.currentTimeMillis());
                startActivity(new Intent(this, AnalysisActivity.class).putExtra("file", f.getAbsolutePath()));
            } catch (Exception e) { toast(L.tr("Ошибка: ", "Error: ", "Қате: ") + e.getMessage()); }
        }).show();
    }

    private void deleteAll() {
        final File[] files = MainActivity.logDir(this).listFiles();
        int n = files == null ? 0 : files.length;
        if (n == 0) { toast(L.tr("Записей нет", "No logs", "Жазбалар жоқ")); return; }
        new AlertDialog.Builder(this).setTitle(L.tr("Удалить все записи?", "Delete all logs?", "Барлық жазбаларды жою керек пе?"))
                .setMessage(L.trf("Будет удалено файлов: %d. Это нельзя отменить. Копии в «Загрузках» останутся.",
                        "%d files will be deleted. This cannot be undone. Copies in Downloads are kept.",
                        "%d файл жойылады. Мұны болдырмау мүмкін емес. «Жүктеулердегі» көшірмелер қалады.", n))
                .setPositiveButton(L.tr("Удалить", "Delete", "Жою"), (d, w) -> {
                    int k = 0;
                    for (File f : files) if (f.delete()) k++;
                    toast(L.trf("Удалено: %d", "Deleted: %d", "Жойылды: %d", k));
                })
                .setNegativeButton(L.tr("Отмена", "Cancel", "Бас тарту"), null).show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}

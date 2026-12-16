package kz.obdfuel;

import android.Manifest;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends BaseActivity implements ObdLogger.Listener {

    static final String PREFS = "obdfuel";
    private static final int REQ_BT = 1;

    private TextView tvSub, tvStatus, tvDtc, tvCoolHead, tvCoolText, tvAllBtnLabel, tvTip;
    private final TextView[] tTrip = new TextView[1], tDist = new TextView[1], tFuel = new TextView[1];
    private final TextView[] kRpm = new TextView[1], kSpd = new TextView[1], kTrim = new TextView[1], kIat = new TextView[1];
    private GaugeView gauge;
    private LinearLayout coolBanner, allBox;
    private Button btnStart, btnAll;
    private final Map<String, TextView> paramTiles = new LinkedHashMap<>();
    private ObdLogger logger;
    private Runnable afterPermission;
    private long recStart;

    static File logDir(Context c) {
        File d = c.getExternalFilesDir("logs");
        if (d == null) d = new File(c.getFilesDir(), "logs");
        d.mkdirs();
        return d;
    }

    @Override
    protected boolean canRecreate() { return logger == null || !logger.isRunning(); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = scaffold(0);

        tvSub = Ui.header(this, root, "OBD Doctor", "", Ui.gearButton(this));
        updateSubtitle();

        gauge = new GaugeView(this);
        gauge.set(L.tr("расход сейчас", "fuel now", "қазіргі шығын"), "—", L.tr("л/100 км", "L/100 km", "л/100 км"), 0, Ui.ACCENT);
        root.addView(gauge, mt(gauge, dp(16)));

        LinearLayout tiles = Ui.row(this, 10);
        tiles.addView(Ui.tile(this, L.tr("Поездка", "Trip", "Сапар"), "—", L.tr("л/100 км", "L/100 km", "л/100 км"), tTrip), new LinearLayout.LayoutParams(0, -2, 1));
        tiles.addView(Ui.tile(this, L.tr("Пробег", "Distance", "Жүрілген жол"), "—", L.tr("км", "km", "км"), tDist), new LinearLayout.LayoutParams(0, -2, 1));
        tiles.addView(Ui.tile(this, L.tr("Топливо", "Fuel", "Отын"), "—", L.tr("л", "L", "л"), tFuel), new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(tiles, mt(tiles, dp(16)));

        coolBanner = Ui.col(this, 2);
        coolBanner.setPadding(dp(16), dp(14), dp(16), dp(14));
        tvCoolHead = Ui.text(this, L.tr("Охлаждение", "Cooling", "Салқындату"), 15, Ui.TEXT, true);
        tvCoolText = Ui.text(this, L.tr("появится после начала записи", "appears once recording starts", "жазу басталғаннан кейін көрінеді"), 13, Ui.MUTED, false);
        coolBanner.addView(tvCoolHead);
        coolBanner.addView(tvCoolText);
        setCoolLevel(-1);
        root.addView(coolBanner, mt(coolBanner, dp(16)));

        LinearLayout keys = Ui.row(this, 8);
        keys.addView(kv(L.tr("Обороты", "RPM", "Айналым"), kRpm), new LinearLayout.LayoutParams(0, -2, 1));
        keys.addView(kv(L.tr("Скорость", "Speed", "Жылдамдық"), kSpd), new LinearLayout.LayoutParams(0, -2, 1));
        keys.addView(kv(L.tr("Коррекции", "Trims", "Түзетулер"), kTrim), new LinearLayout.LayoutParams(0, -2, 1));
        keys.addView(kv(L.tr("Впуск", "Intake", "Кіріс"), kIat), new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(keys, mt(keys, dp(16)));

        int nParams = 0;
        for (Params.P p : Params.ALL) if (p.pid >= 0 && !p.col.equals("fuel_status")) nParams++;
        btnAll = Ui.pill(this, L.trf("Все параметры (%d)", "All parameters (%d)", "Барлық көрсеткіштер (%d)", nParams), 0, 0xFFC9D3DB, 52);
        btnAll.setOnClickListener(v -> allBox.setVisibility(allBox.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        root.addView(btnAll, mt(btnAll, dp(16)));

        allBox = Ui.col(this, 0);
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        int k = 0;
        for (Params.P p : Params.ALL) {
            if (p.pid < 0 || p.col.equals("fuel_status")) continue;
            TextView t = Ui.text(this, p.label + "\n—", 13, Ui.TEXT, false);
            t.setPadding(dp(12), dp(10), dp(12), dp(10));
            t.setBackground(Ui.round(this, Ui.SURFACE, 12, 0));
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(k / 2), GridLayout.spec(k % 2, 1f));
            lp.width = 0; lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            grid.addView(t, lp);
            paramTiles.put(p.col, t);
            k++;
        }
        allBox.addView(grid);
        allBox.addView(Ui.text(this, L.tr("«нет у ЭБУ» — параметр не поддерживается блоком двигателя T32; это нормально.",
                "\"not supported\" — the T32 engine ECU does not report this parameter; this is normal.",
                "«ЭБУ-да жоқ» — T32 қозғалтқыш блогы бұл көрсеткішті бермейді; бұл қалыпты."), 12, Ui.DIM, false));
        allBox.setVisibility(View.GONE);
        root.addView(allBox, mt(allBox, dp(8)));

        tvDtc = Ui.text(this, "", 14, Ui.MUTED, false);
        root.addView(tvDtc, mt(tvDtc, dp(12)));

        btnStart = Ui.pill(this, "", Ui.ACCENT, Ui.ON_ACCENT, 56);
        btnStart.setTextSize(16);
        btnStart.setOnClickListener(v -> toggle());
        root.addView(btnStart, mt(btnStart, dp(12)));
        styleStart(false);

        tvStatus = Ui.text(this, "", 13, Ui.MUTED, false);
        tvStatus.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(tvStatus, mt(tvStatus, dp(10)));

        tvTip = Ui.text(this, L.tr(
                "Совет: начните запись на холодном двигателе и проедьте 25–40 минут, включая участок 60–80 км/ч.",
                "Tip: start recording on a cold engine and drive 25–40 minutes, including a stretch at 60–80 km/h.",
                "Кеңес: жазуды суық қозғалтқыштан бастап, 25–40 минут жүріңіз, оның ішінде 60–80 км/сағ бөлігі болсын."), 13, Ui.DIM, false);
        tvTip.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(tvTip, mt(tvTip, dp(6)));
    }

    private LinearLayout kv(String label, TextView[] out) {
        LinearLayout l = Ui.col(this, 2);
        l.addView(Ui.text(this, label, 12, Ui.MUTED, false));
        TextView v = Ui.text(this, "—", 16, Ui.TEXT, true);
        l.addView(v);
        out[0] = v;
        return l;
    }

    private void styleStart(boolean recording) {
        if (recording) {
            btnStart.setText(L.tr("Остановить запись", "Stop recording", "Жазуды тоқтату"));
            Ui.restylePill(this, btnStart, Ui.RED, 0xFFFFFFFF, 56);
        } else {
            btnStart.setText(L.tr("Подключиться и начать запись", "Connect and start recording", "Қосылу және жазуды бастау"));
            Ui.restylePill(this, btnStart, Ui.ACCENT, Ui.ON_ACCENT, 56);
        }
    }

    private void setCoolLevel(int level) {
        int sev = level == 3 ? 3 : level == 2 ? 2 : level == 1 ? 0 : 1;
        coolBanner.setBackground(Ui.round(this, Ui.SEV_BG[sev], 16, Ui.SEV_STROKE[sev]));
        tvCoolText.setTextColor(Ui.SEV_TEXT[sev]);
    }

    private void updateSubtitle() {
        String n = Prefs.deviceName(this);
        String a = n == null ? L.tr("адаптер не выбран", "no adapter selected", "адаптер таңдалмаған") : n;
        if (logger != null && logger.isRunning()) {
            long s = (System.currentTimeMillis() - recStart) / 1000;
            a += L.trf(" · идёт запись %d:%02d", " · recording %d:%02d", " · жазылуда %d:%02d", s / 60, s % 60);
        }
        tvSub.setText(a);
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
        if (code == REQ_BT && res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED && afterPermission != null) {
            Runnable r = afterPermission; afterPermission = null;
            withBtPermission(r);
        } else if (code == REQ_BT) {
            toast(L.tr("Без разрешения «Устройства поблизости» подключиться к адаптеру нельзя",
                    "The \"Nearby devices\" permission is needed to connect to the adapter",
                    "Адаптерге қосылу үшін «Жақын құрылғылар» рұқсаты қажет"));
        }
    }

    private void toggle() {
        if (logger != null && logger.isRunning()) {
            logger.stop();
            btnStart.setEnabled(false);
            tvStatus.setText(L.tr("Остановка…", "Stopping…", "Тоқтатылуда…"));
            return;
        }
        withBtPermission(() -> {
            String addr = Prefs.deviceAddr(this);
            if (addr == null) {
                toast(L.tr("Выберите адаптер ELM327 в настройках", "Choose the ELM327 adapter in Settings", "Баптауларда ELM327 адаптерін таңдаңыз"));
                startActivity(new Intent(this, SettingsActivity.class));
                return;
            }
            BluetoothDevice dev = bt().getRemoteDevice(addr);
            logger = new ObdLogger(dev, logDir(this), Prefs.calib(this), Prefs.fullPoll(this), this);
            recStart = System.currentTimeMillis();
            logger.start();
            styleStart(true);
            tvDtc.setText("");
            tvTip.setVisibility(View.GONE);
            if (Prefs.keepScreen(this)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        });
    }

    // ---------------- Listener (worker thread) ----------------

    @Override public void onStatus(String s) { runOnUiThread(() -> { tvStatus.setText(s); updateSubtitle(); }); }

    @Override public void onDtc(String stored, String pending) {
        runOnUiThread(() -> {
            if (stored.isEmpty() && pending.isEmpty()) {
                tvDtc.setTextColor(Ui.SEV_TEXT[0]);
                tvDtc.setText(L.tr("✓ Ошибок двигателя нет", "✓ No engine fault codes", "✓ Қозғалтқыш қателері жоқ"));
            } else {
                tvDtc.setTextColor(Ui.SEV_TEXT[3]);
                tvDtc.setText(L.tr("Коды ошибок — сохранённые: ", "Fault codes — stored: ", "Қате кодтары — сақталған: ")
                        + (stored.isEmpty() ? "—" : stored) + L.tr("; ожидающие: ", "; pending: ", "; күтудегі: ") + (pending.isEmpty() ? "—" : pending));
            }
        });
    }

    @Override public void onValues(double[] v, int rows, double km, double l, String cooling, String coolHead, int coolLevel) {
        runOnUiThread(() -> {
            double lph = v[LogWriter.idx("fuel_lph")], spd = v[LogWriter.idx("speed")];
            if (!Double.isNaN(lph) && spd > 5) {
                double l100 = lph / spd * 100;
                gauge.set(L.tr("расход сейчас", "fuel now", "қазіргі шығын"), String.format(Locale.US, "%.1f", l100),
                        L.trf("л/100 км · %.1f л/ч", "L/100 km · %.1f L/h", "л/100 км · %.1f л/сағ", lph), (float) (l100 / 25.0),
                        l100 > 20 ? Ui.AMBER : Ui.ACCENT);
            } else if (!Double.isNaN(lph)) {
                gauge.set(L.tr("на месте", "standing", "тұрғанда"), String.format(Locale.US, "%.1f", lph),
                        L.tr("л/ч", "L/h", "л/сағ"), (float) (lph / 5.0), Ui.BLUE);
            }
            tTrip[0].setText(km > 0.5 ? String.format(Locale.US, "%.1f", l / km * 100) : "—");
            tDist[0].setText(String.format(Locale.US, "%.1f", km));
            tFuel[0].setText(String.format(Locale.US, "%.2f", l));
            kRpm[0].setText(fmt(v, "rpm", "%.0f"));
            kSpd[0].setText(fmt(v, "speed", "%.0f"));
            double st = v[LogWriter.idx("stft")], lt = v[LogWriter.idx("ltft")];
            kTrim[0].setText(Double.isNaN(st) && Double.isNaN(lt) ? "—" : String.format(Locale.US, "%+.0f %%", (Double.isNaN(st) ? 0 : st) + (Double.isNaN(lt) ? 0 : lt)));
            kIat[0].setText(fmt(v, "iat", "%.0f °C"));
            tvCoolHead.setText(coolHead);
            tvCoolText.setText(cooling);
            setCoolLevel(coolLevel);
            if (allBox.getVisibility() == View.VISIBLE) {
                for (Map.Entry<String, TextView> e : paramTiles.entrySet()) {
                    Params.P p = Params.byCol(e.getKey());
                    double x = v[LogWriter.idx(e.getKey())];
                    String val = Double.isNaN(x) ? (rows > 60 ? L.tr("нет у ЭБУ", "not supported", "ЭБУ-да жоқ") : "—")
                            : String.format(Locale.US, p.fmt, x) + (p.unit.isEmpty() ? "" : " " + p.unit);
                    e.getValue().setText(p.label + "\n" + val);
                    e.getValue().setAlpha(Double.isNaN(x) && rows > 60 ? 0.45f : 1f);
                }
            }
            updateSubtitle();
        });
    }

    @Override public void onStopped(String reason, File file) {
        runOnUiThread(() -> {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            btnStart.setEnabled(true);
            styleStart(false);
            tvStatus.setText(reason + (file != null ? "\n" + file.getName() : ""));
            updateSubtitle();
            if (file != null && file.length() > 0) {
                new AlertDialog.Builder(this).setTitle(L.tr("Запись завершена", "Recording finished", "Жазу аяқталды"))
                        .setMessage(reason + L.tr("\n\nОткрыть анализ этой записи?", "\n\nOpen the analysis of this log?", "\n\nОсы жазбаның талдауын ашу керек пе?"))
                        .setPositiveButton(L.tr("Анализ", "Analyse", "Талдау"), (d, w) -> startActivity(new Intent(this, AnalysisActivity.class).putExtra("file", file.getAbsolutePath())))
                        .setNegativeButton(L.tr("Позже", "Later", "Кейін"), null).show();
            }
        });
    }

    private static String fmt(double[] v, String col, String f) {
        double x = v[LogWriter.idx(col)];
        return Double.isNaN(x) ? "—" : String.format(Locale.US, f, x);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    @Override
    protected void onResume() {
        super.onResume();
        if (tvSub != null) updateSubtitle();
    }

    @Override
    public void onBackPressed() {
        if (logger != null && logger.isRunning()) {
            new AlertDialog.Builder(this).setTitle(L.tr("Идёт запись", "Recording in progress", "Жазу жүріп жатыр"))
                    .setMessage(L.tr("Выход остановит запись. Остановить и выйти?", "Leaving will stop recording. Stop and exit?", "Шықсаңыз, жазу тоқтайды. Тоқтатып, шығу керек пе?"))
                    .setPositiveButton(L.tr("Остановить", "Stop", "Тоқтату"), (d, w) -> { logger.stop(); finish(); })
                    .setNegativeButton(L.tr("Продолжить запись", "Keep recording", "Жазуды жалғастыру"), null).show();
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

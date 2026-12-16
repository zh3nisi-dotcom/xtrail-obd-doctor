package kz.obdfuel;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** Dark theme, language and common scaffolding for all screens. */
public abstract class BaseActivity extends Activity {
    private String builtLang;

    protected int dp(float v) { return Ui.dp(this, v); }

    @Override
    protected void onCreate(Bundle b) {
        applyLang();
        super.onCreate(b);
        builtLang = L.lang;
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        getWindow().getDecorView().setBackgroundColor(Ui.BG);
    }

    protected void applyLang() {
        L.lang = Prefs.lang(this);
        Params.relabel();
    }

    /** Screens may refuse to rebuild (e.g. while recording). */
    protected boolean canRecreate() { return true; }

    @Override
    protected void onResume() {
        super.onResume();
        applyLang();
        if (builtLang != null && !builtLang.equals(L.lang) && canRecreate()) recreate();
    }

    /** Scrolling content column + optional bottom navigation. Returns the content column. */
    protected LinearLayout scaffold(int navIndex) {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(Ui.BG);
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout content = Ui.col(this, 0);
        content.setPadding(dp(20), dp(20), dp(20), dp(24));
        sv.addView(content);
        outer.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        if (navIndex >= 0) outer.addView(Ui.bottomNav(this, navIndex), new LinearLayout.LayoutParams(-1, -2));
        setContentView(outer);
        return content;
    }

    protected static LinearLayout.LayoutParams mt(View v, int topPx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = topPx;
        return lp;
    }
}

package kz.obdfuel;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import java.util.Locale;

/** Time-series chart with several lines, reference lines, an optional normal band and a legend. */
public class ChartView extends View {
    private final Analyzer.Series s;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), grid = new Paint(), text = new Paint(Paint.ANTI_ALIAS_FLAG),
            ref = new Paint(Paint.ANTI_ALIAS_FLAG), band = new Paint();
    private final float dp;

    public ChartView(Context c, Analyzer.Series s) {
        super(c);
        this.s = s;
        dp = c.getResources().getDisplayMetrics().density;
        line.setStrokeWidth(1.6f * dp); line.setStyle(Paint.Style.STROKE); line.setStrokeJoin(Paint.Join.ROUND);
        grid.setColor(0x26FFFFFF); grid.setStrokeWidth(1);
        text.setColor(Ui.MUTED); text.setTextSize(11 * dp);
        ref.setColor(0xAAE5484D); ref.setStrokeWidth(1.1f * dp); ref.setStyle(Paint.Style.STROKE);
        ref.setPathEffect(new DashPathEffect(new float[]{6 * dp, 4 * dp}, 0));
        band.setColor(0x223CCFAE);
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), (int) ((s.lines.size() > 1 ? 172 : 155) * dp));
    }

    @Override
    protected void onDraw(Canvas cv) {
        int W = getWidth(), H = getHeight();
        boolean legend = s.lines.size() > 1;
        float left = 40 * dp, right = W - 8 * dp, top = (legend ? 38 : 22) * dp, bottom = H - 18 * dp;
        Paint title = new Paint(text); title.setColor(Ui.TEXT); title.setFakeBoldText(true); title.setTextSize(13 * dp);
        cv.drawText(s.title + (s.unit.isEmpty() ? "" : ", " + s.unit), left, 15 * dp, title);
        if (legend) {
            float x = left;
            for (Analyzer.Line l : s.lines) {
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); p.setColor(Ui.forDark(l.color));
                cv.drawRect(x, 23 * dp, x + 12 * dp, 29 * dp, p);
                cv.drawText(l.name, x + 15 * dp, 30 * dp, text);
                x += 15 * dp + text.measureText(l.name) + 12 * dp;
            }
        }

        double xmin = Double.POSITIVE_INFINITY, xmax = Double.NEGATIVE_INFINITY, ymin = Double.POSITIVE_INFINITY, ymax = Double.NEGATIVE_INFINITY;
        for (Analyzer.Line l : s.lines)
            for (int i = 0; i < s.x.length; i++) {
                if (Double.isNaN(l.y[i])) continue;
                xmin = Math.min(xmin, s.x[i]); xmax = Math.max(xmax, s.x[i]);
                ymin = Math.min(ymin, l.y[i]); ymax = Math.max(ymax, l.y[i]);
            }
        if (xmin == Double.POSITIVE_INFINITY) { cv.drawText(L.tr("нет данных", "no data", "дерек жоқ"), left, H / 2f, text); return; }
        double dmin = ymin, dmax = ymax;
        for (double r : s.refs) if (r >= dmin - (dmax - dmin) * 0.5 - 5 && r <= dmax + (dmax - dmin) * 0.5 + 5) { ymin = Math.min(ymin, r); ymax = Math.max(ymax, r); }
        if (ymax - ymin < 1e-6) { ymax += 1; ymin -= 1; }
        double pad = (ymax - ymin) * 0.08; ymax += pad; ymin -= pad;
        if (xmax - xmin < 1e-6) xmax = xmin + 1;

        if (s.band != null) {
            float y1 = (float) (bottom - (Math.min(s.band[1], ymax) - ymin) / (ymax - ymin) * (bottom - top));
            float y2 = (float) (bottom - (Math.max(s.band[0], ymin) - ymin) / (ymax - ymin) * (bottom - top));
            if (y2 > y1) cv.drawRect(left, y1, right, y2, band);
        }
        for (int k = 0; k <= 4; k++) {
            float y = top + (bottom - top) * k / 4f;
            cv.drawLine(left, y, right, y, grid);
            cv.drawText(fmt(ymax - (ymax - ymin) * k / 4.0), 2 * dp, y + 4 * dp, text);
        }
        cv.drawText(L.trf("%.0f мин", "%.0f min", "%.0f мин", xmin), left, H - 3 * dp, text);
        String xr = L.trf("%.0f мин", "%.0f min", "%.0f мин", xmax);
        cv.drawText(xr, right - text.measureText(xr), H - 3 * dp, text);

        for (double r : s.refs) {
            if (r < ymin || r > ymax) continue;
            float y = (float) (bottom - (r - ymin) / (ymax - ymin) * (bottom - top));
            Path rp = new Path(); rp.moveTo(left, y); rp.lineTo(right, y); cv.drawPath(rp, ref);
        }

        int n = s.x.length;
        for (Analyzer.Line l : s.lines) {
            line.setColor(Ui.forDark(l.color));
            Path p = new Path(); boolean started = false; double lastX = Double.NaN; float lastPx = -1e9f;
            for (int i = 0; i < n; i++) {
                double yv = l.y[i];
                if (Double.isNaN(yv)) continue;              // missing sample: connect across short gaps
                if (started && s.x[i] - lastX > 0.5) started = false; // break line on gaps > 30 s
                float x = (float) (left + (s.x[i] - xmin) / (xmax - xmin) * (right - left));
                float y = (float) (bottom - (yv - ymin) / (ymax - ymin) * (bottom - top));
                if (started && x - lastPx < 0.6f) continue;   // ≤ ~2 points per pixel column
                if (!started) { p.moveTo(x, y); started = true; } else p.lineTo(x, y);
                lastPx = x;
                lastX = s.x[i];
            }
            cv.drawPath(p, line);
        }
    }

    private static String fmt(double v) {
        return Math.abs(v) >= 100 ? String.format(Locale.US, "%.0f", v) : Math.abs(v) >= 10 ? String.format(Locale.US, "%.1f", v) : String.format(Locale.US, "%.2f", v);
    }
}

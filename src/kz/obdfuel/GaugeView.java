package kz.obdfuel;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** 270° ring gauge with a big centre value (variant A). */
public class GaugeView extends View {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), arc = new Paint(Paint.ANTI_ALIAS_FLAG),
            big = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private String caption = "", value = "—", sub = "";
    private float fraction = 0;
    private int color = Ui.ACCENT;

    public GaugeView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        for (Paint p : new Paint[]{track, arc}) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(14 * dp); p.setStrokeCap(Paint.Cap.ROUND); }
        track.setColor(0xFF1F272F);
        big.setColor(Ui.TEXT); big.setTextAlign(Paint.Align.CENTER); big.setTextSize(56 * dp);
        big.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        small.setColor(Ui.MUTED); small.setTextAlign(Paint.Align.CENTER); small.setTextSize(14 * dp);
        setContentDescription("gauge");
    }

    public void set(String caption, String value, String sub, float fraction, int color) {
        this.caption = caption; this.value = value; this.sub = sub;
        this.fraction = Math.max(0, Math.min(1, fraction)); this.color = color;
        setContentDescription(caption + " " + value + " " + sub);
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        int s = (int) (220 * dp);
        setMeasuredDimension(MeasureSpec.getSize(w), s);
    }

    @Override
    protected void onDraw(Canvas cv) {
        float size = 220 * dp, cx = getWidth() / 2f, cy = size / 2f, r = 94 * dp;
        RectF box = new RectF(cx - r, cy - r, cx + r, cy + r);
        cv.drawArc(box, 135, 270, false, track);
        if (fraction > 0.005f) { arc.setColor(color); cv.drawArc(box, 135, 270 * fraction, false, arc); }
        cv.drawText(caption, cx, cy - 38 * dp, small);
        cv.drawText(value, cx, cy + 18 * dp, big);
        cv.drawText(sub, cx, cy + 46 * dp, small);
    }
}

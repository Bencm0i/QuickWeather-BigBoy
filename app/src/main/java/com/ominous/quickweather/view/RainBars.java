package com.ominous.quickweather.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import com.ominous.quickweather.R;

public final class RainBars extends View {
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private double[] values = new double[4];

    public RainBars(Context context, AttributeSet attrs) {
        super(context, attrs);
        bar.setColor(0xFF3484DE);
        label.setColor(context.getResources().getColor(R.color.text_primary_emphasis));
        label.setTextAlign(Paint.Align.CENTER);
        label.setTextSize(12 * context.getResources().getDisplayMetrics().scaledDensity);
    }

    // millimetres per quarter hour
    public void setValues(double[] mm) {
        values = mm;
        setContentDescription("Pluie dans l’heure");
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float slot = getWidth() / 4f;
        float bottom = getHeight() - label.getTextSize() * 1.5f;
        for (int i = 0; i < values.length; i++) {
            // 3 mm in a quarter hour fills the bar
            float share = (float) Math.min(1, values[i] / 3);
            float height = values[i] > 0 ? Math.max(0.12f, share) * bottom : 2;
            canvas.drawRect(slot * i + slot * 0.2f, bottom - height,
                    slot * (i + 1) - slot * 0.2f, bottom, bar);
            canvas.drawText("+" + (i + 1) * 15 + " min", slot * (i + 0.5f),
                    getHeight() - label.getTextSize() * 0.3f, label);
        }
    }
}

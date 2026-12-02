package org.nearbyatlas;

import android.app.Activity;
import android.graphics.*;
import android.view.View;

/** Draws the rotating compass card and, when selected, the bearing to the saved pin. */
final class CompassDial extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path needle = new Path();
    private final int face, ink, accent;
    private static final String[] CARDINALS = {"N", "E", "S", "W"};
    private double heading = Double.NaN, direction = Double.NaN;

    CompassDial(Activity context) {
        super(context);
        boolean dark = GlassPanel.dark(context);
        face = dark ? 0xff293127 : 0xfff3e7cd;
        ink = dark ? 0xffeae4cc : 0xff3c3528;
        accent = dark ? 0xffffac69 : 0xff923a1c;
        paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        paint.setTextAlign(Paint.Align.CENTER);
        needle.moveTo(0, -68);
        needle.lineTo(22, -15);
        needle.lineTo(9, -21);
        needle.lineTo(9, 43);
        needle.lineTo(-9, 43);
        needle.lineTo(-9, -21);
        needle.lineTo(-22, -15);
        needle.close();
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void point(double heading, double direction) {
        this.heading = heading;
        this.direction = direction;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float scale = Math.min(getWidth(), getHeight()) / 212f;
        canvas.save();
        canvas.translate(getWidth()/2f, getHeight()/2f);
        canvas.scale(scale, scale);
        paint.setColor(ink);
        canvas.drawCircle(0, 0, 100, paint);
        paint.setColor(face);
        canvas.drawCircle(0, 0, 97, paint);
        if (Double.isFinite(heading)) {
            // Rotate the compass rose against the fixed indicator to show phone orientation.
            canvas.save();
            canvas.rotate((float)-heading);
            for (int i = 0; i < 72; i++) {
                paint.setColor(ink);
                paint.setStrokeWidth(i % 6 == 0 ? 2 : 1);
                canvas.drawLine(0, -95, 0, i % 6 == 0 ? -86 : -91, paint);
                canvas.rotate(5);
            }
            paint.setTextSize(15);
            for (int i = 0; i < 4; i++) {
                canvas.save();
                canvas.translate(0, -77);
                canvas.rotate((float)heading - 90*i);
                paint.setColor(i == 0 ? accent : ink);
                canvas.drawText(CARDINALS[i], 0, 5, paint);
                canvas.restore();
                canvas.rotate(90);
            }
            canvas.restore();
            if (Double.isFinite(direction)) {
                canvas.save();
                canvas.rotate((float)(direction - heading));
                paint.setColor(accent);
                canvas.drawPath(needle, paint);
                paint.setColor(ink);
                canvas.drawCircle(0, 0, 5, paint);
                canvas.restore();
            }
        }
        paint.setColor(accent);
        canvas.drawRect(-2, -104, 2, -96, paint);
        canvas.restore();
    }
}

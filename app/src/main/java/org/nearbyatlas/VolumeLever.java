package org.nearbyatlas;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

/** Draws the recessed three-position volume-key lever used for push-to-talk. */
final class VolumeLever extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path nut = new Path();
    private final boolean dark;
    private int position;

    VolumeLever(Context context) {
        super(context);
        dark = (context.getResources().getConfiguration().uiMode & 0x30) == 0x20;
    }

    void setPosition(int position) {
        this.position = position;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getHeight() == 0) return;
        // Draw against a fixed 96-unit face so the lever proportions stay consistent at any size.
        float scale = getHeight() / 96f;
        float width = getWidth() / scale;
        float center = width / 2;
        canvas.save();
        canvas.scale(scale, scale);
        paint.setColor(dark ? 0xff171b16 : 0xff958d73);
        canvas.drawRoundRect(0, 1, width, 95, 6, 6, paint);
        paint.setColor(dark ? 0xff515746 : 0xfffff8e7);
        canvas.drawRoundRect(2, 3, width - 2, 93, 5, 5, paint);
        paint.setColor(dark ? 0xff292e24 : 0xffece6d0);
        canvas.drawRoundRect(3, 4, width - 3, 92, 4, 4, paint);
        for (int i = -1; i <= 1; i++) {
            paint.setColor(dark ? (i == position ? 0xffdcd6ad : 0xff646b58)
                    : (i == position ? 0xff664726 : 0xff85745e));
            float x = center + i * width / 3;
            paint.setStrokeWidth(1);
            canvas.drawLine(center + i * 25, 45, x, 57, paint);
            canvas.drawLine(x, 57, x, 66, paint);
        }
        paint.setColor(0xff121510);
        canvas.drawCircle(center, 32, 13, paint);
        nut.reset();
        for (int i = 0; i < 6; i++) {
            double angle = i * Math.PI / 3;
            float x = center + (float) Math.cos(angle) * 11;
            float y = 31 + (float) Math.sin(angle) * 11;
            if (i == 0) nut.moveTo(x, y); else nut.lineTo(x, y);
        }
        nut.close();
        paint.setShader(new LinearGradient(0, 20, 0, 43, 0xffd0cfc2, 0xff565951, Shader.TileMode.CLAMP));
        canvas.drawPath(nut, paint);
        paint.setShader(null);
        paint.setColor(0xff20231e);
        canvas.drawCircle(center, 31, 7, paint);
        canvas.rotate(position * 47, center, 31);
        paint.setShader(new LinearGradient(center - 5, 0, center + 5, 0,
                new int[]{0xff484c46, 0xffd8dacf, 0xff71756c}, null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(center - 5, 7, center + 5, 34, 3, 3, paint);
        canvas.drawOval(center - 7, 5, center + 7, 15, paint);
        paint.setShader(null);
        canvas.restore();
    }
}

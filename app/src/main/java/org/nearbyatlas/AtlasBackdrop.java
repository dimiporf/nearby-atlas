package org.nearbyatlas;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** Draws the reusable topographic field texture behind ATLAS screens and panels. */
final class AtlasBackdrop extends Drawable {
    private final boolean dark;
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path contour = new Path();

    AtlasBackdrop(boolean dark, float density) {
        this.dark = dark;
        this.density = density;
    }

    @Override public void draw(Canvas canvas) {
        var bounds = getBounds();
        float width = bounds.width(), height = bounds.height();
        if (width == 0 || height == 0) return;
        canvas.save();
        canvas.translate(bounds.left, bounds.top);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0, 0, width, height,
                dark ? 0xff253329 : 0xfff1f1e6, dark ? 0xff151b17 : 0xffd9e3d1, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, width, height, paint);
        paint.setShader(null);
        paint.setStrokeWidth(density);
        // A low contrast grid and repeated contour lines suggest a map without competing with controls.
        paint.setColor(dark ? 0x227d9470 : 0x214b6a4b);
        float grid = 30 * density;
        for (float x = width % grid / 2; x < width; x += grid) canvas.drawLine(x, 0, x, height, paint);
        for (float y = height % grid / 2; y < height; y += grid) canvas.drawLine(0, y, width, y, paint);
        paint.setStyle(Paint.Style.STROKE);
        float step = 15 * density;
        for (int i = 0; i < 11; i++) {
            float offset = i * step;
            paint.setColor(dark ? 0x387c986e : 0x34557254);
            contour.reset();
            contour.moveTo(-step, height * .78f + offset);
            contour.cubicTo(width * .22f, height * .58f + offset, width * .52f,
                    height * .96f + offset, width + step, height * .62f + offset);
            canvas.drawPath(contour, paint);
            contour.reset();
            contour.moveTo(width * .63f + offset, -step);
            contour.cubicTo(width * .58f + offset, height * .16f, width * .89f + offset,
                    height * .13f, width + step + offset, height * .34f);
            canvas.drawPath(contour, paint);
        }
        canvas.restore();
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter colorFilter) {}
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}

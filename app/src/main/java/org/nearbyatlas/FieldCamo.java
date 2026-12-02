package org.nearbyatlas;

import android.app.Activity;
import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Repeatable pixel clusters drawn in dp so their scale stays stable across screens. */
final class FieldCamo extends Drawable {
    private static final String[][] CLUSTERS = {
            {"110000", "111100", "011111", "000110"},
            {"00110", "11111", "11100"},
            {"1100", "1110", "0111", "0011", "0010"}
    };
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final BitmapShader pattern;
    private final float radius;
    private final int stroke;
    private final float referenceSize;
    private final Matrix transform = new Matrix();

    FieldCamo(Activity activity, boolean panel, int radiusDp) {
        boolean dark = GlassPanel.dark(activity);
        radius = AtlasLayout.dp(activity, radiusDp);
        stroke = dark ? 0xff757e64 : 0xffad9a79;
        referenceSize = Math.max(1, AtlasLayout.dp(activity, 360));
        int cell = Math.max(1, AtlasLayout.dp(activity, 9));
        Bitmap tile = Bitmap.createBitmap(32 * cell, 24 * cell, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(tile);
        canvas.drawColor(dark ? (panel ? 0xff30372c : 0xff1d221c)
                : (panel ? 0xfff7efdf : 0xffede0c9));
        Paint bitmapPaint = new Paint();
        int[] shades = dark ? new int[]{0xffa0ab7c, 0xff000000, 0xff899271}
                : new int[]{0xffba976b, 0xffd0ad82, 0xfffff8e9};
        // A fixed seed keeps the camouflage texture stable whenever a panel is recreated.
        java.util.Random layout = new java.util.Random(481);
        for (int n = 0; n < 17; n++) {
            bitmapPaint.setColor(shades[n % shades.length]);
            bitmapPaint.setAlpha(panel ? 13 : 43);
            int x = layout.nextInt(32);
            int y = layout.nextInt(24);
            String[] cluster = CLUSTERS[n % CLUSTERS.length];
            for (int row = 0; row < cluster.length; row++) {
                for (int col = 0; col < cluster[row].length(); col++) {
                    if (cluster[row].charAt(col) != '1') continue;
                    int left = (x + col) % 32 * cell;
                    int top = (y + row) % 24 * cell;
                    canvas.drawRect(left, top, left + cell, top + cell, bitmapPaint);
                }
            }
        }
        pattern = new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
    }

    @Override protected void onBoundsChange(Rect bounds) {
        float factor = Math.max(.75f, Math.min(1.65f, bounds.width() / referenceSize));
        transform.setScale(factor, factor);
        transform.postTranslate(bounds.left, bounds.top);
        pattern.setLocalMatrix(transform);
    }

    @Override public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(pattern);
        canvas.drawRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom, radius, radius, paint);
        paint.setShader(null);
        if (radius > 0) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1);
            paint.setColor(stroke);
            canvas.drawRoundRect(bounds.left + .5f, bounds.top + .5f, bounds.right - .5f,
                    bounds.bottom - .5f, radius, radius, paint);
        }
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}

package com.elohim777.player;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/** Cover drawn for a song. Same twin suns, shifted a little so each title is its own. */
public final class AlbumArt {
    private AlbumArt() {}

    public static Bitmap make(String title, String artist) {
        int size = 512;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        int h = ((title == null ? "" : title) + "|" + (artist == null ? "" : artist)).hashCode();
        c.drawColor(0xFF070B14);

        float cx = size / 2f;
        float cy = size / 2f;
        float shift = (Math.abs(h % 21) - 10) * (size / 180f);
        float lift = (Math.abs((h >> 6) % 15) - 7) * (size / 220f);
        float r = size * 0.20f;
        float x1 = cx - r * 0.72f + shift;
        float x2 = cx + r * 0.72f + shift * 0.4f;
        float y = cy + lift;

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(x1, y, r * 2.4f,
                new int[]{0xEEE8A33D, 0x55E8A33D, 0x00070B14},
                new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(x1, y, r * 2.4f, p);
        p.setShader(new RadialGradient(x2, y, r * 2.4f,
                new int[]{0xEE7DD3E0, 0x557DD3E0, 0x00070B14},
                new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(x2, y, r * 2.4f, p);

        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(size * 0.014f);
        p.setColor(0xFFE8A33D);
        c.drawCircle(x1, y, r, p);
        p.setColor(0xFF7DD3E0);
        c.drawCircle(x2, y, r, p);

        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFF6DE);
        c.drawCircle(x1, y, r * 0.20f, p);
        p.setColor(0xFFF3FBFF);
        c.drawCircle(x2, y, r * 0.20f, p);

        p.setStyle(Paint.Style.STROKE);
        p.setColor(0x66E8A33D);
        p.setStrokeWidth(size * 0.006f);
        c.drawCircle(cx, cy, size * 0.44f, p);
        for (int i = 0; i < 12; i++) {
            double a = Math.toRadians(i * 30 - 90);
            float inner = size * 0.44f - (i % 3 == 0 ? size * 0.045f : size * 0.025f);
            float outer = size * 0.44f - size * 0.008f;
            p.setStrokeWidth(i % 3 == 0 ? size * 0.012f : size * 0.006f);
            p.setColor(i % 3 == 0 ? 0xCCE8A33D : 0x88E8E2D4);
            c.drawLine(
                    cx + (float) Math.cos(a) * inner, cy + (float) Math.sin(a) * inner,
                    cx + (float) Math.cos(a) * outer, cy + (float) Math.sin(a) * outer, p);
        }
        return bmp;
    }
}

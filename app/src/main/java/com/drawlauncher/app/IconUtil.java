package com.drawlauncher.app;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;

/** Ginagawang bilog ang lahat ng icon para pare-pareho ang itsura. */
final class IconUtil {
    private IconUtil() {}

    static Bitmap round(Drawable d, int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        float r = size / 2f;

        if (d instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable a = (AdaptiveIconDrawable) d;
            // Ang mga layer ng adaptive icon ay 108dp; 72dp lang ang nakikita (1/6 bawat gilid).
            Bitmap full = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas fc = new Canvas(full);
            int pad = size / 4;
            Drawable bg = a.getBackground();
            Drawable fg = a.getForeground();
            if (bg != null) {
                bg.setBounds(-pad, -pad, size + pad, size + pad);
                bg.draw(fc);
            } else {
                fc.drawColor(0xFFFFFFFF);
            }
            if (fg != null) {
                fg.setBounds(-pad, -pad, size + pad, size + pad);
                fg.draw(fc);
            }
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            p.setShader(new BitmapShader(full, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            canvas.drawCircle(r, r, r, p);
            full.recycle();
        } else {
            // Lumang icon: ilagay sa loob ng madilim na bilog.
            Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
            bg.setColor(0xFF2A2B2E);
            canvas.drawCircle(r, r, r, bg);
            int inset = Math.round(size * 0.16f);
            d.setBounds(inset, inset, size - inset, size - inset);
            d.draw(canvas);
        }
        return out;
    }
}

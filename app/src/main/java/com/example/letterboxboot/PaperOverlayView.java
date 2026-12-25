package com.example.letterboxboot;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/**
 * 全屏平铺纸张纹理覆盖层，不拦截触摸。
 * 纹理是「暖米纸色」半透明层（纸浆/纤维/颗粒由 alpha 控制），
 * 在浅色页面上呈米黄纸感与细细纤维，在深色界面上呈轻薄纸雾，不会像冷灰那样冲淡暖色。
 * 强度 0-100 控制纹理不透明度。
 */
public class PaperOverlayView extends View {
    private final Paint texPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Bitmap bitmap;
    private String curStyle = null;
    private int intensity = 42;

    public PaperOverlayView(Context context) {
        super(context);
        setWillNotDraw(false);
    }

    /** 切换纹理样式（幂等缓存，避免重复解码）。 */
    public void setStyle(String style) {
        if (style == null) style = "fine";
        if (style.equals(curStyle) && bitmap != null) return;
        int resId;
        switch (style) {
            case "fiber": resId = R.drawable.paper_fiber; break;
            case "grain": resId = R.drawable.paper_grain; break;
            default:      style = "fine"; resId = R.drawable.paper_fine; break;
        }
        Bitmap b = BitmapFactory.decodeResource(getResources(), resId);
        if (b == null) return;
        Bitmap old = bitmap;
        bitmap = b;
        curStyle = style;
        texPaint.setShader(new BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        if (old != null && old != b) old.recycle();
        applyAlpha();
        invalidate();
    }

    /** 设置纸纹强度/不透明度 0-100。 */
    public void setIntensity(int v) {
        intensity = Math.max(0, Math.min(100, v));
        applyAlpha();
        invalidate();
    }

    private void applyAlpha() {
        texPaint.setAlpha(Math.round(intensity * 2.55f));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (texPaint.getShader() == null || intensity <= 0) return;
        canvas.drawRect(0, 0, getWidth(), getHeight(), texPaint);
    }
}

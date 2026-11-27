package com.bilibilixms.stickermanager;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

final class StickerStack extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path contour = new Path();
    private final int shadow;
    private final int accent;

    StickerStack(Context context) {
        super(context);
        shadow = context.getColor(R.color.ui_stack_shadow);
        accent = context.getColor(Ui.PRIMARY);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float scale = Math.min(getWidth() / 160f, getHeight() / 120f);
        canvas.save();
        canvas.translate((getWidth() - 160 * scale) / 2, (getHeight() - 120 * scale) / 2);
        canvas.scale(scale, scale);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(shadow);
        canvas.drawOval(32, 99, 135, 112, paint);
        canvas.save();
        canvas.rotate(13, 91, 58);
        paint.setColor(0xFFB8AFFB);
        canvas.drawRoundRect(60, 14, 133, 94, 15, 15, paint);
        canvas.restore();

        canvas.save();
        canvas.rotate(-10, 67, 65);
        contour.reset();
        contour.moveTo(43, 23);
        contour.lineTo(101, 23);
        contour.quadTo(113, 23, 113, 35);
        contour.lineTo(113, 81);
        contour.lineTo(93, 101);
        contour.lineTo(43, 101);
        contour.quadTo(31, 101, 31, 89);
        contour.lineTo(31, 35);
        contour.quadTo(31, 23, 43, 23);
        contour.close();
        paint.setColor(0xFFFFF1C2);
        canvas.drawPath(contour, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2);
        paint.setColor(0xFFD8A844);
        canvas.drawPath(contour, paint);
        paint.setStyle(Paint.Style.FILL);
        contour.reset();
        contour.moveTo(93, 101);
        contour.lineTo(93, 88);
        contour.quadTo(93, 81, 100, 81);
        contour.lineTo(113, 81);
        contour.close();
        paint.setColor(0xFFF4C765);
        canvas.drawPath(contour, paint);

        paint.setColor(0xFF272047);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(4);
        canvas.drawLine(55, 50, 55, 55, paint);
        canvas.drawLine(88, 50, 88, 55, paint);
        canvas.drawArc(60, 53, 83, 74, 20, 140, false, paint);
        canvas.restore();

        paint.setStrokeWidth(2.5f);
        paint.setColor(accent);
        canvas.drawLine(141, 32, 141, 46, paint);
        canvas.drawLine(134, 39, 148, 39, paint);
        canvas.restore();
    }
}

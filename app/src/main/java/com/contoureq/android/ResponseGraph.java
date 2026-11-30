package com.contoureq.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

final class ResponseGraph extends View {
    private static final double[] FREQUENCIES = {20, 50, 100, 200, 500, 1000, 2000, 5000, 10000, 20000};
    private static final String[] LABELS = {"20", "", "100", "", "", "1k", "", "", "10k", "20k"};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path curve = new Path();
    private final Path area = new Path();
    private final Typeface labels = Typeface.create("monospace", Typeface.NORMAL);
    private final DashPathEffect gridDashes;
    private final float density;
    private LinearGradient shading;
    private Profile profile = Profile.FLAT;
    private int selected;

    ResponseGraph(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        gridDashes = new DashPathEffect(new float[] {2 * density, 3 * density}, 0);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    @Override
    protected void onSizeChanged(int width, int height, int lastWidth, int lastHeight) {
        super.onSizeChanged(width, height, lastWidth, lastHeight);
        float top = 13 * density;
        float bottom = Math.max(top + 1, height - 25 * density);
        shading = new LinearGradient(0, top, 0, bottom, 0x32f4f2ef, 0x02f4f2ef, Shader.TileMode.CLAMP);
    }

    void show(Profile next, int band) {
        if (profile.equals(next) && selected == band && getContentDescription() != null) return;
        profile = next;
        selected = band;
        setContentDescription("Target frequency response, 20 hertz to 20 kilohertz. " + profile.name()
                + ". Selected band " + (selected + 1) + " at " + Math.round(profile.bands().get(selected).hz())
                + " hertz.");
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float left = 35 * density;
        float top = 13 * density;
        float right = getWidth() - 17 * density;
        float bottom = getHeight() - 25 * density;
        if (right <= left || bottom <= top) return;
        int limit = 12;
        for (int index = 0; index <= 240; index++) {
            int required = (int) Math.ceil(Math.abs(profile.response(frequency(index / 240.0))) / 6) * 6;
            limit = Math.max(limit, required);
        }
        int gridStep = limit / 6 > 3 ? limit / 2 : 6;

        paint.setTypeface(labels);
        paint.setTextSize(10 * density);
        paint.setStrokeWidth(density);
        for (int db = -limit; db <= limit; db += gridStep) {
            float y = y(db, limit, top, bottom);
            paint.setColor(db == 0 ? 0xff777675 : 0xff474747);
            paint.setPathEffect(db == 0 ? null : gridDashes);
            canvas.drawLine(left, y, right, y, paint);
            paint.setPathEffect(null);
            paint.setColor(MainActivity.MUTED);
            paint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(db > 0 ? "+" + db : Integer.toString(db), left - 6 * density, y + 3 * density, paint);
        }
        for (int index = 0; index < FREQUENCIES.length; index++) {
            float x = x(FREQUENCIES[index], left, right);
            paint.setColor(0xff474747);
            paint.setPathEffect(gridDashes);
            canvas.drawLine(x, top, x, bottom, paint);
            paint.setPathEffect(null);
            paint.setColor(MainActivity.MUTED);
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(LABELS[index], x, bottom + 17 * density, paint);
        }

        curve.reset();
        for (int index = 0; index <= 240; index++) {
            double unit = index / 240.0;
            float x = left + (right - left) * (float) unit;
            float y = y(profile.response(frequency(unit)), limit, top, bottom);
            if (index == 0) curve.moveTo(x, y);
            else curve.lineTo(x, y);
        }
        area.set(curve);
        area.lineTo(right, bottom);
        area.lineTo(left, bottom);
        area.close();
        paint.setShader(shading);
        canvas.drawPath(area, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.15f * density);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(MainActivity.TEXT);
        canvas.drawPath(curve, paint);
        paint.setStyle(Paint.Style.FILL);
        for (int band = 0; band < profile.bands().size(); band++) {
            if (selected != band) drawBand(canvas, band, left, right, limit, top, bottom);
        }
        drawBand(canvas, selected, left, right, limit, top, bottom);
    }

    private void drawBand(Canvas canvas, int index, float left, float right, int limit, float top, float bottom) {
        Band band = profile.bands().get(index);
        float cx = x(band.hz(), left, right);
        float cy = y(profile.response(band.hz()), limit, top, bottom);
        paint.setColor(index == selected ? MainActivity.ACCENT : 0xffa29f9c);
        canvas.drawCircle(cx, cy, (index == selected ? 7 : 4) * density, paint);
        if (index == selected) {
            paint.setColor(0xff171717);
            canvas.drawCircle(cx, cy, 2.7f * density, paint);
        }
    }

    private static double frequency(double unit) { return 20 * Math.pow(1_000, unit); }

    private static float x(double frequency, float left, float right) {
        return left + (right - left) * (float) (Math.log10(frequency / 20) / 3);
    }

    private static float y(double gain, int limit, float top, float bottom) {
        return top + (bottom - top) * (float) ((limit - gain) / (2.0 * limit));
    }
}

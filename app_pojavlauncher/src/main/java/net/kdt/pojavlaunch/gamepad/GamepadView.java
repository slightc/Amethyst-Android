package net.kdt.pojavlaunch.gamepad;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/** A position-based view of the SDL controller, independent of the device key codes. */
public final class GamepadView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private SdlGamepad pad;

    public GamepadView(Context context, AttributeSet attrs) {
        super(context, attrs);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setFakeBoldText(true);
    }

    void show(SdlGamepad value) {
        pad = value;
        invalidate();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int max = Math.round(232 * getResources().getDisplayMetrics().density);
        setMeasuredDimension(width, resolveSize(Math.min(max, width * 202 / 360), heightSpec));
    }

    @Override protected void onDraw(Canvas c) {
        float scale = Math.min(getWidth() / 360f, getHeight() / 202f);
        c.save();
        c.translate((getWidth() - 360 * scale) / 2, 0);
        c.scale(scale, scale);
        paint.setColor(0xff26252b);
        c.drawRoundRect(7, 45, 353, 194, 55, 55, paint);
        for (int i = 0; i < 2; i++) {
            int x = i == 0 ? 69 : 291;
            float value = pad == null ? 0 : pad.axis(4 + i);
            paint.setColor(0xff46444f);
            c.drawRoundRect(x-34, 8, x+34, 33, 9, 9, paint);
            paint.setColor(0xff67e4cb);
            c.drawRoundRect(x-34, 8, x-34+68*value, 33, 9, 9, paint);
            label(c, i == 0 ? "L2" : "R2", x, 21, 13, value > .5f);
            boolean held = down(9+i);
            paint.setColor(held ? 0xff67e4cb : 0xff46444f);
            c.drawRoundRect(x-34, 37, x+34, 60, 9, 9, paint);
            label(c, i == 0 ? "L1" : "R1", x, 49, 13, held);
        }
        button(c, 4, 139, 84, 13, "−");
        button(c, 5, 180, 84, 13, "⌂");
        button(c, 6, 221, 84, 13, "+");
        button(c, 11, 65, 94, 13, "↑");
        button(c, 12, 65, 150, 13, "↓");
        button(c, 13, 37, 122, 13, "←");
        button(c, 14, 93, 122, 13, "→");
        button(c, 0, 295, 154, 15, pad == null ? "↓" : pad.face[0]);
        button(c, 1, 327, 122, 15, pad == null ? "→" : pad.face[1]);
        button(c, 2, 263, 122, 15, pad == null ? "←" : pad.face[2]);
        button(c, 3, 295, 90, 15, pad == null ? "↑" : pad.face[3]);
        for (int i = 0; i < 2; i++) {
            int x = i == 0 ? 145 : 215;
            paint.setColor(0xff15151a);
            c.drawCircle(x, 148, 30, paint);
            float dx = pad == null ? 0 : pad.axis(2*i);
            float dy = pad == null ? 0 : pad.axis(2*i+1);
            button(c, 7+i, x+15*dx, 148+15*dy, 16, i == 0 ? "L3" : "R3");
        }
        c.restore();
    }

    private boolean down(int i) {
        return pad != null && (pad.buttons & (1 << i)) != 0;
    }

    private void button(Canvas c, int i, float x, float y, int r, String text) {
        paint.setColor(down(i) ? 0xff67e4cb : 0xff504958);
        c.drawCircle(x, y, r, paint);
        label(c, text, x, y, text.length() > 1 ? 12 : 15, down(i));
    }

    private void label(Canvas c, String text, float x, float y, int size, boolean active) {
        paint.setColor(active ? 0xff102520 : 0xfffaf8ff);
        paint.setTextSize(size);
        c.drawText(text, x, y - (paint.ascent()+paint.descent())/2, paint);
    }
}

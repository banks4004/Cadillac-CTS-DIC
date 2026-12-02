package io.github.banks4004.ctsdic;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The top of Settings and Warnings: a back arrow that goes straight to the home screen (the
 * car), then the page's title.
 */
final class PageHeader {

    private PageHeader() {
    }

    static LinearLayout make(final Activity a, String title) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        int ink = Palette.of(a).text;
        View back = new Chevron(a, ink);
        int box = AlertOverlay.dp(a, 48);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                home(a);
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(box, box);
        lp.leftMargin = -AlertOverlay.dp(a, 12);     // the arrow lines up with the page's edge
        lp.rightMargin = AlertOverlay.dp(a, 4);
        row.addView(back, lp);

        TextView t = new TextView(a);
        t.setText(title);
        t.setTextColor(ink);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        row.addView(t);
        return row;
    }

    /** Back to the car, closing the pages opened on top of it. */
    static void home(Activity a) {
        Intent i = new Intent(a, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        a.startActivity(i);
        a.finish();
    }

    /** A plain "<", drawn so it is crisp at any size. */
    private static final class Chevron extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Chevron(Context c, int ink) {
            super(c);
            p.setColor(ink);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            setClickable(true);
        }

        @Override
        protected void onDraw(Canvas c) {
            float u = getWidth() / 48f;
            p.setStrokeWidth(3 * u);
            path.reset();
            path.moveTo(28 * u, 13 * u);
            path.lineTo(17 * u, 24 * u);
            path.lineTo(28 * u, 35 * u);
            c.drawPath(path, p);
        }
    }
}

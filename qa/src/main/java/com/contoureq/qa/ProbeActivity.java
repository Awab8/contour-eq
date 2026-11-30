package com.contoureq.qa;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;

public final class ProbeActivity extends Activity {
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        TextView notice = new TextView(this);
        notice.setGravity(Gravity.CENTER);
        notice.setText("Measuring Contour EQ test tones…");
        setContentView(notice);
    }
}

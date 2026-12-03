package dev.lumen.demo;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Display;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class DemoTargetActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Display d = getWindowManager().getDefaultDisplay();
        int id = d != null ? d.getDisplayId() : -1;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#6C8CFF"));

        TextView t = new TextView(this);
        String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        t.setText("Lumen 测试页\n\n当前 displayId = " + id + "\n时间 " + time + "\n\n（点屏幕关闭）");
        t.setTextColor(Color.WHITE);
        t.setTextSize(26);
        t.setGravity(Gravity.CENTER);
        root.addView(t);
        root.setOnClickListener(v -> finish());
        setContentView(root);
    }
}

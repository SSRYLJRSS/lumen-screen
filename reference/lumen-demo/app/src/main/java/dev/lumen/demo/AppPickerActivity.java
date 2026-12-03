package dev.lumen.demo;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class AppPickerActivity extends Activity {
    private int extId = -1;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView status;
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        extId = getIntent().getIntExtra("EXT_ID", -1);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (14 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(Color.WHITE);

        TextView title = new TextView(this);
        title.setText("选择要投到外接屏 (displayId=" + extId + ") 的应用：");
        title.setTextColor(Color.parseColor("#0B0C0E"));
        title.setTextSize(16);
        root.addView(title);

        status = new TextView(this);
        status.setTextColor(Color.parseColor("#333333"));
        status.setTextSize(12);
        status.setPadding(0, pad / 2, 0, pad / 2);
        root.addView(status);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView sc = new ScrollView(this);
        sc.addView(list);
        root.addView(sc, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        loadApps();
    }

    private void loadApps() {
        status.setText("读取已安装应用…");
        new Thread(() -> {
            Intent main = new Intent(Intent.ACTION_MAIN, null);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> ris = getPackageManager().queryIntentActivities(main, 0);
            final List<ResolveInfo> sorted = new ArrayList<>(ris);
            Collections.sort(sorted, new Comparator<ResolveInfo>() {
                @Override
                public int compare(ResolveInfo a, ResolveInfo b) {
                    return a.loadLabel(getPackageManager()).toString()
                            .compareToIgnoreCase(b.loadLabel(getPackageManager()).toString());
                }
            });
            ui.post(() -> {
                status.setText("共 " + sorted.size() + " 个应用，点任意一个即用 root 启动到外接屏。");
                int margin = (int) (4 * getResources().getDisplayMetrics().density);
                for (ResolveInfo ri : sorted) {
                    ActivityInfo ai = ri.activityInfo;
                    if (ai == null) {
                        continue;
                    }
                    final String pkg = ai.packageName;
                    final String cls = ai.name;
                    String label = ri.loadLabel(getPackageManager()).toString();
                    Button b = new Button(AppPickerActivity.this);
                    b.setText(label + "  (" + pkg + ")");
                    b.setAllCaps(false);
                    b.setOnClickListener(v -> launchToExternal(pkg, cls));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    lp.bottomMargin = margin;
                    b.setLayoutParams(lp);
                    list.addView(b);
                }
            });
        }).start();
    }

    private void launchToExternal(String pkg, String cls) {
        if (extId < 0) {
            Toast.makeText(this, "外接屏 id 无效", Toast.LENGTH_SHORT).show();
            return;
        }
        status.setText("启动 " + pkg + " 到 display " + extId + " …（首次弹 root 授权）");
        new Thread(() -> {
            String r = root("am start --display " + extId + " --user 0 -n " + pkg + "/" + cls);
            final String msg = "→ " + pkg + "\n----\n" + r.trim()
                    + "\n----\n若成功请在显示器上确认应用是否出现；平板主屏应仍可独立操作。";
            ui.post(() -> status.setText(msg));
        }).start();
    }

    private String root(String cmd) {
        StringBuilder sb = new StringBuilder();
        try {
            ProcessBuilder pb = new ProcessBuilder("su", "-c", cmd);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            int n = 0;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
                if (++n > 4000) {
                    break;
                }
            }
            p.waitFor();
        } catch (Exception e) {
            sb.append("ERR: ").append(e.toString());
        }
        return sb.toString();
    }
}

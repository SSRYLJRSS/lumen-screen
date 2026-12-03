package dev.lumen.demo;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.view.Display;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    private TextView out;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private DisplayManager dm;
    private volatile int extId = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dm = (DisplayManager) getSystemService(DISPLAY_SERVICE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(14);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(Color.WHITE);

        TextView title = new TextView(this);
        title.setText("Lumen 探针 Demo v0.1");
        title.setTextSize(20);
        title.setTextColor(Color.parseColor("#0B0C0E"));
        title.setPadding(0, 0, 0, dp(8));
        root.addView(title);

        root.addView(mkBtn("① 自动采集（显示 / root / canHostTasks）", v -> runProbe()));
        root.addView(mkBtn("② 在外接屏打开测试页（am --display，需 root）", v -> amLaunchExternal()));
        root.addView(mkBtn("③ 在主屏打开测试页（对照）", v -> startActivity(new Intent(this, DemoTargetActivity.class))));
        root.addView(mkBtn("⑤ 选择应用 → 投到外接屏（F2 演示）", v -> {
            if (extId < 0) {
                toast("请先点①自动采集，获取外接屏 id");
                return;
            }
            Intent it = new Intent(this, AppPickerActivity.class);
            it.putExtra("EXT_ID", extId);
            startActivity(it);
        }));
        root.addView(mkBtn("④ 结束测试页 / 关闭 Demo", v -> new Thread(() -> {
            run("su", "-c", "am force-stop dev.lumen.demo");
            ui.post(this::finish);
        }).start()));

        out = new TextView(this);
        out.setTextSize(11);
        out.setTextColor(Color.parseColor("#111111"));
        out.setTypeface(Typeface.MONOSPACE);
        out.setTextIsSelectable(true);
        out.setMovementMethod(new ScrollingMovementMethod());

        ScrollView sc = new ScrollView(this);
        sc.addView(out);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(sc, slp);
        setContentView(root);

        runProbe();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private Button mkBtn(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(4);
        b.setLayoutParams(lp);
        return b;
    }

    private void runProbe() {
        out.setText("采集中，请稍候…（首次会弹 root 授权）\n");
        new Thread(() -> {
            StringBuilder sb = new StringBuilder();
            sb.append("型号: ").append(run("getprop", "ro.product.model").trim()).append('\n');
            sb.append("设备: ").append(android.os.Build.DEVICE).append(" / ").append(android.os.Build.PRODUCT).append('\n');
            sb.append("系统: Android ").append(android.os.Build.VERSION.RELEASE)
                    .append(" (SDK ").append(android.os.Build.VERSION.SDK_INT).append(")\n");
            String idOut = root("id");
            sb.append("root: ").append(idOut.contains("uid=0") ? "✅ 可用" : "❌ 不可用 (" + oneLine(idOut) + ")").append("\n\n");

            sb.append("=== DisplayManager 枚举 ===\n");
            Display[] ds = dm.getDisplays();
            for (Display d : ds) {
                Display.Mode m = d.getMode();
                sb.append("displayId=").append(d.getDisplayId())
                        .append("  name=").append(d.getName())
                        .append("  state=").append(stateStr(d.getState()))
                        .append("  rot=").append(d.getRotation())
                        .append("  size=").append(m != null ? m.getPhysicalWidth() + "x" + m.getPhysicalHeight() : "?")
                        .append("  refresh=").append(m != null ? String.format(Locale.US, "%.2f", m.getRefreshRate()) : "?")
                        .append("  flags=0x").append(Integer.toHexString(d.getFlags()))
                        .append(flagStr(d.getFlags()))
                        .append('\n');
            }

            sb.append("\n=== dumpsys display 解析（canHostTasks，需 root）===\n");
            String dump = root("dumpsys display");
            Map<Integer, String> host = parseHost(dump);
            if (host.isEmpty()) {
                sb.append("(未解析到 canHostTasks 行；dumpsys 长度=").append(dump.length()).append(")\n");
            } else {
                for (Map.Entry<Integer, String> e : host.entrySet()) {
                    sb.append(e.getValue()).append('\n');
                }
            }
            int foundExt = -1;
            for (Map.Entry<Integer, String> e : host.entrySet()) {
                if (e.getValue().contains("type=EXTERNAL")) {
                    foundExt = e.getKey();
                }
            }
            extId = foundExt >= 0 ? foundExt : detectExternalId();
            sb.append("\n>>> 外接屏判定 displayId = ").append(extId).append('\n');
            if (host.containsKey(extId)) {
                boolean ok = host.get(extId).contains("canHostTasks=true");
                sb.append(ok ? "✅ canHostTasks=true：理论上可做扩展 / F2\n"
                        : "⚠️ canHostTasks=false：扩展 / F2 当前不可用（只能镜像）。可点②实测确认。\n");
            }
            final String s = sb.toString();
            ui.post(() -> out.setText(s));
        }).start();
    }

    private void amLaunchExternal() {
        final int did = extId;
        if (did < 0) {
            toast("未找到外接屏，请先点①自动采集");
            return;
        }
        out.setText("执行: am start --display " + did + " …（首次会弹 root 授权）\n");
        new Thread(() -> {
            String r = root("am start --display " + did + " --user 0 -n dev.lumen.demo/.DemoTargetActivity");
            final String msg = "am start --display " + did + " 结果：\n----\n" + r
                    + "\n----\n若出现 cannot host tasks / 无法承载，则当前系统不允许该屏跑 App（扩展不可用）。\n"
                    + "若成功：请看外接显示器是否出现蓝色『Lumen 测试页』，同时平板主屏应仍可独立操作。";
            ui.post(() -> out.setText(msg));
        }).start();
    }

    private int detectExternalId() {
        for (Display d : dm.getDisplays()) {
            if (d.getDisplayId() != 0 && (d.getFlags() & Display.FLAG_PRESENTATION) != 0) {
                return d.getDisplayId();
            }
        }
        for (Display d : dm.getDisplays()) {
            if (d.getDisplayId() != 0) {
                return d.getDisplayId();
            }
        }
        return -1;
    }

    private Map<Integer, String> parseHost(String s) {
        Map<Integer, String> map = new LinkedHashMap<>();
        if (s == null) {
            return map;
        }
        int from = 0;
        while (true) {
            int p = s.indexOf("DisplayInfo{", from);
            if (p < 0) {
                break;
            }
            int nextP = s.indexOf("DisplayInfo{", p + 11);
            String chunk = nextP < 0 ? s.substring(p) : s.substring(p, nextP);
            String host = null;
            Matcher mc = Pattern.compile("canHostTasks (true|false)").matcher(chunk);
            while (mc.find()) {
                host = mc.group(1);
            }
            Matcher md = Pattern.compile("displayId (\\d+)").matcher(chunk);
            Integer did = md.find() ? Integer.valueOf(md.group(1)) : null;
            if (host != null && did != null && !map.containsKey(did)) {
                String uid = firstMatch(chunk, "uniqueId \"([^\"]*)\"");
                String type = firstMatch(chunk, "type (INTERNAL|EXTERNAL|PRESENTATION|VIRTUAL|OVERLAY|WIFI)");
                String nm = firstMatch(chunk, "DisplayInfo\\{\\s*\"([^\"]*)\"");
                map.put(did, "displayId=" + did + "  type=" + type + "  canHostTasks=" + host
                        + "  name=" + nm + "  uniqueId=" + uid);
            }
            from = p + 11;
        }
        return map;
    }

    private String firstMatch(String s, String re) {
        Matcher m = Pattern.compile(re).matcher(s);
        return m.find() ? m.group(1) : "?";
    }

    private String stateStr(int st) {
        switch (st) {
            case Display.STATE_OFF: return "OFF";
            case Display.STATE_ON: return "ON";
            case Display.STATE_DOZE: return "DOZE";
            case Display.STATE_DOZE_SUSPEND: return "DOZE_SUSPEND";
            case Display.STATE_VR: return "VR";
            default: return "UNKNOWN(" + st + ")";
        }
    }

    private String flagStr(int f) {
        StringBuilder sb = new StringBuilder();
        if ((f & Display.FLAG_SECURE) != 0) sb.append(" SECURE");
        if ((f & Display.FLAG_SUPPORTS_PROTECTED_BUFFERS) != 0) sb.append(" PROTECTED");
        if ((f & Display.FLAG_PRIVATE) != 0) sb.append(" PRIVATE");
        if ((f & Display.FLAG_PRESENTATION) != 0) sb.append(" PRESENTATION");
        if ((f & Display.FLAG_ROUND) != 0) sb.append(" ROUND");
        return sb.toString();
    }

    private String oneLine(String s) {
        if (s == null) return "";
        String t = s.trim().replace('\n', ' ');
        return t.length() > 120 ? t.substring(0, 120) + "…" : t;
    }

    private void toast(String m) {
        ui.post(() -> Toast.makeText(this, m, Toast.LENGTH_SHORT).show());
    }

    private String root(String cmd) {
        return run("su", "-c", cmd);
    }

    private String run(String... argv) {
        StringBuilder sb = new StringBuilder();
        try {
            ProcessBuilder pb = new ProcessBuilder(argv);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            int n = 0;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
                if (++n > 20000) {
                    sb.append("…(truncated)\n");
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

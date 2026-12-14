package me.cloudmain.boxmanager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable.Orientation;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import org.json.JSONObject;

public final class MainActivity extends Activity {
    private static final int WHITE=0xfff3f7ff, MUTED=0xffa0b1c9, MINT=0xff69e5c3, GOLD=0xffffc882,
            CARD=0xff151f30, INK=0xff072623, CHIP=0xff233147, RED=0xffffa499;
    private static final String[] TABS = {"云服务器", "花费", "个人中心"};
    private static final int[] ICONS = {R.drawable.server, R.drawable.wallet, R.drawable.user};
    private int tab;
    private LinearLayout nav;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler();
    private LinearLayout page;
    private ScrollView scroll;
    private Session session;
    private Api api;
    private boolean busy, active;
    private String device, userCode;
    private Uri browser;
    private long deadline, interval, lastRefresh;
    private boolean signedIn;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        session = new Session(getPreferences(MODE_PRIVATE));
        api = new Api(session);
        LinearLayout root = column();
        root.setFitsSystemWindows(true);
        scroll = new ScrollView(this);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        nav = row(root,0);
        nav.setPadding(dp(6),dp(6),dp(6),dp(8));
        nav.setBackgroundColor(0xff101929);
        nav.setVisibility(View.GONE);
        page = column();
        page.setPadding(dp(18),dp(12),dp(18),dp(24));
        scroll.addView(page);
        setContentView(root);
        run("正在连接", () -> session.load() != null, exists -> {
            if (exists) refresh(); else login("");
        });
    }

    @Override public void onResume() {
        super.onResume();
        active = true;
        if (device != null) schedule();
        else if (!busy && signedIn && SystemClock.elapsedRealtime()-lastRefresh > 15000) refresh();
    }

    @Override public void onPause() {
        active = false;
        handler.removeCallbacksAndMessages(null);
        super.onPause();
    }

    @Override public void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    private int dp(int n) { return Math.round(getResources().getDisplayMetrics().density*n); }
    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }
    private <T extends View> T add(LinearLayout parent, T view, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,-2);
        p.topMargin = dp(top);
        parent.addView(view,p);
        return view;
    }
    private LinearLayout row(LinearLayout parent, int gap) {
        LinearLayout line = add(parent, new LinearLayout(this), gap);
        line.setGravity(Gravity.CENTER_VERTICAL);
        return line;
    }
    private void flex(View v) {
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams)v.getLayoutParams();
        p.width = 0;
        p.weight = 1;
    }
    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }
    private TextView text(LinearLayout parent, String value, int size, int color, int gap) {
        TextView v = add(parent,new TextView(this),gap);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setLineSpacing(0,1.1f);
        if (size >= 18) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }
    private Button button(LinearLayout parent, String title, boolean primary, int gap, Runnable fn) {
        Button v = add(parent, new Button(this),gap);
        v.setText(title);
        v.setAllCaps(false);
        v.setTextSize(15);
        v.setMinWidth(0);
        v.setMinimumWidth(0);
        v.setMinHeight(dp(48));
        v.setTextColor(primary ? INK : MINT);
        v.setPadding(dp(14),dp(10),dp(14),dp(10));
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33888888),
                rounded(primary ? MINT : CHIP,14),null));
        v.setOnClickListener(view -> { if (!busy) fn.run(); });
        if (parent.getOrientation() == LinearLayout.HORIZONTAL) v.getLayoutParams().width = -2;
        return v;
    }
    private void header(boolean loggedIn) {
        page.removeAllViews();
        scroll.scrollTo(0,0);
        nav.setVisibility(loggedIn ? View.VISIBLE : View.GONE);
        if (!loggedIn) {
            LinearLayout bar = row(page,10);
            ImageView icon = new ImageView(this);
            icon.setImageResource(R.drawable.icon);
            bar.addView(icon,dp(30),dp(30));
            text(bar,"  云盒管理",18,WHITE,0);
            return;
        }
        nav.removeAllViews();
        for (int i=0; i<TABS.length; i++) {
            int index = i;
            boolean selected = tab == i;
            int color = selected ? MINT : MUTED;
            Button item = button(nav,TABS[i],false,0,() -> {
                if (tab != index) { tab = index; refresh(); }
            });
            item.setSelected(selected);
            item.setTextSize(12);
            item.setPadding(0,dp(6),0,dp(6));
            item.setBackground(selected ? rounded(0xff183637,16) : null);
            item.setTextColor(color);
            Drawable icon = getDrawable(ICONS[i]).mutate();
            icon.setTint(color);
            item.setCompoundDrawablesWithIntrinsicBounds(null,icon,null,null);
            item.setCompoundDrawablePadding(dp(3));
            flex(item);
        }
        LinearLayout title = row(page,0);
        flex(text(title,TABS[tab],26,WHITE,0));
        ImageButton refresh = new ImageButton(this);
        refresh.setImageResource(R.drawable.refresh);
        refresh.setColorFilter(WHITE);
        refresh.setBackground(new RippleDrawable(ColorStateList.valueOf(CHIP),null,rounded(WHITE,24)));
        refresh.setContentDescription("刷新");
        refresh.setOnClickListener(v -> { if (!busy) refresh(); });
        title.addView(refresh,dp(48),dp(48));
    }

    private LinearLayout panel(boolean highlight) {
        LinearLayout card = add(page,column(),14);
        GradientDrawable surface = highlight ? new GradientDrawable(Orientation.TL_BR,
                new int[]{0xff1b3d47,0xff17253c,0xff1a2748}) : rounded(CARD,20);
        surface.setCornerRadius(dp(20));
        surface.setStroke(dp(1),highlight ? 0xff30505f : 0xff233147);
        card.setBackground(surface);
        card.setPadding(dp(16),dp(16),dp(16),dp(16));
        return card;
    }

    private void divider(LinearLayout card) {
        View line = add(card,new View(this),14);
        line.getLayoutParams().height = dp(1);
        line.setBackgroundColor(0x24a6bddf);
    }

    private void login(String error) {
        device = null;
        signedIn = false;
        tab = 0;
        header(false);
        ImageView art = add(page,new ImageView(this),32);
        art.setImageResource(R.drawable.stack);
        art.getLayoutParams().height = dp(160);
        art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        text(page,"随时连接你的云主机",25,WHITE,22).setGravity(Gravity.CENTER);
        text(page,"管理 InstaBox 机器，查看本月花费",15,MUTED,10).setGravity(Gravity.CENTER);
        if (!error.isEmpty()) text(page,error,15,RED,20);
        button(page,"使用 InstaBox 登录",true,28,() -> run("正在获取授权码",api::begin,this::prompt));
        text(page,"通过官方网页授权，登录凭据在本机加密保存",13,MUTED,14).setGravity(Gravity.CENTER);
        text(page,"非官方客户端",12,MUTED,28).setGravity(Gravity.CENTER);
    }
    private void prompt(JSONObject code) {
        String url = code.optString("verificationUriComplete");
        if (url.isEmpty()) url = code.optString("verificationUri");
        browser = Uri.parse(url);
        device = code.optString("deviceCode");
        userCode = code.optString("userCode");
        if (!"https".equals(browser.getScheme()) || !Arrays.asList("auth.instabox.sh","dashboard.instabox.sh",
                "instabox.sh","api.instabox.sh","github.com").contains(browser.getHost()) ||
                device.isEmpty() || userCode.isEmpty()) {
            login("未能验证官方授权地址，请重试");
            return;
        }
        interval = Math.max(2,code.optInt("interval",5))*1000L;
        deadline = SystemClock.elapsedRealtime()+code.optInt("expiresIn",900)*1000L;
        header(false);
        text(page,"确认设备授权",26,WHITE,48);
        text(page,"请在官方页面核对授权码，确认后返回本应用。",16,MUTED,14);
        TextView pin = text(page,userCode,30,MINT,20);
        pin.setTypeface(Typeface.MONOSPACE);
        pin.setTextIsSelectable(true);
        button(page,"打开官方授权页",true,30,() -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW,browser).addCategory(Intent.CATEGORY_BROWSABLE)); }
            catch (android.content.ActivityNotFoundException e) { toast("没有可用的浏览器"); }
        });
        button(page,"取消",false,12,() -> login(""));
        schedule();
    }
    private void schedule() {
        handler.removeCallbacksAndMessages(null);
        if (!active || device == null || busy) return;
        handler.postDelayed(() -> {
            if (device == null || busy) return;
            if (SystemClock.elapsedRealtime() >= deadline) { login("授权码已过期，请重试"); return; }
            String code = device;
            run(null, () -> {
                try { api.authorize(code); return true; }
                catch (Api.Failure e) {
                    if (e.code.equals("slow_down")) interval += 5000;
                    else if (!e.code.equals("authorization_pending")) throw e;
                    return false;
                }
            }, ok -> {
                if (ok) { device = null; refresh(); }
                else schedule();
            });
        },interval);
    }

    private void refresh() {
        signedIn = true;
        switch (tab) {
            case 1: run("正在读取花费",api::usage,this::spending); break;
            case 2: run("正在读取账号信息",api::profile,this::profile); break;
            default: run("正在读取机器状态",api::list,this::show);
        }
    }
    private void toast(String message) { Toast.makeText(this,message,Toast.LENGTH_LONG).show(); }
    private <T> void run(String loading, Callable<T> action, Consumer<T> done) {
        if (busy) return;
        busy = true;
        if (loading != null) {
            header(signedIn);
            add(page,new ProgressBar(this),66);
            text(page,loading,17,MUTED,20).setGravity(Gravity.CENTER);
        }
        worker.execute(() -> {
            try {
                T result = action.call();
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    busy = false;
                    lastRefresh = SystemClock.elapsedRealtime();
                    done.accept(result);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    busy = false;
                    Api.Failure failure = e instanceof Api.Failure ? (Api.Failure)e : null;
                    String msg = failure != null ? failure.message() :
                            e instanceof java.io.IOException ? "网络异常，请检查连接后重试" :
                            e instanceof org.json.JSONException ? "数据格式异常，请重试" : "处理失败，请重新登录";
                    if (failure != null && failure.status == 401 || device != null) { login(msg); return; }
                    header(signedIn);
                    text(page,"暂未确认结果",24,WHITE,44);
                    text(page,msg,16,RED,12);
                    button(page,"重新读取状态",true,24,this::refresh);
                    if (!signedIn || tab == 2) logoutButton();
                });
            }
        });
    }

    private void show(List<Machine> boxes) {
        header(true);
        int running = 0;
        for (Machine m : boxes) if (m.state.equals("running")) running++;
        LinearLayout banner = panel(true);
        banner.setOrientation(LinearLayout.HORIZONTAL);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout summary = add(banner,column(),0);
        flex(summary);
        text(summary,"运行中  /  全部",13,MINT,0);
        text(summary,running+" / "+boxes.size(),32,WHITE,2);
        String time = new SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(new Date());
        text(summary,time+" 更新",12,MUTED,6);
        ImageView art = new ImageView(this);
        art.setImageResource(R.drawable.stack);
        banner.addView(art,dp(125),dp(100));
        for (Machine m : boxes) card(m);
        if (boxes.isEmpty()) text(page,"当前账号下没有机器",14,MUTED,32).setGravity(Gravity.CENTER);
    }

    private void card(Machine m) {
        LinearLayout card = panel(false);
        LinearLayout title = row(card,0);
        flex(text(title,m.name,20,WHITE,0));
        int color = m.state.equals("running") ? MINT : m.state.equals("error") ? RED : GOLD;
        TextView badge = text(title,"●  " + m.label(),13,color,0);
        badge.setBackground(rounded((color & 0xffffff) | 0x18000000,18));
        badge.setPadding(dp(10),dp(5),dp(10),dp(5));
        badge.getLayoutParams().width = -2;
        text(card,(m.main ? "主力机   /   " : "") + m.template,13,MUTED,2);
        LinearLayout specs = row(card,16);
        stat(specs,"处理器",m.cores+" 核");
        stat(specs,"内存",m.memory%1024==0 ? m.memory/1024+" GiB" : m.memory+" MiB");
        stat(specs,"磁盘",m.disk+" GiB");
        if (!m.gpu.isEmpty()) text(card,m.gpu,14,MUTED,10);
        divider(card);
        LinearLayout setting = row(card,6);
        flex(text(setting,"空闲休眠",14,MUTED,0));
        String idle = idleLabel(m.idle);
        if (m.editable()) {
            Button picker = button(setting,idle+"  ›",false,0,() -> idlePicker(m));
            picker.setBackground(null);
            picker.setPadding(dp(8),0,dp(4),0);
        } else text(setting,idle,15,WHITE,0).getLayoutParams().width = -2;
        String action = m.action();
        if (m.pending) text(card,"操作进行中，请稍后刷新",14,GOLD,14);
        if (action.isEmpty()) return;
        boolean pause = action.equals("suspend");
        String titleText = pause ? "暂停" : action.equals("wake") ? "唤醒" : action.equals("resume") ? "恢复" : "启动";
        button(card,titleText,!pause,4,() -> {
            Runnable go = () -> change(m,action,0,"正在"+titleText+" "+m.name);
            if (pause) confirm("暂停 "+m.name+"？","所有运行中的任务都会暂停，连接会断开。手动暂停后需要手动恢复。","确认暂停",go);
            else go.run();
        });
    }

    private void pair(LinearLayout parent,String label,String value,int color) {
        LinearLayout line = row(parent,8);
        flex(text(line,label,14,MUTED,0));
        TextView amount = text(line,value,15,color,0);
        amount.getLayoutParams().width = -2;
        amount.setMaxWidth((int)(getResources().getDisplayMetrics().widthPixels*0.54));
        amount.setGravity(Gravity.END);
    }

    private String money(double amount) {
        if (!Double.isFinite(amount)) return "—";
        return String.format(Locale.US, amount > 0 && amount < .01 ? "$%.4f" : "$%.2f",amount);
    }

    private void spending(JSONObject usage) {
        header(true);
        JSONObject cost = usage.optJSONObject("cost");
        if (cost == null || !Double.isFinite(cost.optDouble("costUSD"))) {
            text(page,"本月暂无费用数据",16,MUTED,40).setGravity(Gravity.CENTER);
            return;
        }
        double total = cost.optDouble("costUSD");
        double allowance = cost.optDouble("allowanceUSD");
        double remaining = cost.optDouble("creditRemainingUSD");
        LinearLayout sum = panel(true);
        String period = cost.optString("periodStart","");
        String month = period.length() >= 7 ? period.substring(0,7) : "本月";
        text(sum,month+"   /   用量费用 · USD",14,MINT,0);
        LinearLayout headline = row(sum,2);
        flex(text(headline,money(total),34,WHITE,0));
        if (allowance > 0 && Double.isFinite(remaining)) {
            double used = Math.max(0,Math.min(1,1-remaining/allowance));
            text(headline,String.format(Locale.US,"已用 %.1f%%",100*used),13,MINT,0).getLayoutParams().width = -2;
            ProgressBar bar = add(sum,new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal),6);
            bar.setMax(1000);
            bar.setProgress((int)Math.round(1000*used));
            bar.setProgressTintList(ColorStateList.valueOf(MINT));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xff405473));
            bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        pair(sum,"剩余额度",money(remaining),MINT);
        pair(sum,"本月包含额度",money(allowance),WHITE);
        pair(sum,"超额费用",money(cost.optDouble("overageUSD")),WHITE);

        LinearLayout detail = panel(false);
        text(detail,"费用明细",18,WHITE,0);
        String[] keys = {"vcpuUSD","memUSD","storageUSD","egressUSD","gpuUSD","macosUSD","extraStartsUSD"};
        String[] labels = {"处理器","内存","存储","出站流量","GPU","macOS","额外启动"};
        double accounted = 0;
        for (int i=0;i<keys.length;i++) {
            double amount = cost.optDouble(keys[i]);
            if (!Double.isFinite(amount) || (amount == 0 && i>=4)) continue;
            accounted += amount;
            pair(detail,labels[i],String.format(Locale.US,"$%.4f",amount),WHITE);
        }
        if (total-accounted > 0.00005)
            pair(detail,"其他用量",String.format(Locale.US,"$%.4f",total-accounted),WHITE);
        String rated = cost.optString("ratedUntil","");
        if (rated.length() >= 16) text(page,"计费截至 "+rated.substring(0,16).replace('T',' ')+" UTC",13,MUTED,16);
        text(page,"个人空间按月统计，额度抵扣前的用量费用不等于实际扣款。",13,MUTED,8);
    }

    private String field(JSONObject value,String key,String fallback) {
        if (value == null || value.isNull(key)) return fallback;
        String result = value.optString(key).trim();
        return result.isEmpty() ? fallback : result;
    }

    private void profile(JSONObject me) {
        header(true);
        String mail = field(me,"email","未提供邮箱");
        String login = field(me,"login","InstaBox 用户");
        String name = field(me,"name",login);
        JSONObject org = me.optJSONObject("org");
        LinearLayout identity = panel(true);
        LinearLayout info = row(identity,0);
        TextView avatar = text(info,name.substring(0,name.offsetByCodePoints(0,1)).toUpperCase(Locale.ROOT),24,INK,0);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(rounded(MINT,30));
        avatar.getLayoutParams().width = dp(56);
        avatar.getLayoutParams().height = dp(56);
        LinearLayout lines = add(info,column(),0);
        lines.setPadding(dp(14),0,0,0);
        flex(lines);
        text(lines,name,20,WHITE,0);
        text(lines,mail,13,MUTED,4);
        divider(identity);
        pair(identity,"当前套餐",field(org,"tier","—").toUpperCase(Locale.ROOT),MINT);
        LinearLayout account = panel(false);
        text(account,"账号信息",18,WHITE,0);
        pair(account,"登录名",field(me,"login","—"),WHITE);
        pair(account,"空间",field(org,"name","个人空间"),WHITE);
        divider(account);
        pair(account,"客户端","云盒管理  1.1",WHITE);
        logoutButton();
        text(page,"非官方客户端 · 登录凭据仅在本机加密保存",12,MUTED,18).setGravity(Gravity.CENTER);
    }

    private void logoutButton() {
        Button logout = button(page,"退出登录",false,20,() ->
                confirm("退出登录","删除保存在这台手机上的登录凭据。","退出",() ->
                        run("正在退出", () -> { session.clear(); return true; }, ok -> login(""))));
        logout.setTextColor(RED);
    }
    private void stat(LinearLayout parent,String label,String value) {
        LinearLayout cell = add(parent,column(),0);
        flex(cell);
        text(cell,label,13,MUTED,0);
        text(cell,value,18,WHITE,2);
    }
    private String idleLabel(int seconds) { return seconds == 0 ? "不休眠" : seconds/60+" 分钟"; }
    private void idlePicker(Machine m) {
        String[] options = new String[27];
        options[0] = "不自动休眠";
        for (int i=1;i<options.length;i++) options[i] = idleLabel((i+4)*60);
        int selected = m.idle == 0 ? 0 : m.idle/60-4;
        new AlertDialog.Builder(this).setTitle("空闲休眠 · "+m.name)
                .setSingleChoiceItems(options,selected,(dialog,index) -> {
                    dialog.dismiss();
                    int seconds = index == 0 ? 0 : (index+4)*60;
                    if (seconds == m.idle) return;
                    String note = seconds == 0 ? "关闭后，机器可能持续运行并消耗额度。" : "设置在下次唤醒后仍生效。";
                    confirm("修改 "+m.name+" 的休眠时间？",idleLabel(m.idle)+"  →  "+idleLabel(seconds)+"\n"+note,
                            "保存",() -> change(m,"idle",seconds,"正在更新休眠时间"));
                }).setNegativeButton("取消",null).show();
    }
    private void confirm(String title,String message,String yes,Runnable action) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(message).setNegativeButton("取消",null)
                .setPositiveButton(yes,(dialog,which) -> action.run()).show();
    }
    private void change(Machine box,String action,int seconds,String message) {
        run(message,() -> { api.change(box,action,seconds); return api.list(); },this::show);
    }
}

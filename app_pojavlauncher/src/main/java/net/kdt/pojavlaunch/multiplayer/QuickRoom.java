package net.kdt.pojavlaunch.multiplayer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.graphics.Typeface;
import android.net.VpnService;
import android.os.*;
import android.text.InputType;
import android.widget.*;

import net.burningtnt.terracotta.TerracottaAndroidAPI;
import net.kdt.pojavlaunch.PojavProfile;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class QuickRoom {
    private static final int VPN_REQUEST = 0x54ca;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static QuickRoom instance;
    private static boolean initialized; // accessed only on WORK
    private static int serial;
    private final Activity activity;
    private AlertDialog dialog;
    private TextView status;
    private String pendingCode, room, message;
    private boolean host, active, vpnUp, approved, ready;
    private int generation;
    private long started, waitingForVpn;
    private String players = "";

    private QuickRoom(Activity activity) { this.activity = activity; }

    public static String[] menu(String[] entries) {
        String[] result = Arrays.copyOf(entries, entries.length + 1);
        result[entries.length] = "快速联机";
        return result;
    }

    public static void show(Activity activity) {
        if (Build.VERSION.SDK_INT < 26 || !Build.SUPPORTED_ABIS[0].equals("arm64-v8a")) {
            Toast.makeText(activity, "快速联机需要 ARM64 和 Android 8.0 或更高版本", Toast.LENGTH_LONG).show();
            return;
        }
        if (instance != null && instance.activity != activity) destroy(instance.activity);
        if (instance == null) instance = new QuickRoom(activity);
        instance.open();
    }

    public static void destroy(Activity activity) {
        if (instance == null || instance.activity != activity) return;
        instance.dismiss();
        instance.stop();
        instance = null;
    }

    public static void permissionResult(Activity a, int request, int result) {
        QuickRoom q = instance;
        if (request != VPN_REQUEST || q == null || q.activity != a || !q.active || q.started != 0) return;
        if (result == Activity.RESULT_OK) q.begin();
        else q.fail("未获得 VPN 授权，联机已取消。");
    }

    private void dismiss() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
        status = null;
    }

    private void open() {
        dismiss();
        if (active) { progress(); return; }
        dialog = new AlertDialog.Builder(activity).setTitle("快速联机")
                .setMessage("陶瓦联机  ·  支持 FCL / HMCL 的 U/ 邀请码\n\n"
                        + "使用 P2P 直连，需授权 Android VPN，会替换当前 VPN。仅向信任的朋友分享邀请码。")
                .setPositiveButton("创建房间", (d, which) -> request(null))
                .setNeutralButton("加入房间", (d, which) -> invite(""))
                .setNegativeButton("取消", null).show();
    }

    private void invite(String previous) {
        dismiss();
        EditText field = new EditText(activity);
        field.setHint("U/XXXX-XXXX-XXXX-XXXX");
        field.setSingleLine();
        field.setText(previous);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        int pad = (int) (20 * activity.getResources().getDisplayMetrics().density);
        AlertDialog box = new AlertDialog.Builder(activity).setTitle("加入房间")
                .setMessage("输入邀请码，或粘贴朋友发来的完整邀请。")
                .setPositiveButton("加入", null).setNegativeButton("取消", null)
                .setNeutralButton("粘贴", null).create();
        box.setView(field, pad, 0, pad, 0);
        dialog = box;
        box.show();
        box.getButton(-3).setOnClickListener(v -> {
            ClipData clip = clipboard().getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0) field.setText(clip.getItemAt(0).getText());
        });
        box.getButton(-1).setOnClickListener(v -> {
            String code = RoomCode.extract(field.getText().toString());
            if (code == null) { field.setError("需要 4 组，每组 4 位字母或数字"); return; }
            request(code);
        });
    }

    private ClipboardManager clipboard() {
        return (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
    }

    private void request(String code) {
        dismiss();
        generation = ++serial;
        active = true;
        host = code == null;
        pendingCode = code;
        vpnUp = approved = ready = false;
        room = null;
        players = "";
        started = waitingForVpn = 0;
        message = "正在请求 VPN 权限…";
        try {
            Intent intent = VpnService.prepare(activity);
            if (intent == null) begin();
            else activity.startActivityForResult(intent, VPN_REQUEST);
        } catch (RuntimeException e) { fail("系统无法打开 VPN 授权页面。"); }
    }

    private void begin() {
        started = SystemClock.elapsedRealtime();
        message = "正在启动陶瓦…";
        progress();
        final int id = generation;
        final String code = pendingCode;
        WORK.execute(() -> {
            try {
                if (!initialized) {
                    TerracottaAndroidAPI.initialize(activity.getApplicationContext(),
                            () -> MAIN.post(QuickRoom::startVpn));
                    initialized = true;
                }
                net.kdt.pojavlaunch.value.MinecraftAccount account = PojavProfile.getCurrentProfileContent(activity, null);
                String name = account == null ? null : account.username;
                if (code == null) {
                    TerracottaAndroidAPI.setScanning(null, name, null);
                } else if (TerracottaAndroidAPI.parseRoomCode(code) != TerracottaAndroidAPI.RoomType.SCAFFOLDING
                        || !TerracottaAndroidAPI.setGuesting(code, name, null)) {
                    error(id, "邀请码校验失败，请核对房主分享的 U/ 邀请码。");
                    return;
                }
                MAIN.post(() -> poll(id));
            } catch (Exception | LinkageError e) { error(id, "陶瓦初始化失败 · " + e.getClass().getSimpleName()); }
        });
    }

    private static void startVpn() {
        QuickRoom q = instance;
        if (q != null && q.active) {
            try {
                Intent i = new Intent(q.activity, RoomVpnService.class).putExtra("room", q.generation);
                q.activity.startForegroundService(i);
                return;
            } catch (RuntimeException e) { q.fail("无法启动 VPN 服务，请保持游戏在前台。"); }
        }
        rejectPending();
    }

    private static void rejectPending() {
        try { TerracottaAndroidAPI.getPendingVpnServiceRequest().reject(); }
        catch (IllegalStateException ignored) {}
    }

    static boolean current(Intent intent) {
        return instance != null && intent != null && instance.active
                && intent.getIntExtra("room", -1) == instance.generation;
    }

    static void vpnReady() { if (instance != null) instance.vpnUp = true; }
    static void vpnError(String text) { if (instance != null && instance.active) instance.fail(text); }

    private boolean live(int id) { return active && instance == this && id == generation; }

    private void poll(int id) {
        if (!live(id)) return;
        final boolean check = !host && !approved;
        WORK.execute(() -> {
            try {
                JSONObject data = new JSONObject(TerracottaAndroidAPI.getState());
                boolean verified = !check || !"guest-ok".equals(data.optString("state"))
                        || probe(data.getString("url"));
                MAIN.post(() -> {
                    if (!live(id)) return;
                    if (!verified) { fail("房间已建立，但游戏端口没有响应。请确认房主仍在局域网世界中。"); return; }
                    update(data);
                    if (live(id)) MAIN.postDelayed(() -> poll(id), ready ? 1600 : 220);
                });
            } catch (Exception | LinkageError e) { error(id, "无法读取房间状态 · " + e.getClass().getSimpleName()); }
        });
    }

    // Upstream can report guest-ok even if every local Minecraft check failed.
    private static boolean probe(String url) {
        int sep = url.lastIndexOf(':');
        int port = sep < 0 ? 25565 : Integer.parseInt(url.substring(sep + 1));
        for (int i = 0; i < 2; i++) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress("127.0.0.1", port), 1800);
                socket.setSoTimeout(3000);
                socket.getOutputStream().write(0xfe);
                if (socket.getInputStream().read() == 0xff) return true;
            } catch (IOException ignored) {}
        }
        return false;
    }

    private void update(JSONObject data) {
        String state = data.optString("state");
        switch (state) {
            case "host-scanning":
                message = "等待开放世界\n\n进入存档，在暂停菜单选择「对局域网开放」并启动。检测到端口后会提示你分享邀请码。";
                break;
            case "host-starting": message = "已检测到游戏端口，正在创建房间…"; break;
            case "guest-connecting": message = "正在查找房主…"; break;
            case "guest-starting":
                String level = data.optString("difficulty");
                message = "正在建立 P2P 连接…";
                if ("TOUGH".equals(level) || "MEDIUM".equals(level))
                    message += "\n双方网络直连受限，长时间无响应可尝试切换网络。";
                break;
            case "host-ok":
            case "guest-ok":
                approved = true;
                players = names(data.optJSONArray("profiles"));
                if (!vpnUp) {
                    long now = SystemClock.elapsedRealtime();
                    if (waitingForVpn == 0) waitingForVpn = now;
                    if (now - waitingForVpn > 30_000L) { fail("VPN 未能就绪，请重新连接。"); return; }
                    message = "正在建立 VPN 连接…";
                    break;
                }
                if (!ready) {
                    ready = true;
                    room = data.optString("room");
                    message = (host ? "房间已创建" : "房间已连接") + "  ·  "
                            + String.format(Locale.ROOT, "%.1f 秒", seconds());
                    if (!host) message += "\n返回游戏，打开「多人游戏」并刷新，选择「陶瓦联机大厅」。";
                    if (dialog != null && dialog.isShowing()) progress();
                    else Toast.makeText(activity, host ? "房间已创建，请在快速联机中复制邀请码"
                            : "连接成功，请在多人游戏中选择陶瓦联机大厅", Toast.LENGTH_LONG).show();
                }
                break;
            case "exception":
                int type = data.optInt("type", -1);
                String[] errors = {"无法连接房主，请确认房间仍开放，或尝试切换网络。",
                        "与房主的连接已断开。", "房客网络服务异常。", "房主网络服务异常。",
                        "局域网世界已关闭。", "房间协议响应异常，请检查双方陶瓦版本。"};
                fail(type >= 0 && type < errors.length ? errors[type] : "联机已中断。");
                return;
        }
        render();
    }

    private float seconds() { return (SystemClock.elapsedRealtime() - started) / 1000f; }

    private static String names(JSONArray profiles) {
        StringBuilder names = new StringBuilder();
        if (profiles != null) for (int i = 0; i < profiles.length(); i++) {
            JSONObject item = profiles.optJSONObject(i);
            if (item == null) continue;
            if (names.length() > 0) names.append("、");
            names.append(item.optString("name", "玩家"));
        }
        return names.toString();
    }

    private void progress() {
        dismiss();
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(host ? "我的房间" : "加入房间")
                .setPositiveButton("返回游戏", null)
                .setNegativeButton(ready ? "断开联机" : "取消联机", (d, which) -> stop());
        if (host && ready) builder.setNeutralButton("复制邀请码", null);
        status = new TextView(activity);
        status.setTextSize(16);
        status.setPadding(dp(24), dp(12), dp(24), dp(8));
        status.setTextIsSelectable(true);
        if (host && ready) status.setTypeface(Typeface.MONOSPACE);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(status);
        dialog = builder.setView(scroll).show();
        if (host && ready) dialog.getButton(-3).setOnClickListener(v -> {
            clipboard().setPrimaryClip(ClipData.newPlainText("Terracotta", room));
            if (Build.VERSION.SDK_INT < 33) Toast.makeText(activity, "邀请码已复制", Toast.LENGTH_SHORT).show();
        });
        render();
    }

    private int dp(int value) { return (int)(value * activity.getResources().getDisplayMetrics().density); }

    private void render() {
        if (status == null) return;
        String text = message;
        if (ready && host) text += "\n\n" + room;
        if (ready && !players.isEmpty()) text += "\n\n房间成员  " + players;
        if (!ready && started != 0) text += String.format(Locale.ROOT, "\n\n已等待 %.1f 秒", seconds());
        status.setText(text);
    }

    private void stop() {
        if (!active) return;
        active = false;
        generation = ++serial;
        WORK.execute(() -> {
            if (!initialized) return;
            try {
                rejectPending();
                TerracottaAndroidAPI.setWaiting();
            } catch (RuntimeException e) {
                android.util.Log.w("QuickRoom", "Cannot reset room", e);
            }
        });
        activity.stopService(new Intent(activity, RoomVpnService.class));
    }

    private void error(int id, String info) { MAIN.post(() -> { if (live(id)) fail(info); }); }

    private void fail(String info) {
        boolean visible = dialog != null && dialog.isShowing();
        dismiss();
        stop();
        if (!visible) {
            Toast.makeText(activity, info, Toast.LENGTH_LONG).show();
            return;
        }
        dialog = new AlertDialog.Builder(activity).setTitle("联机提示").setMessage(info)
                .setPositiveButton("重试", (d, which) -> {
                    if (host) request(null); else invite(pendingCode);
                }).setNegativeButton("关闭", null).show();
    }
}

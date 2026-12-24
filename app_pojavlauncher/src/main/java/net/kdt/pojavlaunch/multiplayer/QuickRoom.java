package net.kdt.pojavlaunch.multiplayer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.os.*;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.*;

import net.burningtnt.terracotta.TerracottaAndroidAPI;
import net.kdt.pojavlaunch.PojavProfile;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class QuickRoom {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static QuickRoom instance;
    private static boolean initialized; // accessed only on WORK
    private static int serial;
    private final Activity activity;
    private AlertDialog dialog;
    private TextView status;
    private String pendingCode, room, message;
    private boolean host, active, ready;
    private int generation;
    private long started;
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

    private void dismiss() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
        status = null;
    }

    private void open() {
        dismiss();
        if (active) { progress(); return; }
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(8), dp(16), dp(8));
        TextView intro = new TextView(activity);
        intro.setText("支持 FCL / HMCL 的 U/ 邀请码，无需系统 VPN。\n请只向信任的朋友分享邀请码。");
        intro.setTextSize(14);
        content.addView(intro);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content);
        AlertDialog box = new AlertDialog.Builder(activity).setTitle("快速联机")
                .setView(scroll)
                .setPositiveButton("创建房间", (d, which) -> request(null))
                .setNeutralButton("加入房间", (d, which) -> invite(""))
                .setNegativeButton("取消", null).show();
        dialog = box;
        history(store -> {
            List<RoomHistory.Entry> rooms = store.list();
            MAIN.post(() -> {
                if (dialog != box || !box.isShowing()) return;
                showRooms(content, rooms);
            });
        });
    }

    private void showRooms(LinearLayout content, List<RoomHistory.Entry> rooms) {
        TextView title = new TextView(activity);
        title.setPadding(0, dp(14), 0, dp(4));
        title.setText(rooms.isEmpty() ? "成功加入后，房间会自动保存在本机。"
                : "最近连接  ·  点击房间重新加入");
        title.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(title);
        SimpleDateFormat date = new SimpleDateFormat("MM-dd HH:mm", Locale.ROOT);
        for (RoomHistory.Entry entry : rooms) {
            addRoom(content, entry, date.format(new Date(entry.connectedAt)));
        }
    }

    private void addRoom(LinearLayout content, RoomHistory.Entry entry, String time) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout detail = new LinearLayout(activity);
        detail.setOrientation(LinearLayout.VERTICAL);
        detail.setMinimumHeight(dp(56));
        detail.setGravity(Gravity.CENTER_VERTICAL);
        TypedValue bg = new TypedValue();
        activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, bg, true);
        detail.setBackgroundResource(bg.resourceId);
        detail.setOnClickListener(v -> request(entry.code));
        TextView label = new TextView(activity);
        label.setText(entry.name);
        label.setTextSize(16);
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        detail.addView(label);
        TextView info = new TextView(activity);
        info.setTextSize(12);
        info.setText(entry.maskedCode() + "  ·  " + time);
        detail.addView(info);
        row.addView(detail, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Button edit = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        edit.setText("管理");
        edit.setContentDescription("管理房间 " + entry.name);
        edit.setOnClickListener(v -> manage(entry));
        row.addView(edit, dp(68), dp(48));
        content.addView(row);
    }

    private interface HistoryAction { void run(RoomHistory store) throws IOException; }

    private void history(HistoryAction action) {
        WORK.execute(() -> {
            try {
                action.run(new RoomHistory(activity.getNoBackupFilesDir()));
            } catch (IOException | RuntimeException e) {
                MAIN.post(() -> {
                    if (instance == this)
                        Toast.makeText(activity, "无法读写本机房间记录，请检查存储空间", Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void manage(RoomHistory.Entry entry) {
        dismiss();
        dialog = new AlertDialog.Builder(activity).setTitle(entry.name)
                .setItems(new String[]{"重命名", "删除"}, (d, which) -> {
                    if (which == 0) rename(entry);
                    else confirmDelete(entry);
                })
                .setNegativeButton("取消", (d, which) -> open())
                .setOnCancelListener(d -> open()).show();
    }

    private void rename(RoomHistory.Entry entry) {
        dismiss();
        EditText field = new EditText(activity);
        field.setSingleLine();
        field.setFilters(new InputFilter[]{
                new InputFilter.LengthFilter(RoomHistory.NAME_LIMIT)});
        field.setText(entry.name);
        field.selectAll();
        AlertDialog box = new AlertDialog.Builder(activity).setTitle("重命名房间")
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", (d, which) -> open())
                .setOnCancelListener(d -> open()).create();
        box.setView(field, dp(20), dp(8), dp(20), 0);
        dialog = box;
        box.show();
        box.getButton(-1).setOnClickListener(v -> {
            String name = RoomHistory.cleanName(field.getText().toString());
            if (name.isEmpty()) { field.setError("请输入房间名称"); return; }
            history(store -> store.rename(entry.code, name));
            open();
        });
    }

    private void confirmDelete(RoomHistory.Entry entry) {
        dismiss();
        dialog = new AlertDialog.Builder(activity).setTitle("删除「" + entry.name + "」？")
                .setMessage("仅删除本机保存的房间记录，不影响房主或存档。再次加入需要邀请码。")
                .setPositiveButton("删除", (d, which) -> {
                    history(store -> store.delete(entry.code));
                    open();
                })
                .setNegativeButton("取消", (d, which) -> open())
                .setOnCancelListener(d -> open()).show();
    }

    private static String hostName(JSONArray profiles) {
        if (profiles != null) for (int i = 0; i < profiles.length(); i++) {
            JSONObject profile = profiles.optJSONObject(i);
            if (profile != null && "HOST".equals(profile.optString("kind")))
                return profile.optString("name", "");
        }
        return "";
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

    private void request(final String code) {
        dismiss();
        generation = ++serial;
        active = true;
        host = code == null;
        pendingCode = code;
        ready = false;
        room = null;
        players = "";
        started = SystemClock.elapsedRealtime();
        message = "正在启动陶瓦…";
        progress();
        final int id = generation;
        WORK.execute(() -> {
            try {
                if (!initialized) {
                    TerracottaAndroidAPI.initialize(activity.getApplicationContext());
                    initialized = true;
                }
                net.kdt.pojavlaunch.value.MinecraftAccount account = PojavProfile.getCurrentProfileContent(activity, null);
                String name = account == null ? null : account.username;
                if (code == null) {
                    TerracottaAndroidAPI.setScanning(name);
                } else if (!TerracottaAndroidAPI.setGuesting(code, name)) {
                    error(id, "邀请码校验失败，请核对房主分享的 U/ 邀请码。");
                    return;
                }
                MAIN.post(() -> poll(id));
            } catch (Exception | LinkageError e) { error(id, "陶瓦初始化失败 · " + e.getClass().getSimpleName()); }
        });
    }

    private boolean live(int id) { return active && instance == this && id == generation; }

    private void poll(int id) {
        if (!live(id)) return;
        final boolean check = !host && !ready;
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
                players = names(data.optJSONArray("profiles"));
                if (!ready) {
                    if (host != "host-ok".equals(state)) return;
                    ready = true;
                    if (!host) {
                        // The current generation and the Minecraft probe both passed in poll().
                        String code = pendingCode;
                        String owner = hostName(data.optJSONArray("profiles"));
                        long now = System.currentTimeMillis();
                        history(store -> store.connected(code, owner, now));
                    }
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
                TerracottaAndroidAPI.setWaiting();
            } catch (RuntimeException e) {
                android.util.Log.w("QuickRoom", "Cannot reset room", e);
            }
        });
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

package net.kdt.pojavlaunch.multiplayer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.content.Intent;
import net.burningtnt.terracotta.TerracottaAndroidAPI;
import java.io.IOException;

/** Native callbacks and this service must share the :game process. */
public final class RoomVpnService extends VpnService {
    private static final String CHANNEL = "terracotta_room";
    private ParcelFileDescriptor tun;

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        TerracottaAndroidAPI.VpnServiceRequest request = null;
        try {
            Notification.Builder note;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager manager = getSystemService(NotificationManager.class);
                manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                        "陶瓦联机", NotificationManager.IMPORTANCE_LOW));
                note = new Notification.Builder(this, CHANNEL);
            } else {
                note = new Notification.Builder(this);
            }
            startForeground(4176, note.setContentTitle("Amethyst · 快速联机")
                    .setContentText("在游戏侧栏管理房间或断开连接")
                    .setSmallIcon(android.R.drawable.stat_sys_upload_done).setOngoing(true).build());
            if (!QuickRoom.current(intent)) {
                if (tun == null) stopSelf(id);
                return START_NOT_STICKY;
            }
            request = TerracottaAndroidAPI.getPendingVpnServiceRequest();
            Builder builder = new Builder().setSession("Amethyst · Terracotta");
            builder.addDisallowedApplication(getPackageName());
            ParcelFileDescriptor connection = request.startVpnService(builder);
            closeTun();
            tun = connection;
            QuickRoom.vpnReady();
        } catch (Exception | LinkageError e) {
            if (request != null) request.reject();
            QuickRoom.vpnError("无法建立陶瓦 VPN，请检查 VPN 权限及其他 VPN 应用。");
            stopSelf(id);
        }
        return START_NOT_STICKY;
    }

    private void closeTun() {
        if (tun != null) {
            try { tun.close(); } catch (IOException ignored) {}
            tun = null;
        }
    }

    @Override public void onRevoke() {
        android.os.Handler main = new android.os.Handler(getMainLooper());
        main.post(() -> {
            if (tun != null) QuickRoom.vpnError("VPN 已断开或被其他应用接管。");
            stopSelf();
        });
    }

    @Override public void onDestroy() {
        closeTun();
        super.onDestroy();
    }
}

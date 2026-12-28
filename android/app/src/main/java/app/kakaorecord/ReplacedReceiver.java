package app.kakaorecord;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;

// 업데이트·재부팅 뒤: 못 보낸 기록을 보내고, 알림 읽기가 꺼져 있으면 알림으로 알린다(앱 차단 앱과 같은 생각).
public class ReplacedReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        String a = intent.getAction();
        if (!Intent.ACTION_MY_PACKAGE_REPLACED.equals(a) && !Intent.ACTION_BOOT_COMPLETED.equals(a)) return;
        SendJob.schedule(ctx);
        SendJob.schedulePeriodic(ctx);
        SendJob.watchSms(ctx);
        Store.get(ctx).retryBad();
        if (enabled(ctx)) { rebind(ctx); return; }
        if (Store.get(ctx).allOn()) stopped(ctx, false);
    }

    static void rebind(Context ctx) {
        try { NotificationListenerService.requestRebind(new ComponentName(ctx, KakaoListener.class)); } catch (Exception ignored) {}
    }

    // 15분마다(SendJob): 알림 읽기가 멈췄는지 본다. 전에는 재부팅·업데이트 때만 봐서 그 사이에 멈추면 몰랐다(2026-12-23).
    static void watch(Context ctx) {
        Store st = Store.get(ctx);
        boolean on = enabled(ctx);
        int misses = Watch.misses(on, KakaoListener.connected, st.misses());
        st.setMisses(misses);
        if (on && !KakaoListener.connected) rebind(ctx);
        long now = System.currentTimeMillis();
        if (Watch.healthy(on, misses) || !st.allOn()) { Updater.clearStopped(ctx); st.setStopTold(0); return; }
        if (!Watch.tell(on, misses, now, st.stopTold())) return;
        st.setStopTold(now);
        stopped(ctx, on);
    }

    // 되던 문자 읽기가 멈췄는지(권한이 꺼짐 — 오래 안 연 앱은 안드로이드가 권한을 거둘 수 있다 — 또는 문자함 오류). 2026-12-29
    static void watchSms(Context ctx) {
        Store st = Store.get(ctx);
        boolean ok = SmsReader.allowed(ctx);
        if (ok && !st.smsHad()) st.setSmsHad();
        if (!st.smsOn() || !st.smsHad() || (ok && st.smsErr().isEmpty())) { Updater.clearSms(ctx); st.setSmsTold(0); return; }
        long now = System.currentTimeMillis();
        if (now - st.smsTold() < Watch.AGAIN) return;
        st.setSmsTold(now);
        Updater.notifySms(ctx, "문자 모으기가 멈춰 있어요", "눌러서 앱을 열고 노란 줄을 확인해 주세요", Updater.openApp(ctx));
    }

    // on = 권한은 켜져 있는데 이어지지 않음(앱을 열면 다시 잇는다)
    private static void stopped(Context ctx, boolean on) {
        PendingIntent tap = on ? Updater.openApp(ctx) : PendingIntent.getActivity(ctx, 7,
                new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Updater.notifyStopped(ctx, "카톡 기록이 멈춰 있어요",
                on ? "눌러서 앱을 한 번 열어 주세요" : "눌러서 알림 읽기 「카톡 기록」을 켜 주세요", tap);
    }

    static boolean enabled(Context c) {
        String s = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(c.getPackageName() + "/");
    }
}

package app.kakaorecord;

import android.app.Notification;
import android.app.Person;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONObject;

// 확인용(2027-01-02): 알림창에서 답한 뒤 카톡 알림이 어떤 모양으로 오는지 본다. 확인이 끝나면 지운다.
// 글 내용·이름·방 이름은 적지 않는다. 개수·글자 수·「나인지」만 적고, 다음 메시지의 꼬리표(meta.probe)에 실어 보낸다.
final class Probe {
    private static final int MAX = 30;

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("probe", Context.MODE_PRIVATE); }

    // why: 알림이 새로 뜨거나 바뀌면 -1, 사라지면 안드로이드가 준 까닭 번호(8 = 카톡이 지움)
    static synchronized void note(Context c, StatusBarNotification sbn, int why) {
        try {
            Notification n = sbn.getNotification();
            Bundle x = n.extras;
            long now = System.currentTimeMillis();
            JSONObject o = new JSONObject();
            o.put("at", now);
            o.put("why", why);
            String room = n.getShortcutId() == null ? String.valueOf(sbn.getTag()) : n.getShortcutId();
            o.put("room", KakaoListener.hash(room).substring(0, 6));
            o.put("flags", n.flags);
            o.put("ch", String.valueOf(n.getChannelId()));
            CharSequence text = x.getCharSequence(Notification.EXTRA_TEXT);
            o.put("text", text == null ? -1 : text.length());

            CharSequence[] hist = x.getCharSequenceArray(Notification.EXTRA_REMOTE_INPUT_HISTORY);
            JSONArray h = new JSONArray();
            if (hist != null) for (CharSequence s : hist) h.put(s == null ? -1 : s.length());
            o.put("hist", h);
            Parcelable[] items = x.getParcelableArray("android.remoteInputHistoryItems");
            o.put("items", items == null ? -1 : items.length);
            Parcelable[] old = x.getParcelableArray(Notification.EXTRA_HISTORIC_MESSAGES);
            o.put("old", old == null ? -1 : old.length);

            Parcelable[] msgs = x.getParcelableArray(Notification.EXTRA_MESSAGES);
            o.put("n", msgs == null ? -1 : msgs.length);
            Person me = x.getParcelable(Notification.EXTRA_MESSAGING_PERSON);
            String self = name(me);
            if (self.isEmpty()) self = str(x.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME));
            o.put("self", self.length());
            JSONArray last = new JSONArray();
            if (msgs != null) for (int i = Math.max(0, msgs.length - 3); i < msgs.length; i++) {
                if (!(msgs[i] instanceof Bundle)) continue;
                Bundle m = (Bundle) msgs[i];
                Person who = m.getParcelable("sender_person");
                String s = who != null ? name(who) : str(m.getCharSequence("sender"));
                boolean mine = (!self.isEmpty() && self.equals(s)) || (who != null && me != null && who.getKey() != null && who.getKey().equals(me.getKey()));
                CharSequence body = m.getCharSequence("text");
                last.put((s.isEmpty() ? "none" : mine ? "self" : "other") + (who == null ? "-" : "+") + "/" + (body == null ? -1 : body.length()) + "/" + (now - m.getLong("time")));
            }
            o.put("last", last);

            JSONArray all = all(c), keep = new JSONArray();
            for (int i = Math.max(0, all.length() - MAX + 1); i < all.length(); i++) keep.put(all.get(i));
            keep.put(o);
            p(c).edit().putString("log", keep.toString()).apply();
        } catch (Exception ignored) {
            // 확인용이 메시지 모으기를 막으면 안 된다
        }
    }

    static synchronized JSONArray all(Context c) {
        try { return new JSONArray(p(c).getString("log", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static synchronized void clear(Context c) { p(c).edit().remove("log").apply(); }

    private static String name(Person p) { return p == null || p.getName() == null ? "" : p.getName().toString().trim(); }
    private static String str(CharSequence s) { return s == null ? "" : s.toString().trim(); }
}

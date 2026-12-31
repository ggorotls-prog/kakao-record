package app.kakaorecord;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

// 폰 안에 두는 것: 전체 켜기, 방 목록(이름·1:1/단톡·켜짐), 보낼 기록(인터넷이 끊겨도 모아 둠), 이 폰의 열쇠.
// 방 목록에는 이름만 남는다. 꺼진 방의 내용은 어디에도 저장하지 않는다.
final class Store extends SQLiteOpenHelper {
    private static Store inst;
    private static final String PREFS = "kakao-record";
    static final String UNKNOWN_GROUP = "이름 모르는 단톡방";

    static synchronized Store get(Context c) {
        if (inst == null) inst = new Store(c.getApplicationContext());
        return inst;
    }

    private final Context ctx;

    private Store(Context c) {
        super(c, "kakao.db", null, 5);
        ctx = c;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        createRooms(db);
        // k = 같은 메시지를 두 번 넣지 않으려는 열쇠. sent = 보냈으면 1
        db.execSQL("create table outbox (k text primary key, json text, at integer, sent integer default 0)");
    }

    // rkey = s:카톡 방 번호(알림의 shortcutId, 같은 방이면 같음) — 없으면 n:이름
    // senders = 이 방에서 본 보낸 사람(줄바꿈). 둘 이상이면 단톡. touched = 룡이 스위치를 만졌음
    private static void createRooms(SQLiteDatabase db) {
        db.execSQL("create table rooms (rkey text primary key, name text, grp integer, enabled integer, touched integer default 0, senders text default '', last_seen integer, count integer default 0)");
    }

    // 1 → 2 (2026-11-09): 카톡이 단톡 알림에 단톡 표시를 안 붙여 사람마다 1:1로 잡혔다. 방 번호로 다시 모은다(방 목록만 새로).
    @Override
    public void onUpgrade(SQLiteDatabase db, int o, int n) {
        if (o < 2) {
            db.execSQL("drop table if exists rooms");
            createRooms(db);
        }
        // 2 → 3 (2026-11-09 룡): 「이아셀 (단톡)」처럼 사람 이름으로 지은 단톡방 이름을 없앤다.
        // 안 만진 방은 지우고(다음 알림 때 카톡 방 이름으로 다시 생김), 켜 둔 방은 켬을 지키고 이름만 「이름 모르는 단톡방」으로.
        // 3 → 4: 3에서 꼬리만 떼어 「이아셀」처럼 사람 이름이 남은 단톡방도 고친다.
        // 4 → 5 (2026-11-09 룡): 단톡도 기본 켜짐으로 바뀌었고 「이아셀」이 남아 있었다.
        // 방 목록을 새로 만든다. 룡이 일부러 끈 방만 남긴다(나머지는 다음 알림 때 카톡 방 이름으로 다시 생김, 켜짐).
        if (o >= 2 && o < 5) {
            db.execSQL("delete from rooms where not (touched=1 and enabled=0)");
            db.execSQL("update rooms set name=? where name like '% (단톡)' or (grp=1 and instr(char(10)||senders||char(10), char(10)||name||char(10)) > 0)",
                    new Object[]{UNKNOWN_GROUP});
        }
    }

    // ---- 설정 ----

    private SharedPreferences p() { return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    boolean allOn() { return p().getBoolean("all", true); }
    void setAllOn(boolean on) { p().edit().putBoolean("all", on).apply(); }

    long lastSaved() { return p().getLong("lastSaved", 0); }
    void setLastSaved(long t) { p().edit().putLong("lastSaved", t).apply(); }

    // ---- 문자(2026-12-29) ----
    boolean smsOn() { return p().getBoolean("sms", true); }
    // 껐다 켜면 그때부터 다시 모은다(꺼 둔 동안 받은 문자는 모으지 않음)
    void setSmsOn(boolean on) { p().edit().putBoolean("sms", on).putLong("smsFrom", on ? System.currentTimeMillis() : 0).apply(); }
    long smsFrom() { return p().getLong("smsFrom", 0); }
    void setSmsFrom(long t) { p().edit().putLong("smsFrom", t).apply(); }
    long lastSms() { return p().getLong("lastSms", 0); }
    void setLastSms(long t) { p().edit().putLong("lastSms", t).apply(); }
    String smsErr() { return p().getString("smsErr", ""); }
    void setSmsErr(String s) { p().edit().putString("smsErr", s).apply(); }
    // 문자함을 마지막으로 본 때와 거기서 본 수·거른 수(화면에 보임. 왜 안 모이는지 알 수 있게)
    String smsSeen() { return p().getString("smsSeen", ""); }
    void setSmsSeen(String s) { p().edit().putString("smsSeen", s).apply(); }
    // 한 번이라도 권한이 있었나, 끊긴 것을 마지막으로 알린 시각
    boolean smsHad() { return p().getBoolean("smsHad", false); }
    void setSmsHad() { p().edit().putBoolean("smsHad", true).apply(); }
    long smsTold() { return p().getLong("smsTold", 0); }
    void setSmsTold(long t) { p().edit().putLong("smsTold", t).apply(); }
    boolean smsAsked() { return p().getBoolean("smsAsked", false); }
    void setSmsAsked() { p().edit().putBoolean("smsAsked", true).apply(); }

    // 알림 읽기가 이어져 있지 않은 채 지난 확인 횟수, 마지막으로 멈춤을 알린 시각
    int misses() { return p().getInt("misses", 0); }
    void setMisses(int n) { p().edit().putInt("misses", n).apply(); }
    long stopTold() { return p().getLong("stopTold", 0); }
    void setStopTold(long t) { p().edit().putLong("stopTold", t).apply(); }

    // ok(허락됨) / wait(룡 허락 기다림) / 빈 값(아직 모름)
    String link() { return p().getString("link", ""); }
    void setLink(String s) { p().edit().putString("link", s).apply(); }

    // 이 폰의 열쇠(처음 한 번 만들고 바꾸지 않음). 서버에는 해시만 남는다.
    synchronized String deviceKey() {
        String k = p().getString("key", null);
        if (k != null) return k;
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        k = sb.toString();
        p().edit().putString("key", k).apply();
        return k;
    }

    // 확인 번호 네 자리: 업무 기록 「카톡 기록 폰」에 같은 번호가 뜬다(서버 kakao_phones와 같은 셈: 열쇠 해시 앞 일곱 자리)
    String code() {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(deviceKey().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder h = new StringBuilder();
            for (int i = 0; i < 4; i++) h.append(String.format("%02x", d[i]));
            return String.valueOf(Long.parseLong(h.substring(0, 7), 16) % 9000 + 1000);
        } catch (Exception e) { return ""; }
    }

    // ---- 방 ----

    static final class Room {
        String key, name;
        boolean group, enabled;
        long lastSeen;
        int count;
    }

    // 알림이 온 방을 적어 두고 그 방의 지금 모습(이름·단톡·켜짐)을 돌려준다.
    // 처음 본 방은 1:1·단톡 모두 켜짐(2026-11-09 룡). 1:1로 알던 방에 다른 사람이 말하면 단톡으로 옮긴다(켜짐은 그대로).
    synchronized Room seeRoom(String key, String groupName, String sender, boolean groupHint) {
        SQLiteDatabase db = getWritableDatabase();
        Room r = null;
        String senders = "";
        boolean touched = false;
        try (Cursor c = db.rawQuery("select name, grp, enabled, touched, senders from rooms where rkey=?", new String[]{key})) {
            if (c.moveToFirst()) {
                r = new Room();
                r.key = key;
                r.name = c.getString(0);
                r.group = c.getInt(1) == 1;
                r.enabled = c.getInt(2) == 1;
                touched = c.getInt(3) == 1;
                senders = c.getString(4) == null ? "" : c.getString(4);
            }
        }
        List<String> who = new ArrayList<>();
        for (String w : senders.split("\n")) if (!w.isEmpty()) who.add(w);
        boolean real = sender != null && !sender.isEmpty() && !"나".equals(sender);
        if (real && !who.contains(sender) && who.size() < 6) who.add(sender);
        boolean group = groupHint || who.size() >= 2 || (r != null && r.group);
        String name;
        if (!groupName.isEmpty()) name = groupName;
        // 단톡방에는 단톡방 이름만, 사람 이름은 절대 안 쓴다(2026-11-09 룡).
        // 방 이름을 못 읽었으면: 전에 읽은 방 이름이 있으면 그대로, 없으면 「이름 모르는 단톡방」.
        else if (group) name = (r != null && r.name != null && !r.name.isEmpty() && !who.contains(r.name) && !r.name.endsWith(" (단톡)")) ? r.name : UNKNOWN_GROUP;
        else name = r != null ? r.name : (real ? sender : "알 수 없음");
        if (r == null) {
            r = new Room();
            r.key = key;
            r.enabled = true;
            ContentValues v = new ContentValues();
            v.put("rkey", key);
            v.put("grp", group ? 1 : 0);
            v.put("enabled", r.enabled ? 1 : 0);
            v.put("name", name);
            v.put("senders", String.join("\n", who));
            v.put("last_seen", System.currentTimeMillis());
            v.put("count", 1);
            db.insertWithOnConflict("rooms", null, v, SQLiteDatabase.CONFLICT_REPLACE);
        } else {
            db.execSQL("update rooms set name=?, grp=?, enabled=?, senders=?, last_seen=?, count=count+1 where rkey=?",
                    new Object[]{name, group ? 1 : 0, r.enabled ? 1 : 0, String.join("\n", who), System.currentTimeMillis(), key});
        }
        r.name = name;
        r.group = group;
        return r;
    }

    synchronized void setRoom(String key, boolean on) {
        getWritableDatabase().execSQL("update rooms set enabled=?, touched=1 where rkey=?", new Object[]{on ? 1 : 0, key});
    }

    synchronized List<Room> rooms() {
        List<Room> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("select rkey, name, grp, enabled, last_seen, count from rooms order by last_seen desc", null)) {
            while (c.moveToNext()) {
                Room r = new Room();
                r.key = c.getString(0);
                r.name = c.getString(1);
                r.group = c.getInt(2) == 1;
                r.enabled = c.getInt(3) == 1;
                r.lastSeen = c.getLong(4);
                r.count = c.getInt(5);
                out.add(r);
            }
        }
        return out;
    }

    // ---- 보낼 기록 ----

    // 새 메시지면 true(같은 열쇠가 이미 있으면 넣지 않음)
    synchronized boolean queue(String k, String json) {
        ContentValues v = new ContentValues();
        v.put("k", k);
        v.put("json", json);
        v.put("at", System.currentTimeMillis());
        return getWritableDatabase().insertWithOnConflict("outbox", null, v, SQLiteDatabase.CONFLICT_IGNORE) != -1;
    }

    // 알림에서 읽은 문자는 3으로 잡아 두고, 문자함에 같은 것이 없을 때만 보낸다(채팅+ 등, 2026-12-29)
    synchronized void hold(String k, String json) {
        ContentValues v = new ContentValues();
        v.put("k", k);
        v.put("json", json);
        v.put("at", System.currentTimeMillis());
        v.put("sent", 3);
        getWritableDatabase().insertWithOnConflict("outbox", null, v, SQLiteDatabase.CONFLICT_IGNORE);
    }

    synchronized List<String[]> held(long before) {
        List<String[]> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("select k, json from outbox where sent=3 and at < ?", new String[]{String.valueOf(before)})) {
            while (c.moveToNext()) out.add(new String[]{c.getString(0), c.getString(1)});
        }
        return out;
    }

    // send = 문자함에 없어 보낼 것 / 아니면 문자함에 있으니 내용을 지우고 열쇠만 남긴다
    synchronized void release(String k, boolean send) {
        getWritableDatabase().execSQL(send ? "update outbox set sent=0 where k=?" : "update outbox set sent=1, json='' where k=?", new Object[]{k});
    }

    // 아직 안 보낸 것(오래된 것부터). {k, json}. sms = 문자만 / 카톡만
    synchronized List<String[]> pending(int limit, boolean sms) {
        List<String[]> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("select k, json from outbox where sent=0 and k " + (sms ? "" : "not ") + "like '" + SmsReader.KEY + "%' order by at limit " + limit, null)) {
            while (c.moveToNext()) out.add(new String[]{c.getString(0), c.getString(1)});
        }
        return out;
    }

    synchronized int pendingCount() {
        try (Cursor c = getReadableDatabase().rawQuery("select count(*) from outbox where sent=0", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    // 서버가 받지 않는 줄은 2로 따로 둔다(내용은 남김). 그 줄 때문에 뒤의 메시지까지 막히지 않게(2026-12-23)
    synchronized void markBad(String k) {
        getWritableDatabase().execSQL("update outbox set sent=2 where k=?", new Object[]{k});
    }

    synchronized int badCount() {
        try (Cursor c = getReadableDatabase().rawQuery("select count(*) from outbox where sent=2", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    // 앱을 새 버전으로 바꾸면 따로 둔 줄을 한 번 더 보내 본다
    synchronized void retryBad() { getWritableDatabase().execSQL("update outbox set sent=0 where sent=2"); }

    // 보낸 것은 내용을 지우고 열쇠만 7일 남긴다(카톡이 같은 메시지를 다시 띄워도 또 넣지 않게)
    synchronized void markSent(List<String> keys) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (String k : keys) db.execSQL("update outbox set sent=1, json='' where k=?", new Object[]{k});
            db.execSQL("delete from outbox where sent=1 and at < ?", new Object[]{System.currentTimeMillis() - 7L * 24 * 3600_000});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }
}

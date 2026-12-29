package app.kakaorecord;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

// 폰 문자함의 「받은 문자」를 읽는다(2026-12-29 룡: 알림 말고 문자 원문). 읽기만 하고 지우거나 보내지 않는다.
// 짧은 문자 = content://sms, 긴 문자(LMS·MMS) = content://mms. 채팅+(RCS)처럼 문자함에 없는 것은 문자 앱의 알림에서 채운다(note → settle).
// 스위치를 켠 뒤 받은 것만. 인증번호·은행 문자는 여기서 버려 폰 안의 보낼 칸에도 남기지 않는다.
final class SmsReader {
    static final String KEY = "m:"; // 보낼 칸에서 카톡과 가르는 앞말
    // 보낸 열쇠를 7일 남기므로(Store.markSent) 그보다 짧게 되돌아본다. 늦게 나타난 문자도 놓치지 않는다
    private static final long BACK = 6L * 24 * 3600_000;
    private static final long SETTLE = 120_000; // 긴 문자가 아직 덜 받아졌을 수 있는 시간

    private static final long HOLD = 3 * 60_000;  // 알림에서 읽은 것을 문자함과 맞춰 보기 전에 기다리는 시간
    private static final long NEAR = 15 * 60_000; // 같은 문자로 볼 시각 차이
    private static int seen, dropped;

    private SmsReader() {}

    static boolean isSmsApp(Context c, String pkg) {
        return "com.samsung.android.messaging".equals(pkg) || "com.google.android.apps.messaging".equals(pkg)
                || (pkg != null && pkg.equals(android.provider.Telephony.Sms.getDefaultSmsPackage(c)));
    }

    // 문자 앱 알림 한 줄. 거를 것은 여기서 버리고, 남는 것은 가린 뒤 잡아 둔다
    static void note(Context c, String who, String body, long at) throws Exception {
        Store st = Store.get(c);
        if (!active(c) || st.smsFrom() == 0 || at < st.smsFrom()) return;
        if (SmsFilter.notText(body) || SmsFilter.blockedNote(who, body)) return;
        String b = SmsFilter.mask(body);
        String k = KEY + "n" + KakaoListener.hash(who + "\n" + at + "\n" + b);
        JSONObject r = new JSONObject();
        r.put("k", k);
        r.put("sender", who.isEmpty() ? "알 수 없음" : who);
        r.put("body", b);
        r.put("received_at", at);
        r.put("source", "note");
        st.hold(k, r.toString());
    }

    // 잡아 둔 알림 글을 문자함과 맞춰 본다. 문자함에 있으면 버리고(거른 문자도 포함), 없으면 보낸다
    private static boolean settle(Context c, Store st, long now) throws Exception {
        boolean added = false;
        for (String[] h : st.held(now - HOLD)) {
            JSONObject r = new JSONObject(h[1]);
            boolean in = inBox(c, r.getString("sender"), r.getString("body"), r.getLong("received_at"));
            st.release(h[0], !in);
            added |= !in;
        }
        return added;
    }

    private static boolean inBox(Context c, String who, String body, long at) throws Exception {
        try (Cursor q = c.getContentResolver().query(Uri.parse("content://sms/inbox"), new String[]{"address", "body"},
                "date between ? and ?", new String[]{String.valueOf(at - NEAR), String.valueOf(at + NEAR)}, null)) {
            if (q == null) throw new IllegalStateException();
            while (q.moveToNext()) if (match(who, body, q.getString(0), q.getString(1))) return true;
        }
        try (Cursor q = c.getContentResolver().query(Uri.parse("content://mms/inbox"), new String[]{"_id", "date", "sub"},
                "date between ? and ?", new String[]{String.valueOf((at - NEAR) / 1000), String.valueOf((at + NEAR) / 1000)}, null)) {
            if (q == null) throw new IllegalStateException();
            while (q.moveToNext()) {
                String t = parts(c, q.getLong(0)), sub = subject(q.getString(2));
                // 글이 없는 사진 문자는 알림에 「사진」처럼만 뜬다 → 시각이 붙어 있으면 같은 것
                if (t.isEmpty() && Math.abs(q.getLong(1) * 1000 - at) < SETTLE) return true;
                if (match(who, body, from(c, q.getLong(0)), sub + "\n" + t) || (!t.isEmpty() && match(who, body, "", t))) return true;
            }
        }
        return false;
    }

    private static boolean match(String who, String body, String address, String text) {
        String a = tail(who), b = tail(address);
        if (SmsFilter.isNumber(who) && !a.isEmpty() && !b.isEmpty() && !a.equals(b)) return false;
        return SmsFilter.same(body, SmsFilter.mask(text == null ? "" : text));
    }

    private static String tail(String n) {
        String d = n == null ? "" : n.replaceAll("[^0-9]", "");
        return d.length() > 8 ? d.substring(d.length() - 8) : d;
    }

    static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean active(Context c) { return Store.get(c).smsOn() && allowed(c); }

    // 새로 모은 것이 있으면 true
    static synchronized boolean collect(Context c) {
        if (!active(c)) return false;
        Store st = Store.get(c);
        long now = System.currentTimeMillis();
        if (st.smsFrom() == 0) st.setSmsFrom(now); // 처음 켠 때부터. 전에 받은 문자는 모으지 않는다
        long from = Math.max(st.smsFrom(), now - BACK);
        boolean added = false;
        String err = "";
        seen = dropped = 0;
        try { added |= sms(c, st, from); } catch (Exception e) { err = e.getClass().getSimpleName(); }
        try { added |= mms(c, st, from, now); } catch (Exception e) { err = e.getClass().getSimpleName(); }
        try { if (err.isEmpty()) added |= settle(c, st, now); } catch (Exception e) { err = e.getClass().getSimpleName(); }
        st.setSmsErr(err);
        st.setSmsSeen("문자함에서 본 새 문자 " + seen + "통" + (dropped > 0 ? "(저장 안 하는 문자 " + dropped + "통)" : ""));
        return added;
    }

    private static boolean sms(Context c, Store st, long from) throws Exception {
        boolean added = false;
        try (Cursor q = c.getContentResolver().query(Uri.parse("content://sms/inbox"), new String[]{"address", "body", "date", "_id"},
                "date >= ?", new String[]{String.valueOf(from)}, "date")) {
            if (q == null) throw new IllegalStateException();
            while (q.moveToNext()) added |= add(st, "s" + q.getLong(3), q.getString(0), q.getString(1), q.getLong(2));
        }
        return added;
    }

    private static boolean mms(Context c, Store st, long from, long now) throws Exception {
        boolean added = false;
        // MMS 시각은 초. 132 = 다 받아진 것(130은 아직 안 받은 알림)
        try (Cursor q = c.getContentResolver().query(Uri.parse("content://mms/inbox"), new String[]{"_id", "date", "sub"},
                "date >= ? and m_type = 132", new String[]{String.valueOf(from / 1000)}, "date")) {
            if (q == null) throw new IllegalStateException();
            while (q.moveToNext()) {
                long id = q.getLong(0), at = q.getLong(1) * 1000;
                String text = parts(c, id);
                String sub = subject(q.getString(2));
                if (text.isEmpty()) {
                    if (now - at < SETTLE) continue; // 다음 확인 때 다시
                    text = "(사진·파일만 있는 문자)";
                }
                if (!sub.isEmpty() && !text.startsWith(sub)) text = sub + "\n" + text;
                added |= add(st, "m" + id, from(c, id), text, at);
            }
        }
        return added;
    }

    private static String parts(Context c, long id) throws Exception {
        StringBuilder out = new StringBuilder();
        try (Cursor p = c.getContentResolver().query(Uri.parse("content://mms/part"), new String[]{"_id", "text", "_data"},
                "mid = ? and ct = 'text/plain'", new String[]{String.valueOf(id)}, "seq, _id")) {
            if (p == null) return "";
            while (p.moveToNext()) {
                String t = p.isNull(2) ? p.getString(1) : file(c, p.getLong(0));
                if (t == null || t.trim().isEmpty()) continue;
                if (out.length() > 0) out.append('\n');
                out.append(t.trim());
            }
        }
        return out.toString();
    }

    private static String file(Context c, long part) throws Exception {
        try (InputStream in = c.getContentResolver().openInputStream(Uri.parse("content://mms/part/" + part))) {
            if (in == null) return "";
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) buf.write(b, 0, n);
            return buf.toString(StandardCharsets.UTF_8.name());
        }
    }

    // 137 = 보낸 사람
    private static String from(Context c, long id) {
        try (Cursor a = c.getContentResolver().query(Uri.parse("content://mms/" + id + "/addr"), new String[]{"address"},
                "type = 137", null, null)) {
            String s = a != null && a.moveToFirst() ? a.getString(0) : null;
            return s == null || s.startsWith("insert-address") ? "" : s;
        }
    }

    // 제목은 UTF-8 글자가 한 바이트씩 풀려 저장되어 있을 때가 많다
    private static String subject(String s) {
        if (s == null) return "";
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) > 255) return s.trim();
        return new String(s.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8).trim();
    }

    private static boolean add(Store st, String id, String sender, String body, long at) throws Exception {
        String s = sender == null ? "" : sender.trim();
        String b = body == null ? "" : body.replace("\u0000", "").trim();
        seen++;
        if (b.isEmpty() || SmsFilter.blocked(s, b)) { dropped++; return false; }
        b = SmsFilter.mask(b);
        // 문자함 번호로 열쇠를 만든다: 가리는 규칙이 바뀐 새 판을 깔아도 같은 문자가 두 번 들어가지 않는다
        String k = KEY + KakaoListener.hash(id + "\n" + s + "\n" + at);
        JSONObject r = new JSONObject();
        r.put("k", k);
        r.put("sender", s.isEmpty() ? "알 수 없음" : s);
        r.put("body", b);
        r.put("received_at", at);
        return st.queue(k, r.toString());
    }
}

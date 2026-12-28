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
// 짧은 문자 = content://sms, 긴 문자(LMS·MMS) = content://mms. 채팅+(RCS)는 문자함에 없어 안 읽힌다.
// 스위치를 켠 뒤 받은 것만. 인증번호·은행 문자는 여기서 버려 폰 안의 보낼 칸에도 남기지 않는다.
final class SmsReader {
    static final String KEY = "m:"; // 보낼 칸에서 카톡과 가르는 앞말
    // 보낸 열쇠를 7일 남기므로(Store.markSent) 그보다 짧게 되돌아본다. 늦게 나타난 문자도 놓치지 않는다
    private static final long BACK = 6L * 24 * 3600_000;
    private static final long SETTLE = 120_000; // 긴 문자가 아직 덜 받아졌을 수 있는 시간

    private SmsReader() {}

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
        try { added |= sms(c, st, from); } catch (Exception e) { err = e.getClass().getSimpleName(); }
        try { added |= mms(c, st, from, now); } catch (Exception e) { err = e.getClass().getSimpleName(); }
        st.setSmsErr(err);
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
        if (b.isEmpty() || SmsFilter.blocked(s, b)) return false;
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

package app.kakaorecord;

import java.util.List;

// 묶음 보내기. 서버가 거절한 묶음은 반씩 나눠 보내 문제가 된 줄만 골라낸다(2026-12-23).
// 안드로이드 없이 돌아가는 순수 자바라 컴퓨터에서 시험할 수 있다.
final class Batch {
    enum Put { OK, BAD, STOP }
    interface Poster<T> { Put put(List<T> part); }
    interface Bad<T> { void put(T one); }
    static final int MAX_BAD = 5; // 하나도 저장 안 됐는데 이만큼 거절되면 서버 쪽 고장으로 보고 멈춘다

    private Batch() {}

    static <T> Put send(List<T> rows, Poster<T> p, Bad<T> bad) {
        java.util.ArrayList<T> bads = new java.util.ArrayList<>();
        int[] saved = {0};
        Put r = go(rows, p, bads, saved);
        // 저장된 줄이 하나도 없으면(한 줄뿐일 때는 빼고) 줄이 아니라 서버 탓일 수 있다 → 아무것도 치우지 않는다
        if (saved[0] == 0 && rows.size() > 1) {
            if (r == Put.STOP && bads.size() < MAX_BAD) return Put.STOP; // 끊김 · 허락 대기
            // 2026-12-25 점검: 가장 오래된 줄 MAX_BAD개가 진짜로 못 받는 줄이면 여기서 영영 멈춰, 뒤에 쌓인 멀쩡한 줄도 못 나갔다.
            // 가장 새 줄부터 몇 줄만 한 줄씩 보내 본다. 하나라도 저장되면 서버는 멀쩡한 것 → 거절된 줄만 치우고 이어서 보낸다.
            for (int i = rows.size() - 1, n = 0; i >= 0 && n < MAX_BAD && saved[0] == 0; i--) {
                T one = rows.get(i);
                if (bads.contains(one)) continue;
                n++;
                Put q = p.put(java.util.Collections.singletonList(one));
                if (q == Put.STOP) return Put.STOP;
                if (q == Put.OK) saved[0]++;
                else bads.add(one);
            }
            if (saved[0] == 0) return Put.STOP;
            r = Put.OK;
        }
        for (T b : bads) bad.put(b);
        return r;
    }

    private static <T> Put go(List<T> rows, Poster<T> p, List<T> bads, int[] saved) {
        Put r = p.put(rows);
        if (r == Put.OK) { saved[0] += rows.size(); return r; }
        if (r == Put.STOP) return r;
        if (rows.size() == 1) {
            bads.add(rows.get(0));
            return saved[0] == 0 && bads.size() >= MAX_BAD ? Put.STOP : Put.OK;
        }
        int half = rows.size() / 2;
        r = go(rows.subList(0, half), p, bads, saved);
        return r != Put.OK ? r : go(rows.subList(half, rows.size()), p, bads, saved);
    }
}

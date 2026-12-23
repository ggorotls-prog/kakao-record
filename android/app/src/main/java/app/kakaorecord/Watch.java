package app.kakaorecord;

// 알림 읽기가 멈췄는지 판단만 하는 곳(순수 자바, 컴퓨터에서 시험). 2026-12-23
final class Watch {
    static final int LIMIT = 3;                       // 15분 확인 3번(약 45분) 이어지지 않으면 멈춘 것으로 본다
    static final long AGAIN = 6 * 3600_000L;          // 알림을 지워도 6시간 안에는 또 울리지 않는다

    private Watch() {}

    static int misses(boolean on, boolean connected, int before) { return on && !connected ? before + 1 : 0; }
    static boolean healthy(boolean on, int misses) { return on && misses == 0; }
    static boolean tell(boolean on, int misses, long now, long toldAt) {
        return (!on || misses >= LIMIT) && now - toldAt >= AGAIN;
    }
}

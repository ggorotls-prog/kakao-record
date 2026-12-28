package app.kakaorecord;

// 지어낸 문자로만 시험한다. 돌리기: javac -encoding UTF-8 -d out <SmsFilter.java> <이 파일> && java -cp out app.kakaorecord.SmsFilterTest
public class SmsFilterTest {
    static int bad;

    static void drop(String from, String body) { check(SmsFilter.blocked(from, body), "버려야 함: " + body); }
    static void keep(String from, String body) { check(!SmsFilter.blocked(from, body), "남겨야 함: " + body); }
    static void mask(String body, String want) { String got = SmsFilter.mask(body); check(got.equals(want), "가림: " + body + " → " + got); }
    static void check(boolean ok, String what) { if (!ok) { bad++; System.out.println("X " + what); } }

    public static void main(String[] a) {
        drop("15990000", "[Web발신]\n인증번호 [123456]를 입력해 주세요");
        drop("0212345678", "[네이버] 인증번호 482913");
        drop("+15551234567", "Your verification code is 482913");
        drop("+15551234567", "G-482913 is your Google code");
        drop("01012345678", "OTP 번호는 123456 입니다");
        drop("15880000", "본인확인 482913 타인 노출 금지");
        drop("15889999", "안내 말씀 드립니다");
        drop("1588-9999", "안내 말씀 드립니다");
        drop("15990001", "[Web발신]\n[KB]12/29 14:03\n110**1234\n입금 50,000원\n잔액 1,250,000원");
        drop("15990001", "[Web발신]\n신한카드(1234)승인 김*룡 35,000원(일시불)12/29");
        drop("15990001", "[Web발신]\n농협 12/29 출금 완료");
        drop("0212345678", "카카오뱅크 상품 안내");
        drop("15990001", "[Web발신]\n토스 송금 안내");
        drop("01012345678", "[Web발신]\n우리은행 대출 상담");

        keep("01012345678", "내일 10시에 행사장에서 뵐게요");
        keep("+821012345678", "계약금 500,000원 입금했습니다. 국민은행이에요");
        keep("0311234567", "[Web발신]\n12/30 14시 온유 하교 시간이 바뀝니다");
        keep("0212345678", "농협 하나로마트 행사 견적 문의드립니다");
        keep("15881255", "[Web발신]\n택배가 오늘 14~16시에 도착합니다");
        keep("0311234567", "간식으로 토스트를 준비합니다");
        keep("0311234567", "hotpack 20개 준비 부탁드립니다");

        mask("국민은행 123456-01-234567 김귀룡", "국민은행 [가림] 김귀룡");
        mask("계좌 110 123 456789 입니다", "계좌 [가림] 입니다");
        mask("주민번호 900101-1234567", "주민번호 [가림]");
        mask("카드 1234 5678 9012 3456", "카드 [가림]");
        mask("현관 비밀번호는 1234# 입니다", "현관 비밀번호는 [가림] 입니다");
        mask("3명 010-1234-5678로 전화 주세요", "3명 010-1234-5678로 전화 주세요");
        mask("문의 02-123-4567, 070-1234-5678, 1588-1234", "문의 02-123-4567, 070-1234-5678, 1588-1234");
        mask("2026-12-29 14:00 ~ 2026-12-30 18:00", "2026-12-29 14:00 ~ 2026-12-30 18:00");
        mask("견적 1,250,000원 60대", "견적 1,250,000원 60대");

        System.out.println(bad == 0 ? "거르기 시험 모두 통과" : "틀린 것 " + bad + "개");
        if (bad > 0) System.exit(1);
    }
}

package app.kakaorecord;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// 문자를 폰 밖으로 내보내기 전에 거른다(순수 자바, android/test/SmsFilterTest.java로 시험). 2026-12-29
// 버리는 것: 인증번호, 은행·카드·증권 문자. 남기는 문자에서도 계좌·카드·주민번호·비밀번호 같은 값은 가린다.
// 서버 함수 sms_blocked도 같은 규칙이다. 고칠 때 둘 다 고친다.
final class SmsFilter {
    private static final int CI = Pattern.CASE_INSENSITIVE;
    private static final Pattern CODE = Pattern.compile(
            "인증\\s*(번호|코드|문자|키)|확인\\s*(번호|코드)|승인\\s*번호|보안\\s*(번호|코드)|본인\\s*확인|일회용|임시\\s*비밀번호"
            + "|(^|[^a-z])otp([^a-z]|$)|verification|one[- ]time|pass ?code|security code|login code|auth(entication|orization)? code"
            + "|(인증|코드|code)[^0-9]{0,20}[0-9]{4,8}([^0-9]|$)"
            + "|(^|[^0-9])[0-9]{4,8}[^0-9]{0,20}(인증|코드|code)", CI);
    private static final Pattern BANK = Pattern.compile(
            "은행|뱅크|뱅킹|저축|증권|캐피탈|우체국\\s*예금|카드사|카카오페이|네이버페이|페이코|토스([^트터]|$)"
            + "|(국민|신한|우리|하나|롯데|삼성|현대|비씨|농협|씨티|BC|KB|NH|IBK)\\s*(체크|신용)?카드", CI);
    private static final Pattern MONEY = Pattern.compile("입금|출금|잔액|이체|일시불|할부|승인|체크카드|신용카드|대출|상환|연체");
    private static final Pattern AMOUNT = Pattern.compile("[0-9][0-9,]*\\s*원|농협|수협|신협|새마을금고");
    private static final Pattern PERSON = Pattern.compile("01[016789][0-9]{7,8}");
    private static final Pattern WEB = Pattern.compile("\\[(Web|국제)발신\\]");
    // 은행·카드사 대표번호(아는 것만). 여기 없어도 위 낱말로 거른다
    private static final Set<String> BANK_NO = new HashSet<>(Arrays.asList((
            "15889999 15999999 16449999 15778000 15998000 15448000 15885000 15995000 15335000 15991111 15881111 15882100 "
            + "16613000 15442100 15662566 15882588 15881599 15887000 15993333 16617654 15221000 15881515 16441515 15881900 "
            + "15999000 15888801 15666000 15886200 15446200 15665050 15885050 15883388 15884477 16008585 15888585 15880079 "
            + "15881500 15888700 15776000 15776200 15888100 15884000 15881688 15447000 15889955 18001111 15994905").split(" ")));

    private static final Pattern RRN = Pattern.compile("(?<![0-9])[0-9]{6} ?- ?[1-8][0-9]{6}(?![0-9])");
    private static final Pattern CARD = Pattern.compile("(?<![0-9])[0-9]{4}[- ][0-9*]{4}[- ][0-9*]{4}[- ][0-9]{4}(?![0-9])");
    private static final Pattern NUMBERS = Pattern.compile("(?<![0-9])[0-9](?:-?[0-9]){9,18}(?![0-9])");
    private static final Pattern ACCOUNT = Pattern.compile("((?:계좌|은행|뱅크|농협|수협|신협|새마을금고|증권)[^0-9\\n]{0,15})([0-9][0-9 -]{7,20}[0-9])");
    private static final Pattern SECRET = Pattern.compile("((?:비밀번호|비번|패스워드|password)[^0-9A-Za-z\\n]{0,6})[0-9A-Za-z!@#$%^&*]{3,}", CI);
    private static final Pattern PHONE = Pattern.compile("01[016789][0-9]{7,8}|02[0-9]{7,8}|0[3-8][0-9]{8,10}|82(1[016789]|2|[3-7][0-9])[0-9]{7,8}");
    private static final String HID = "[가림]";

    private SmsFilter() {}

    // 저장하면 안 되는 문자면 true
    static boolean blocked(String sender, String body) {
        if (CODE.matcher(body).find()) return true;
        String s = sender.replaceAll("[^0-9]", "");
        if (s.startsWith("82")) s = "0" + s.substring(2);
        if (BANK_NO.contains(s)) return true;
        // 사람 휴대폰에서 온 문자는 「입금했어요」 같은 말이 있어도 남긴다(번호만 가림)
        if (PERSON.matcher(s).matches() && !WEB.matcher(body).find()) return false;
        return BANK.matcher(body).find() || (MONEY.matcher(body).find() && AMOUNT.matcher(body).find());
    }

    // 남기는 문자에서 민감한 숫자를 가린다. 전화번호는 둔다
    static String mask(String body) {
        String b = RRN.matcher(body).replaceAll(HID);
        b = CARD.matcher(b).replaceAll(HID);
        b = SECRET.matcher(b).replaceAll("$1" + HID);
        b = numbers(ACCOUNT, b, 2);
        return numbers(NUMBERS, b, 0);
    }

    private static String numbers(Pattern p, String b, int g) {
        Matcher m = p.matcher(b);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            boolean phone = PHONE.matcher(m.group(g).replaceAll("[^0-9]", "")).matches();
            String to = phone ? m.group() : (g == 0 ? "" : m.group(1)) + HID;
            m.appendReplacement(out, Matcher.quoteReplacement(to));
        }
        return m.appendTail(out).toString();
    }
}

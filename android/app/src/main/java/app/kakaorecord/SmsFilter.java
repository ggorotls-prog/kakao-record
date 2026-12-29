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
    // 누가 보냈든 버리는 인증 문자
    private static final Pattern CODE = Pattern.compile("인증\\s*(번호|코드|키)|(확인|보안|로그인)\\s*코드|승인\\s*번호|일회용\\s*(비밀\\s*)?번호|임시\\s*비밀\\s*번호|본인\\s*확인[^0-9]{0,10}[0-9]{4,8}|(^|[^a-z])otp([^a-z]|$)|verification|one[- ]time (pass|code|pin)|pass ?code|(security|login|whatsapp|auth(entication|orization)?) code", CI);
    // 업체가 보낸 문자는 이 낱말과 짧은 숫자(DIGITS)가 함께 있으면 버린다
    private static final Pattern CODE_WORD = Pattern.compile("인증|코드|(^|[^a-z])code|입력|(^|[^a-z])pin([^a-z]|$)|핀\\s*번호|log ?in|sign ?in|로그인|확인\\s*(숫자|번호)|본인\\s*확인|(비밀|보안)\\s*번호", CI);
    private static final Pattern DIGITS = Pattern.compile("(^|[^0-9])([0-9]{4,8}|[0-9]{3}[- ][0-9]{3})([^0-9]|$)", CI);
    // 업체가 보낸 은행·카드·증권 문자
    private static final Pattern BANK = Pattern.compile("은행(?!나무|잎|동|\\s*(앞|옆|건너|사거리))|뱅크|뱅킹|증권|캐피탈|우체국\\s*예금|카드사|카카오페이|네이버페이|페이코|(^|[^멘])토스([^트터]|$)|(우리|하나)카드|(국민|신한|롯데|삼성|현대|비씨|농협|씨티|BC|KB|NH|IBK)\\s*(체크|신용)?카드", CI);
    // 은행 이름이 없어도 이 낱말과 금액(AMOUNT)이 함께 있으면 버린다(「입금 50,000」처럼 「원」이 없는 꼴도)
    private static final Pattern MONEY = Pattern.compile("입금|출금|잔액|이체|일시불|할부|승인|체크카드|신용카드|대출|상환|연체|결제|누적|체결|매수|매도|명세서|한도", CI);
    private static final Pattern AMOUNT = Pattern.compile("[0-9]{1,3}(,[0-9]{3})+|[0-9]\\s*(원|만\\s*원|천\\s*만|달러)|usd|농협|수협|신협|새마을금고", CI);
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
    // 줄표·점으로 이은 긴 숫자, 띄어 쓴 계좌 꼴. 링크 안의 숫자는 둔다
    private static final Pattern NUMBERS = Pattern.compile("(?<![0-9/=])[0-9](?:[-.]?[0-9]){9,18}(?![0-9])|(?<![0-9])[0-9]{3,6} [0-9]{2,6} [0-9]{4,7}(?![0-9])");
    private static final Pattern ACCOUNT = Pattern.compile("((?:계좌|은행|뱅크|농협|수협|신협|새마을금고|증권)[^0-9\\n]{0,15})([0-9][0-9 -]{7,20}[0-9])");
    private static final Pattern SECRET = Pattern.compile("((?:비밀\\s*번호|비번|패스워드|password)[^0-9A-Za-z\\n]{0,6})(?!01[016789][- ]?[0-9]{3})[0-9A-Za-z!@#$%^&*]{3,}|((?:도어락|현관)[^0-9\\n]{0,10})[0-9]{4,}[#*]?", CI);
    private static final Pattern DATE = Pattern.compile("20[0-9]{2}[-.][0-9]{1,2}[-.][0-9]{1,2}.*");
    private static final Pattern PHONE = Pattern.compile("01[016789][0-9]{7,8}|02[0-9]{7,8}|0[3-8][0-9]{8,10}|82(1[016789]|2|[3-7][0-9])[0-9]{7,8}");
    private static final String HID = "[가림]";

    private SmsFilter() {}

    // 저장하면 안 되는 문자면 true. 애매하면 버리는 쪽(업체 문자), 사람 휴대폰에서 온 문자는 남기는 쪽
    static boolean blocked(String sender, String body) {
        if (CODE.matcher(body).find()) return true;
        String s = sender.replaceAll("[^0-9]", "");
        if (s.startsWith("82")) s = "0" + s.substring(2);
        if (BANK_NO.contains(s)) return true;
        boolean person = PERSON.matcher(s).matches();
        if ((!person || WEB.matcher(body).find()) && CODE_WORD.matcher(body).find() && DIGITS.matcher(body).find()) return true;
        // 은행은 010으로 보내지 않는다. 사람이 보낸 「입금했어요」는 남긴다(번호만 가림)
        if (person) return false;
        return BANK.matcher(body).find() || (MONEY.matcher(body).find() && AMOUNT.matcher(body).find());
    }

    // 알림에서 읽은 것: 보낸 사람이 번호면 문자함과 같게, 이름이면 업체로 보고 이름까지 넣어 본다(「KB국민은행」)
    static boolean blockedNote(String who, String body) {
        return isNumber(who) ? blocked(who, body) : blocked("", who + "\n" + body);
    }

    static boolean isNumber(String who) { return who.matches("[+0-9() -]{3,}"); }

    // 폰이 내용을 숨긴 알림, 「새 메시지 3개」 묶음은 문자가 아니다
    static boolean notText(String body) {
        return body.isEmpty() || body.matches("(?is).*(민감한 알림|sensitive notification).*|(새\\s*)?(메시지|문자)\\s*[0-9]+\\s*(개|건|통).{0,6}|[0-9]+\\s*(개|건|통)의?\\s*(새\\s*)?(메시지|문자).{0,6}|[0-9]+ new messages?");
    }

    // 알림에서 읽은 글(note)과 문자함의 글(box)이 같은 문자인가. 알림은 잘리거나 머리말이 빠질 수 있다. 둘 다 가린 뒤의 글
    static boolean same(String note, String box) {
        String a = bare(note), b = bare(box);
        if (a.equals(b)) return true;
        return Math.min(a.length(), b.length()) >= 8 && (a.contains(b) || b.contains(a));
    }

    private static String bare(String s) {
        return s.replace(HID, "").replaceAll("\\[(Web|국제)발신\\]|\\s", "").replaceAll("(…|\\.{3})$", "");
    }

    // 남기는 문자에서 민감한 숫자를 가린다. 전화번호는 둔다
    static String mask(String body) {
        String b = RRN.matcher(body).replaceAll(HID);
        b = CARD.matcher(b).replaceAll(HID);
        b = secrets(b);
        b = numbers(ACCOUNT, b, 2);
        return numbers(NUMBERS, b, 0);
    }

    private static String secrets(String b) {
        Matcher m = SECRET.matcher(b);
        StringBuffer out = new StringBuffer();
        while (m.find()) m.appendReplacement(out, Matcher.quoteReplacement((m.group(1) != null ? m.group(1) : m.group(2)) + HID));
        return m.appendTail(out).toString();
    }

    private static String numbers(Pattern p, String b, int g) {
        Matcher m = p.matcher(b);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String n = m.group(g);
            boolean keep = PHONE.matcher(n.replaceAll("[^0-9]", "")).matches() || n.matches("1[016789]-[0-9]{3,4}-[0-9]{4}") || DATE.matcher(n).matches();
            String to = keep ? m.group() : (g == 0 ? "" : m.group(1)) + HID;
            m.appendReplacement(out, Matcher.quoteReplacement(to));
        }
        return m.appendTail(out).toString();
    }
}

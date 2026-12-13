package com.effortdev.youthpolicybot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * 규칙 기반 조건 추출 (실험 4). LLM 추출과 같은 {@link PolicyConditions}를 만들고,
 * 검증·코드 변환은 똑같이 {@link PolicyFilter}가 한다.
 */
@Component
public class RuleExtractor {

    private static final Pattern DIGIT_AGE = Pattern.compile("(?<!\\d)(\\d{2})\\s?(살|세)");
    /** PolicyFilter가 지어낸 나이를 가려낼 때도 같은 패턴을 쓴다 */
    static final Pattern KOREAN_AGE = Pattern.compile(
            "(열|스물|스무|서른|마흔|쉰|예순)\\s?(하나|한|둘|두|셋|세|넷|네|다섯|여섯|일곱|여덟|아홉)?\\s?"
                    // "살/세"가 없으면 서술어나 문장 끝이 바로 붙을 때만 나이로 본다 ("서른이고" O, "서른 명" X)
                    + "(?:살|세|(?=이고|인데|이에요|이예요|이야|입니다|이라서|이라|이며|이면|임|[,.?!]|$))");
    private static final Map<String, Integer> TENS = Map.of(
            "열", 10, "스물", 20, "스무", 20, "서른", 30, "마흔", 40, "쉰", 50, "예순", 60);
    private static final Map<String, Integer> UNITS = Map.ofEntries(Map.entry("하나", 1), Map.entry("한", 1),
            Map.entry("둘", 2), Map.entry("두", 2), Map.entry("셋", 3), Map.entry("세", 3), Map.entry("넷", 4),
            Map.entry("네", 4), Map.entry("다섯", 5), Map.entry("여섯", 6), Map.entry("일곱", 7),
            Map.entry("여덟", 8), Map.entry("아홉", 9));

    // 순서대로 본다: "예비부부"·"결혼 예정"은 기혼도 미혼도 아니라 조건으로 쓰지 않는다
    private static final Pattern MARRIAGE_UNKNOWN = Pattern.compile("예비부부|결혼\\s?예정|결혼할");
    private static final Pattern SINGLE = Pattern.compile("미혼|싱글|비혼|결혼\\s?(?:은|을|도)?\\s?(?:안|않|못)");
    /** 이미 결혼한 상태만. 맨 "결혼"은 "결혼 준비", "결혼하면"처럼 상태가 아니라서 뺀다 */
    private static final Pattern MARRIED = Pattern.compile(
            "기혼|신혼부부|신혼|결혼했|결혼한(?!다)|결혼\\s?\\d+\\s?(?:년|개월)|배우자|남편|아내|와이프|부부");

    /** 직업 키워드 바로 뒤에 이 말이 오면 직업이 아니라 찾는 분야다 ("창업 지원") */
    private static final Pattern SUPPORT_WORD = Pattern.compile("^(지원|자금|대출|수당|정책)");

    private static final Pattern INCOME = Pattern.compile(
            "(연봉|연소득|연수입|월급|월소득|월수입|소득|수입)\\s*(?:이|은|는)?\\s*"
                    + "(\\d[\\d,.]*\\s*(?:억|천만|천|백만|만)?(?:\\s*\\d[\\d,.]*\\s*(?:천만|천|백만|만))?\\s*(?:원)?)");

    /** 키워드 없는 월수입: "월 200 정도 버는" (실험 11) */
    private static final Pattern MONTHLY_EARNING = Pattern.compile(
            "(월)\\s?(\\d[\\d,.]*\\s*(?:만)?\\s*(?:원)?)\\s*(?:정도|쯤|가량)?\\s*(?:버는|벌어|벌고|번다|받는|받아|받고)");

    private static final Pattern WORD = Pattern.compile("\\S+");
    /** 지운 조건 어절 바로 뒤의 이 말도 지운다 ("안양 사는데", "미혼이고"는 어절째 지워짐) */
    private static final Pattern FILLER_AFTER = Pattern.compile("사는|사는데|살고|살아요|살아|거주|거주하는|거주중|이고|인데");

    /** 주제가 되지 못하는 일반어 (구두점은 떼고 비교). */
    // ponytail: 고정 목록. 여기 없는 일반어("땡기는")는 주제로 오인한다. 문제가 되면 목록에 추가.
    private static final Set<String> GENERIC = Set.of("받을", "받을수", "수", "있는", "있는거", "수있는", "거", "것", "게",
            "뭐", "뭐가", "뭘", "뭐야", "뭐예요", "어떤", "무슨", "있어", "있어요", "있나요", "있니", "있을까", "있을까요",
            "있습니까", "정책", "정책이", "정책은", "지원", "지원이", "지원은", "혜택", "혜택이", "혜택은", "청년", "청년이",
            "청년인데", "알려줘", "알려주세요", "추천", "추천해줘", "해줘", "해주세요", "주세요", "찾아줘", "궁금해",
            "궁금해요", "저", "저는", "제가", "나", "나는", "내가", "좀", "혹시", "받을만한", "되는", "가능한", "할");
    private static final Pattern PUNCTUATION = Pattern.compile("[?!.,~]");

    private final RegionCodes regions;

    public RuleExtractor(RegionCodes regions) {
        this.regions = regions;
    }

    public PolicyConditions extract(String message) {
        return new PolicyConditions(age(message), regions.find(message), married(message), job(message),
                income(message), null);
    }

    private static @Nullable Integer age(String message) {
        Matcher digit = DIGIT_AGE.matcher(message);
        if (digit.find()) {
            return Integer.parseInt(digit.group(1));
        }
        Matcher korean = KOREAN_AGE.matcher(message);
        if (korean.find()) {
            return TENS.get(korean.group(1)) + (korean.group(2) == null ? 0 : UNITS.get(korean.group(2)));
        }
        return null;
    }

    private static @Nullable Boolean married(String message) {
        if (MARRIAGE_UNKNOWN.matcher(message).find()) {
            return null;
        }
        Matcher single = SINGLE.matcher(message);
        if (single.find()) {
            // 안전장치: 미혼 표현을 지운 나머지에 기혼 표현도 있으면 판단하지 않는다
            return MARRIED.matcher(single.replaceAll(" ")).find() ? null : false;
        }
        return MARRIED.matcher(message).find() ? true : null;
    }

    private static @Nullable String job(String message) {
        String compact = message.replaceAll("\\s", "");
        for (Map.Entry<Pattern, String> rule : PolicyFilter.JOB_RULES) {
            Matcher m = rule.getKey().matcher(compact);
            while (m.find()) {
                if (!SUPPORT_WORD.matcher(compact.substring(m.end())).find()) {
                    return m.group();
                }
            }
        }
        return null;
    }

    private static @Nullable String income(String message) {
        for (Pattern p : List.of(INCOME, MONTHLY_EARNING)) {
            Matcher m = p.matcher(message);
            if (m.find()) {
                return (m.group(1) + " " + m.group(2)).trim();
            }
        }
        return null;
    }

    /**
     * 실험 9: 규칙이 찾은 조건 표현(나이·지역·결혼·직업·소득)이 든 어절을 질문에서 지운다.
     * LLM이 질문 속 조건을 보고 자격을 판단하지 않게 하려는 것. 조건뿐인 질문은 빈 문자열이 된다.
     */
    public String stripConditions(String message) {
        return strip(message, true);
    }

    /**
     * 5단계: 주제가 있는 질문인가. 나이·지역·소득·미혼 표현과 일반어를 빼고 남는 말이 있으면 주제가 있다.
     * 신혼부부·미취업처럼 대상 자체가 분야를 말해 주는 조건(기혼, 직업)은 주제로 본다.
     */
    public boolean hasTopic(String message) {
        for (String word : strip(message, false).split("\\s+")) {
            String w = PUNCTUATION.matcher(word).replaceAll("");
            if (!w.isEmpty() && !GENERIC.contains(w)) {
                return true;
            }
        }
        return false;
    }

    /** topicalToo면 기혼·직업 표현도 지운다 (stripConditions), 아니면 남긴다 (hasTopic) */
    private String strip(String message, boolean topicalToo) {
        List<int[]> spans = new ArrayList<>();
        for (Pattern p : List.of(DIGIT_AGE, KOREAN_AGE, INCOME, MONTHLY_EARNING)) {
            addSpans(spans, p, message, false);
        }
        for (Pattern p : List.of(MARRIAGE_UNKNOWN, SINGLE)) {
            addSpans(spans, p, message, true);
        }
        if (topicalToo) {
            addSpans(spans, MARRIED, message, true);
            PolicyFilter.JOB_RULES.forEach(rule -> addSpans(spans, rule.getKey(), message, true));
        }
        String region = regions.find(message);
        List<String> regionNames = region == null ? List.of() : List.of(region.split(" "));

        List<String> words = new ArrayList<>();
        List<Boolean> drop = new ArrayList<>();
        Matcher w = WORD.matcher(message);
        while (w.find()) {
            int start = w.start();
            int end = w.end();
            words.add(w.group());
            drop.add(spans.stream().anyMatch(sp -> sp[0] < end && sp[1] > start)
                    || regionNames.stream().anyMatch(w.group()::startsWith));
        }
        List<String> kept = new ArrayList<>();
        for (int i = 0; i < words.size(); i++) {
            boolean beforeDropped = "만".equals(words.get(i)) && i + 1 < words.size() && drop.get(i + 1);
            boolean fillerAfterDropped = i > 0 && drop.get(i - 1) && FILLER_AFTER.matcher(words.get(i)).matches();
            if (drop.get(i) || beforeDropped || fillerAfterDropped) {
                drop.set(i, true);
            } else {
                kept.add(words.get(i));
            }
        }
        return String.join(" ", kept);
    }

    /** topicWord면 "창업 지원", "신혼부부 지원"처럼 뒤에 지원 말이 붙은 경우는 찾는 분야라 남긴다 */
    private static void addSpans(List<int[]> spans, Pattern pattern, String message, boolean topicWord) {
        Matcher m = pattern.matcher(message);
        while (m.find()) {
            if (!topicWord || !SUPPORT_WORD.matcher(message.substring(m.end()).replaceAll("\\s", "")).find()) {
                spans.add(new int[] {m.start(), m.end()});
            }
        }
    }
}

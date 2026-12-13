package com.effortdev.youthpolicybot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
    private static final Pattern KOREAN_AGE = Pattern.compile(
            "(열|스물|스무|서른|마흔|쉰|예순)\\s?(하나|한|둘|두|셋|세|넷|네|다섯|여섯|일곱|여덟|아홉)?\\s?(살|세)");
    private static final Map<String, Integer> TENS = Map.of(
            "열", 10, "스물", 20, "스무", 20, "서른", 30, "마흔", 40, "쉰", 50, "예순", 60);
    private static final Map<String, Integer> UNITS = Map.ofEntries(Map.entry("하나", 1), Map.entry("한", 1),
            Map.entry("둘", 2), Map.entry("두", 2), Map.entry("셋", 3), Map.entry("세", 3), Map.entry("넷", 4),
            Map.entry("네", 4), Map.entry("다섯", 5), Map.entry("여섯", 6), Map.entry("일곱", 7),
            Map.entry("여덟", 8), Map.entry("아홉", 9));

    // 순서대로 본다: "예비부부"·"결혼 예정"은 기혼도 미혼도 아니라 조건으로 쓰지 않는다
    private static final Pattern MARRIAGE_UNKNOWN = Pattern.compile("예비부부|결혼\\s?예정|결혼할");
    private static final Pattern SINGLE = Pattern.compile("미혼|싱글|비혼|결혼\\s?(안|않|못)");
    private static final Pattern MARRIED = Pattern.compile("기혼|신혼부부|신혼|결혼|배우자|남편|아내|와이프|부부");

    /** 직업 키워드 바로 뒤에 이 말이 오면 직업이 아니라 찾는 분야다 ("창업 지원") */
    private static final Pattern SUPPORT_WORD = Pattern.compile("^(지원|자금|대출|수당|정책)");

    private static final Pattern INCOME = Pattern.compile(
            "(연봉|연소득|연수입|월급|월소득|월수입|소득|수입)\\s*(?:이|은|는)?\\s*"
                    + "(\\d[\\d,.]*\\s*(?:억|천만|천|백만|만)?(?:\\s*\\d[\\d,.]*\\s*(?:천만|천|백만|만))?\\s*(?:원)?)");

    private static final Pattern WORD = Pattern.compile("\\S+");
    /** 지운 조건 어절 바로 뒤의 이 말도 지운다 ("안양 사는데", "미혼이고"는 어절째 지워짐) */
    private static final Pattern FILLER_AFTER = Pattern.compile("사는|사는데|살고|살아요|살아|거주|거주하는|거주중|이고|인데");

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
        if (SINGLE.matcher(message).find()) {
            return false;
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
        Matcher m = INCOME.matcher(message);
        return m.find() ? (m.group(1) + " " + m.group(2)).trim() : null;
    }

    /**
     * 실험 9: 규칙이 찾은 조건 표현(나이·지역·결혼·직업·소득)이 든 어절을 질문에서 지운다.
     * LLM이 질문 속 조건을 보고 자격을 판단하지 않게 하려는 것. 조건뿐인 질문은 빈 문자열이 된다.
     */
    public String stripConditions(String message) {
        List<int[]> spans = new ArrayList<>();
        for (Pattern p : List.of(DIGIT_AGE, KOREAN_AGE, INCOME)) {
            addSpans(spans, p, message, false);
        }
        for (Pattern p : List.of(MARRIAGE_UNKNOWN, SINGLE, MARRIED)) {
            addSpans(spans, p, message, true);
        }
        PolicyFilter.JOB_RULES.forEach(rule -> addSpans(spans, rule.getKey(), message, true));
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

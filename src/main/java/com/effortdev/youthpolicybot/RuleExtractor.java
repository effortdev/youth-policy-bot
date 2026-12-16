package com.effortdev.youthpolicybot;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.springframework.core.io.ClassPathResource;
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

    private final RegionCodes regions;

    private static final String TOPIC_WORDS = "topic-words.txt";
    /** 한 글자 주제어 뒤에 올 수 있는 조사 */
    private static final String PARTICLES = "이|가|을|를|은|는|도|에|으로|로";

    /** 두 글자 이상 주제어 (부분 일치) */
    private final Set<String> topicWords;
    /** 한 글자 주제어 (어절 단위 일치) */
    private final Pattern singleCharTopic;
    /** 띄어 쓴 주제 표현 ("가게_차리": _ 자리에 공백이 있어도 없어도 일치). 키는 사전에 적힌 형태 */
    private final Map<String, Pattern> phraseTopics;
    /** 확인용 단어 (실험 13): "헬스=운동,체육,피트니스". 정책 쪽 말이 사용자 말과 다를 때만 적는다 */
    private final Map<String, List<String>> checkWords;

    /** 질문에서 찾은 주제어(word: 질문에 쓰인 그대로)와 그 확인용 단어 */
    public record TopicTerm(String word, List<String> checks) {
    }

    public RuleExtractor(RegionCodes regions) {
        this.regions = regions;
        List<String> tokens = loadTopicWords();
        this.checkWords = tokens.stream().filter(t -> t.contains("="))
                .collect(Collectors.toUnmodifiableMap(t -> t.substring(0, t.indexOf('=')),
                        t -> List.of(t.substring(t.indexOf('=') + 1).split(","))));
        List<String> words = tokens.stream().map(t -> t.contains("=") ? t.substring(0, t.indexOf('=')) : t).toList();
        this.topicWords = Set.copyOf(words.stream().filter(w -> w.length() > 1 && !w.contains("_")).toList());
        this.phraseTopics = words.stream().filter(w -> w.contains("_"))
                .collect(Collectors.toUnmodifiableMap(w -> w, w -> Pattern.compile(w.replace("_", "\\s*"))));
        this.singleCharTopic = singleChar(words.stream().filter(w -> w.length() == 1).toList());
    }

    /** 한 글자 단어는 어절 단위로만 (앞: 문장 시작·공백 등, 뒤: 문장 끝·공백·조사). "모집"의 "집"은 아니다 */
    private static Pattern singleChar(List<String> words) {
        return Pattern.compile("(?<![가-힣A-Za-z0-9])(?:" + (words.isEmpty() ? "(?!)" : String.join("|", words))
                + ")(?=$|[\\s?!.,~]|" + PARTICLES + ")");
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
     * 주제가 있는 질문인가 (5단계, 12/14 사전 방식). 나이·지역·소득·미혼 표현을 지운 문장에
     * 주제어 사전(topic-words.txt)의 단어가 있으면 주제가 있다. 신혼부부·미취업처럼 대상 자체가
     * 분야를 말해 주는 조건(기혼, 직업)도 주제로 본다.
     */
    public boolean hasTopic(String message) {
        String rest = strip(message, false);
        return topicWords.stream().anyMatch(rest::contains)
                || singleCharTopic.matcher(rest).find()
                || phraseTopics.values().stream().anyMatch(p -> p.matcher(rest).find())
                || MARRIED.matcher(rest).find()
                || PolicyFilter.JOB_RULES.stream().anyMatch(rule -> rule.getKey().matcher(rest.replaceAll("\\s", "")).find());
    }

    /** 실험 13: 질문에 걸린 사전 주제어. 직업·기혼 규칙으로만 잡힌 주제는 넣지 않는다 (확인할 단어가 없다) */
    public List<TopicTerm> topicTerms(String message) {
        String rest = strip(message, false);
        List<TopicTerm> terms = new ArrayList<>();
        topicWords.stream().filter(rest::contains).sorted(Comparator.comparingInt(rest::indexOf))
                .forEach(w -> terms.add(term(w, w)));
        Matcher single = singleCharTopic.matcher(rest);
        while (single.find()) {
            terms.add(term(single.group(), single.group()));
        }
        phraseTopics.forEach((key, p) -> {
            Matcher m = p.matcher(rest);
            if (m.find()) {
                terms.add(term(m.group(), key));
            }
        });
        return List.copyOf(terms);
    }

    private TopicTerm term(String word, String key) {
        return new TopicTerm(word, checkWords.getOrDefault(key, List.of()));
    }

    /** 실험 13: 검색 문장 뒤에 확인용 단어를 붙인다 ("헬스"가 임베딩에서 "건강"에 더 가까워서) */
    public String expand(String query) {
        List<String> extra = topicTerms(query).stream().flatMap(t -> t.checks().stream()).distinct().toList();
        return extra.isEmpty() ? query : query + " " + String.join(" ", extra);
    }

    /** 텍스트에 주제어나 확인용 단어가 하나라도 있는가. 한 글자 단어는 hasTopic과 같은 경계 규칙 */
    public static boolean mentions(String text, List<TopicTerm> terms) {
        return terms.stream().flatMap(t -> Stream.concat(Stream.of(t.word()), t.checks().stream()))
                .anyMatch(w -> w.length() == 1 ? singleChar(List.of(w)).matcher(text).find() : text.contains(w));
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

    private static List<String> loadTopicWords() {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new ClassPathResource(TOPIC_WORDS).getInputStream(), StandardCharsets.UTF_8))) {
            return reader.lines().map(line -> line.replaceAll("#.*", "").strip()).filter(line -> !line.isEmpty())
                    .flatMap(line -> Arrays.stream(line.split("\\s+"))).toList();
        } catch (IOException e) {
            throw new UncheckedIOException("주제어 사전을 읽지 못했습니다: " + TOPIC_WORDS, e);
        }
    }
}

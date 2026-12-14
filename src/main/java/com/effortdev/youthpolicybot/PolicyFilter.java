package com.effortdev.youthpolicybot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * 검증을 통과한 조건만 담은 SQL 필터 입력. 사용자가 말한 조건만, 확실할 때만 쓴다.
 * invented: 질문에 없는데 LLM이 채운 필드 (실험 3의 "지어낸 조건").
 * notes: 사용자가 말했지만 쓰지 못한 조건 (애매함·해석 불가) — 답변에 함께 보여준다.
 */
public record PolicyFilter(
        @Nullable Integer age,
        List<String> regionPatterns,
        @Nullable String regionLabel,
        @Nullable Boolean married,
        @Nullable String jobCode,
        @Nullable Integer income,
        @Nullable String topic,
        List<String> notes,
        List<String> invented) {

    /** 사용자가 말한 시군구 코드 (시도 전체 "41000"·"30%"는 빼고). 시도만 말했으면 비어 있다 */
    public List<String> cityCodes() {
        return regionPatterns.stream().filter(p -> !p.endsWith("000") && !p.contains("%")).toList();
    }

    private static final int MIN_AGE = 15;
    private static final int MAX_AGE = 60;
    private static final Pattern MARRIAGE_WORD = Pattern.compile("기혼|결혼|신혼|미혼|싱글|배우자|아내|남편|와이프|부부");
    private static final Pattern AMOUNT = Pattern.compile("(\\d+(?:\\.\\d+)?)(억|천만|천|백만|만)?");
    private static final Map<String, Integer> AMOUNT_UNITS = Map.of("억", 10000, "천만", 1000, "천", 1000, "백만", 100, "만", 1);

    /** 앞에서부터 처음 맞는 규칙을 쓴다 ("미취업"이 "취업"보다 먼저). */
    static final List<Map.Entry<Pattern, String>> JOB_RULES = List.of(
            Map.entry(Pattern.compile("미취업|구직|취준|취업준비|무직|백수|실업"), "0013003"),
            Map.entry(Pattern.compile("일용"), "0013005"),
            Map.entry(Pattern.compile("단기|알바|아르바이트"), "0013007"),
            Map.entry(Pattern.compile("자영업|사업자|(가게|카페)(를|을)?(하는|하고|해요|운영)"), "0013002"),
            Map.entry(Pattern.compile("프리랜서"), "0013004"),
            Map.entry(Pattern.compile("창업"), "0013006"),
            Map.entry(Pattern.compile("농사|농업|영농|귀농|어업"), "0013008"),
            Map.entry(Pattern.compile("재직|직장|회사원|회사다니|근로자|직원"), "0013001"));
    private static final Map<String, String> JOB_NAMES = Map.of(
            "0013001", "재직자", "0013002", "자영업자", "0013003", "미취업자", "0013004", "프리랜서",
            "0013005", "일용근로자", "0013006", "(예비)창업자", "0013007", "단기근로자", "0013008", "영농종사자");

    public static PolicyFilter from(PolicyConditions c, String message, RegionCodes regions) {
        List<String> notes = new ArrayList<>();
        List<String> invented = new ArrayList<>();

        Integer age = null;
        if (c.age() != null) {
            if (!ageMentioned(c.age(), message)) {
                invented.add("age");
            } else if (c.age() < MIN_AGE || c.age() > MAX_AGE) {
                notes.add("나이 " + c.age() + "세는 청년정책 범위 밖이라 쓰지 않았어요");
            } else {
                age = c.age();
            }
        }

        List<String> regionPatterns = List.of();
        String regionLabel = null;
        if (present(c.region())) {
            if (!mentioned(c.region(), message)) {
                invented.add("region");
            } else {
                RegionCodes.Resolution r = regions.resolve(c.region());
                if (r.problem() != null) {
                    notes.add(r.problem());
                } else {
                    regionPatterns = r.patterns();
                    regionLabel = r.label();
                }
            }
        }

        Boolean married = null;
        if (c.married() != null) {
            if (MARRIAGE_WORD.matcher(message).find()) {
                married = c.married();
            } else {
                invented.add("married");
            }
        }

        String jobCode = null;
        if (present(c.job())) {
            if (!mentioned(c.job(), message)) {
                invented.add("job");
            } else {
                jobCode = jobCode(c.job());
                if (jobCode == null) {
                    notes.add("'" + c.job() + "'은(는) 취업 상태 조건으로 쓰지 않아요");
                }
            }
        }

        Integer income = null;
        if (present(c.income())) {
            if (!mentioned(c.income(), message)) {
                invented.add("income");
            } else {
                income = annualIncome(c.income());
                if (income == null) {
                    notes.add("소득 '" + c.income() + "'을(를) 금액으로 해석하지 못했어요");
                }
            }
        }

        return new PolicyFilter(age, regionPatterns, regionLabel, married, jobCode, income, c.topic(),
                List.copyOf(notes), List.copyOf(invented));
    }

    /** "29세 · 경기도 안양시 · 미취업자" (+ 확인하지 못한 조건) */
    public String understood() {
        List<String> parts = new ArrayList<>();
        if (age != null) {
            parts.add(age + "세");
        }
        if (regionLabel != null) {
            parts.add(regionLabel);
        }
        if (jobCode != null) {
            parts.add(JOB_NAMES.get(jobCode));
        }
        if (married != null) {
            parts.add(married ? "기혼" : "미혼");
        }
        if (income != null) {
            parts.add("연소득 " + income + "만 원");
        }
        String text = parts.isEmpty() ? "조건 없음" : String.join(" · ", parts);
        return notes.isEmpty() ? text : text + " (확인하지 못한 조건: " + String.join(", ", notes) + ")";
    }

    private static boolean ageMentioned(int age, String message) {
        return Pattern.compile("(?<!\\d)" + age + "(?!\\d)").matcher(message).find()
                || RuleExtractor.KOREAN_AGE.matcher(message).find();
    }

    /** 원문 표현의 각 단어가 질문에 있는지. 끝 글자(시·도·자 등)가 붙거나 빠진 차이는 허용한다. */
    private static boolean mentioned(String raw, String message) {
        String compactMessage = message.replaceAll("\\s", "");
        for (String token : raw.trim().split("\\s+")) {
            boolean found = compactMessage.contains(token)
                    || (token.length() > 2 && compactMessage.contains(token.substring(0, token.length() - 1)));
            if (!found) {
                return false;
            }
        }
        return true;
    }

    private static @Nullable String jobCode(String job) {
        String compact = job.replaceAll("\\s", "");
        return JOB_RULES.stream().filter(rule -> rule.getKey().matcher(compact).find())
                .map(Map.Entry::getValue).findFirst().orElse(null);
    }

    /** 연 소득(만 원). 단위가 없으면 만 원으로 보고, "월"이 있으면 12를 곱한다. */
    // ponytail: 단순 정규식. "월 250, 연 3000"처럼 두 금액이 섞이면 합산된다. 평가에서 문제가 되면 보강.
    private static @Nullable Integer annualIncome(String income) {
        String compact = income.replaceAll("[\\s,]", "");
        Matcher m = AMOUNT.matcher(compact);
        double total = 0;
        boolean found = false;
        while (m.find()) {
            double value = Double.parseDouble(m.group(1));
            total += m.group(2) == null ? (value >= 100_000 ? value / 10_000 : value) : value * AMOUNT_UNITS.get(m.group(2));
            found = true;
        }
        if (!found) {
            return null;
        }
        if (compact.contains("월") || compact.contains("한달")) {
            total *= 12;
        }
        int result = (int) Math.round(total);
        return result > 0 && result <= 100_000 ? result : null;
    }

    private static boolean present(@Nullable String s) {
        return s != null && !s.isBlank();
    }
}

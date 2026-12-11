package com.effortdev.youthpolicybot;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/** 온통청년 원본 정책 JSON → {@link Policy}. 규칙: docs/data-analysis.md §10, docs/codes.md */
@Component
public class PolicyNormalizer {

    public record Warning(String field, String value) {
    }

    public record Result(Policy policy, List<String> zipCodes, List<Warning> warnings) {
    }

    private static final DateTimeFormatter YMD = DateTimeFormatter.BASIC_ISO_DATE;
    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Pattern APLY_YMD = Pattern.compile("(\\d{8})\\s*~\\s*(\\d{8})");
    private static final Pattern ZIP = Pattern.compile("\\d{5}");

    private static final Map<String, Set<String>> FILTER_CODES = Map.of(
            "mrgSttsCd", Set.of("0055001", "0055002", "0055003"),
            "earnCndSeCd", Set.of("0043001", "0043002", "0043003"),
            "aplyPrdSeCd", Set.of("0057001", "0057002", "0057003"));

    /** 대분류: 코드정의서 표기 + 실제로 오는 새 표기 (키는 가운뎃점·공백 제거) */
    private static final Map<String, String> LCLSF = Map.of(
            "일자리", "일자리",
            "주거", "주거",
            "교육", "교육",
            "교육직업훈련", "교육",
            "복지문화", "복지문화",
            "금융복지문화", "복지문화",
            "참여권리", "참여권리",
            "참여기반", "참여권리");

    /** 중분류: 코드정의서 17개 + 실제로 오는 다른 표기 */
    private static final Map<String, String> MCLSF = Stream.concat(
            Stream.of("취업", "재직자", "창업", "주택 및 거주지", "기숙사", "전월세 및 주거급여 지원", "미래역량강화",
                    "교육비지원", "온라인교육", "취약계층 및 금융지원", "건강", "예술인지원", "문화활동", "청년참여",
                    "정책인프라구축", "청년국제교류", "권익보호").map(name -> Map.entry(key(name), name)),
            Stream.of(Map.entry("문화활동및생활지원", "문화활동"), Map.entry("온오프라인교육", "온라인교육")))
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));

    public Result normalize(JsonNode raw) {
        List<Warning> warnings = new ArrayList<>();
        Function<String, String> s = field -> text(raw, field);

        Integer minAge = integer(raw, "sprtTrgtMinAge", warnings);
        Integer maxAge = integer(raw, "sprtTrgtMaxAge", warnings);
        // 0, 1 이하 하한과 0, 99 이상 상한은 "제한 없음"
        if (minAge != null && minAge <= 1) {
            minAge = null;
        }
        if (maxAge != null && (maxAge == 0 || maxAge >= 99)) {
            maxAge = null;
        }

        String earnCode = code(raw, "earnCndSeCd", warnings);
        boolean annual = Policy.EARN_ANNUAL.equals(earnCode);
        Integer earnMin = annual ? positive(integer(raw, "earnMinAmt", warnings)) : null;
        Integer earnMax = annual ? positive(integer(raw, "earnMaxAmt", warnings)) : null;

        LocalDate[] aply = applyPeriod(s.apply("aplyYmd"), warnings);
        String[] categories = categories(s.apply("lclsfNm"), s.apply("mclsfNm"), warnings);

        Policy policy = new Policy(
                s.apply("plcyNo"), s.apply("plcyNm"), s.apply("plcyKywdNm"),
                s.apply("lclsfNm"), s.apply("mclsfNm"), categories[0], categories[1],
                s.apply("plcyExplnCn"), s.apply("plcySprtCn"), s.apply("addAplyQlfcCndCn"), s.apply("ptcpPrpTrgtCn"),
                minAge, maxAge, s.apply("sprtTrgtAgeLmtYn"),
                earnCode, earnMin, earnMax, s.apply("earnEtcCn"),
                code(raw, "mrgSttsCd", warnings), code(raw, "aplyPrdSeCd", warnings), aply[0], aply[1],
                ymd(raw, "bizPrdBgngYmd", warnings), ymd(raw, "bizPrdEndYmd", warnings),
                s.apply("jobCd"), s.apply("schoolCd"), s.apply("sbizCd"), s.apply("plcyMajorCd"),
                s.apply("sprvsnInstCdNm"), s.apply("operInstCdNm"),
                s.apply("plcyAplyMthdCn"), s.apply("sbmsnDcmntCn"), s.apply("srngMthdCn"), s.apply("etcMttrCn"),
                s.apply("aplyUrlAddr"), s.apply("refUrlAddr1"), s.apply("refUrlAddr2"),
                dateTime(raw, "frstRegDt", warnings), dateTime(raw, "lastMdfcnDt", warnings),
                raw.toString());
        return new Result(policy, zipCodes(s.apply("zipCd"), warnings), List.copyOf(warnings));
    }

    /** 공백만 있는 값도 null */
    private static String text(JsonNode raw, String field) {
        JsonNode node = raw.path(field);
        if (node.isMissingNode() || node.isNull()) {
            return null;
        }
        String value = node.asString().strip();
        return value.isEmpty() ? null : value;
    }

    private static Integer integer(JsonNode raw, String field, List<Warning> warnings) {
        String value = text(raw, field);
        if (value == null) {
            return null;
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException e) {
            warnings.add(new Warning(field, value));
            return null;
        }
    }

    private static Integer positive(Integer value) {
        return value != null && value > 0 ? value : null;
    }

    private static String code(JsonNode raw, String field, List<Warning> warnings) {
        String value = text(raw, field);
        if (value != null && !FILTER_CODES.get(field).contains(value)) {
            warnings.add(new Warning(field, value));
        }
        return value;
    }

    private static LocalDate ymd(JsonNode raw, String field, List<Warning> warnings) {
        String value = text(raw, field);
        return value == null ? null : parseYmd(field, value, warnings);
    }

    private static LocalDate parseYmd(String field, String value, List<Warning> warnings) {
        try {
            return LocalDate.parse(value, YMD);
        } catch (DateTimeParseException e) {
            warnings.add(new Warning(field, value));
            return null;
        }
    }

    private static LocalDateTime dateTime(JsonNode raw, String field, List<Warning> warnings) {
        String value = text(raw, field);
        if (value == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(value, DT);
        } catch (DateTimeParseException e) {
            warnings.add(new Warning(field, value));
            return null;
        }
    }

    private static LocalDate[] applyPeriod(String value, List<Warning> warnings) {
        if (value == null) {
            return new LocalDate[] {null, null};
        }
        Matcher m = APLY_YMD.matcher(value);
        if (!m.matches()) {
            warnings.add(new Warning("aplyYmd", value));
            return new LocalDate[] {null, null};
        }
        return new LocalDate[] {parseYmd("aplyYmd", m.group(1), warnings), parseYmd("aplyYmd", m.group(2), warnings)};
    }

    /** (대분류, 중분류)를 같은 순서끼리 쌍으로 정규화하고 쌍 단위로 중복 제거. [대분류, 중분류] 반환 */
    private static String[] categories(String lclsfRaw, String mclsfRaw, List<Warning> warnings) {
        List<String> l = split(lclsfRaw).stream().map(v -> standardName(LCLSF, "lclsfNm", v, warnings)).toList();
        List<String> m = split(mclsfRaw).stream().map(v -> standardName(MCLSF, "mclsfNm", v, warnings)).toList();
        if (l.size() == m.size()) {
            Set<List<String>> pairs = new LinkedHashSet<>();
            for (int i = 0; i < l.size(); i++) {
                pairs.add(List.of(l.get(i), m.get(i)));
            }
            l = pairs.stream().map(List::getFirst).toList();
            m = pairs.stream().map(List::getLast).toList();
        } else {
            warnings.add(new Warning("lclsfNm/mclsfNm 개수 불일치", lclsfRaw + " / " + mclsfRaw));
            l = l.stream().distinct().toList();
            m = m.stream().distinct().toList();
        }
        return new String[] {joinOrNull(l), joinOrNull(m)};
    }

    private static String standardName(Map<String, String> table, String field, String value, List<Warning> warnings) {
        String standard = table.get(key(value));
        if (standard == null) {
            warnings.add(new Warning(field, value));
            return value;
        }
        return standard;
    }

    /** 비교용 키: 가운뎃점 4종(･ ・ · ㆍ)과 공백 제거 */
    private static String key(String name) {
        return name.replaceAll("[\\s\\uFF65\\u30FB\\u00B7\\u318D]", "");
    }

    private static List<String> zipCodes(String value, List<Warning> warnings) {
        List<String> codes = new ArrayList<>();
        for (String code : split(value)) {
            if (ZIP.matcher(code).matches()) {
                codes.add(code);
            } else {
                warnings.add(new Warning("zipCd", code));
            }
        }
        return codes.stream().distinct().toList();
    }

    private static List<String> split(String value) {
        if (value == null) {
            return List.of();
        }
        return Arrays.stream(value.split(",")).map(String::strip).filter(v -> !v.isEmpty()).toList();
    }

    private static String joinOrNull(List<String> values) {
        return values.isEmpty() ? null : String.join(",", values);
    }
}

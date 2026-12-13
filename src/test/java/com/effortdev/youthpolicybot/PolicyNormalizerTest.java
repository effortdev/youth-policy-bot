package com.effortdev.youthpolicybot;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 정규화 규칙 (docs/data-analysis.md §10). DB·Ollama 없이 실행된다. */
class PolicyNormalizerTest {

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final PolicyNormalizer normalizer = new PolicyNormalizer();

    private PolicyNormalizer.Result normalize(Map<String, String> fields) {
        Map<String, String> raw = new HashMap<>(Map.of("plcyNo", "P1", "plcyNm", "테스트 정책"));
        raw.putAll(fields);
        return normalizer.normalize(mapper.valueToTree(raw));
    }

    private Policy policy(Map<String, String> fields) {
        return normalize(fields).policy();
    }

    @Test
    void blankAndWhitespaceOnlyValuesBecomeNullWithoutWarning() {
        PolicyNormalizer.Result r = normalize(Map.of("bizPrdBgngYmd", "        ", "operInstCdNm", " ", "earnEtcCn", ""));

        assertThat(r.policy().bizPrdBgngYmd()).isNull();
        assertThat(r.policy().operInstCdNm()).isNull();
        assertThat(r.policy().earnEtcCn()).isNull();
        assertThat(r.warnings()).isEmpty();
    }

    @Test
    void ageBoundsBecomeNullWhenTheyMeanNoLimit() {
        assertAge("0", "0", null, null);
        assertAge("19", "39", 19, 39);
        assertAge("0", "39", null, 39);
        assertAge("1", "99", null, null);
        assertAge("0", "100", null, null);
        assertAge("", "", null, null);
        assertAge("19", "100", 19, null);
    }

    private void assertAge(String min, String max, Integer expectedMin, Integer expectedMax) {
        Policy p = policy(Map.of("sprtTrgtMinAge", min, "sprtTrgtMaxAge", max));
        assertThat(p.minAge()).as("min %s~%s", min, max).isEqualTo(expectedMin);
        assertThat(p.maxAge()).as("max %s~%s", min, max).isEqualTo(expectedMax);
    }

    @Test
    void earnMaxAmountIsKeptOnlyForAnnualIncomeCode() {
        assertThat(policy(Map.of("earnCndSeCd", "0043002", "earnMaxAmt", "5000")).earnMaxAmt()).isEqualTo(5000);
        assertThat(policy(Map.of("earnCndSeCd", "0043001", "earnMaxAmt", "0")).earnMaxAmt()).isNull();
        assertThat(policy(Map.of("earnCndSeCd", "0043003", "earnMaxAmt", "0")).earnMaxAmt()).isNull();
    }

    @Test
    void etcIncomeConditionIsAlwaysInEmbeddingText() {
        Policy withText = policy(Map.of("earnCndSeCd", "0043003", "earnMaxAmt", "0", "earnEtcCn", "기준중위소득 48% 이하"));
        Policy withoutText = policy(Map.of("earnCndSeCd", "0043003", "earnMaxAmt", "0"));

        assertThat(withText.embeddingText()).contains("소득: 기준중위소득 48% 이하");
        assertThat(withoutText.embeddingText()).contains("소득: 소득 조건 있음");
        assertThat(policy(Map.of("earnCndSeCd", "0043002", "earnMaxAmt", "5000")).embeddingText())
                .contains("소득: 연소득 5000만 원 이하");
    }

    @Test
    void coreTextKeepsOnlyKeyFieldsWithoutLinks() {
        Policy p = policy(Map.of("plcyNm", "테스트 정책", "plcySprtCn", "가".repeat(450), "plcyExplnCn", "설명문",
                "aplyUrlAddr", "https://apply.example", "earnCndSeCd", "0043002", "earnMaxAmt", "5000",
                "earnEtcCn", "중위소득 150% 이하", "aplyPrdSeCd", "0057001", "aplyYmd", "20260119 ~ 20260209"));

        assertThat(p.coreText(null, false)).startsWith("## 테스트 정책")
                .contains("지원내용: " + "가".repeat(400) + "…").contains("나이: ")
                .contains("소득: 연소득 5000만 원 이하\n").contains("소득 조건 원문: 중위소득 150% 이하")
                .contains("신청기간: 기간 2026-01-19~2026-02-09")
                .doesNotContain("설명문").doesNotContain("https://").doesNotContain("등록 기관").doesNotContain("※");
        assertThat(policy(Map.of("aplyPrdSeCd", "0057002", "earnCndSeCd", "0043001")).coreText(null, false))
                .contains("신청기간: 상시").contains("소득: 무관").doesNotContain("소득 조건 원문");
    }

    @Test
    void coreTextAddsRegistrarAndRegionWarningOnlyWhenAsked() {
        Policy p = policy(Map.of("plcyNm", "귀환 정책"));

        assertThat(p.coreText("대구광역시", false)).contains("등록 기관: 대구광역시").doesNotContain("※");
        assertThat(p.coreText("대구광역시", true)).endsWith(
                "등록 기관: 대구광역시\n※ 거주지와 등록 지역이 다름: 해당 지역으로 이주·귀환하는 경우 대상일 수 있음");
    }

    @Test
    void annualIncomeKeepsMinAmountAndNeverDropsTheIncomeLine() {
        Policy range = policy(Map.of("earnCndSeCd", "0043002", "earnMinAmt", "1000", "earnMaxAmt", "5000"));
        Policy minOnly = policy(Map.of("earnCndSeCd", "0043002", "earnMinAmt", "1000", "earnMaxAmt", "0"));
        Policy noAmount = policy(Map.of("earnCndSeCd", "0043002", "earnMinAmt", "0", "earnMaxAmt", "0"));

        assertThat(range.earnMinAmt()).isEqualTo(1000);
        assertThat(policy(Map.of("earnCndSeCd", "0043001", "earnMinAmt", "1000")).earnMinAmt()).isNull();
        assertThat(range.embeddingText()).contains("소득: 연소득 1000만~5000만 원");
        assertThat(minOnly.embeddingText()).contains("소득: 연소득 1000만 원 이상");
        assertThat(noAmount.embeddingText()).contains("소득: 소득 조건 있음 (세부 내용 확인 필요)");
    }

    @Test
    void applyPeriodIsSplitIntoTwoDates() {
        Policy p = policy(Map.of("aplyPrdSeCd", "0057001", "aplyYmd", "20260119 ~ 20260209"));

        assertThat(p.aplyBgngYmd()).isEqualTo(LocalDate.of(2026, 1, 19));
        assertThat(p.aplyEndYmd()).isEqualTo(LocalDate.of(2026, 2, 9));
        assertThat(p.embeddingText()).contains("신청기간: 2026-01-19~2026-02-09");
    }

    @Test
    void unknownApplyPeriodFormatWarns() {
        PolicyNormalizer.Result r = normalize(Map.of("aplyYmd", "2026.01.19"));

        assertThat(r.policy().aplyBgngYmd()).isNull();
        assertThat(r.warnings()).containsExactly(new PolicyNormalizer.Warning("aplyYmd", "2026.01.19"));
    }

    @Test
    void closedAndAlwaysOpenPeriodsAreDescribed() {
        assertThat(policy(Map.of("aplyPrdSeCd", "0057003")).embeddingText()).contains("신청기간: 마감");
        assertThat(policy(Map.of("aplyPrdSeCd", "0057002")).embeddingText()).contains("신청기간: 상시");
    }

    @Test
    void categoriesAreNormalizedAsPairsAndDeduplicated() {
        Policy p = policy(Map.of(
                "lclsfNm", "일자리,일자리,교육･직업훈련",
                "mclsfNm", "취업,취업,온·오프라인교육 "));

        assertThat(p.lclsfNm()).isEqualTo("일자리,교육");
        assertThat(p.mclsfNm()).isEqualTo("취업,온라인교육");
        assertThat(p.lclsfNmRaw()).isEqualTo("일자리,일자리,교육･직업훈련");
    }

    @Test
    void sameMajorCategoryWithDifferentSubcategoriesIsKept() {
        Policy p = policy(Map.of("lclsfNm", "일자리,일자리", "mclsfNm", "취업,창업"));

        assertThat(p.lclsfNm()).isEqualTo("일자리,일자리");
        assertThat(p.mclsfNm()).isEqualTo("취업,창업");
    }

    @Test
    void oldAndNewCategoryNamesMapToCodeTableNames() {
        assertThat(policy(Map.of("lclsfNm", "금융･복지･문화", "mclsfNm", "문화활동 및 생활지원")).lclsfNm()).isEqualTo("복지문화");
        assertThat(policy(Map.of("lclsfNm", "참여･기반", "mclsfNm", "청년참여")).lclsfNm()).isEqualTo("참여권리");
        assertThat(policy(Map.of("lclsfNm", "참여권리", "mclsfNm", "청년참여")).lclsfNm()).isEqualTo("참여권리");
    }

    @Test
    void unknownCategoryIsKeptAndWarned() {
        PolicyNormalizer.Result r = normalize(Map.of("lclsfNm", "신규분류", "mclsfNm", "취업"));

        assertThat(r.policy().lclsfNm()).isEqualTo("신규분류");
        assertThat(r.warnings()).containsExactly(new PolicyNormalizer.Warning("lclsfNm", "신규분류"));
    }

    @Test
    void zipCodesAreSplitAndInvalidOnesWarned() {
        PolicyNormalizer.Result r = normalize(Map.of("zipCd", "11680, 11000,abc,11680"));

        assertThat(r.zipCodes()).isEqualTo(List.of("11680", "11000"));
        assertThat(r.warnings()).containsExactly(new PolicyNormalizer.Warning("zipCd", "abc"));
    }

    @Test
    void unknownFilterCodeWarns() {
        PolicyNormalizer.Result r = normalize(Map.of("mrgSttsCd", "0055009"));

        assertThat(r.warnings()).containsExactly(new PolicyNormalizer.Warning("mrgSttsCd", "0055009"));
    }

    @Test
    void embeddingTextSkipsEmptyLinesAndStatesNoAgeLimit() {
        Policy p = policy(Map.of("plcyExplnCn", "설명입니다", "sprtTrgtMinAge", "0", "sprtTrgtMaxAge", "0",
                "mrgSttsCd", "0055003"));

        assertThat(p.embeddingText()).isEqualTo("## 테스트 정책\n설명: 설명입니다\n나이: 제한 없음");
    }

    @Test
    void registrationTimestampsAreParsed() {
        Policy p = policy(Map.of("lastMdfcnDt", "2026-12-04 11:27:25"));

        assertThat(p.lastMdfcnDt()).isEqualTo(java.time.LocalDateTime.of(2026, 12, 4, 11, 27, 25));
    }
}

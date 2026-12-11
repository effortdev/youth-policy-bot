package com.effortdev.youthpolicybot;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.ai.converter.BeanOutputConverter;

class PolicyFilterTest {

    private static final RegionCodes REGIONS = new RegionCodes();

    private static PolicyFilter filter(String message, Integer age, String region, Boolean married, String job,
            String income) {
        return PolicyFilter.from(new PolicyConditions(age, region, married, job, income, null), message, REGIONS);
    }

    @Test
    void extractionSchemaHasNoRequiredFields() {
        String schema = new BeanOutputConverter<>(PolicyConditions.class).getJsonSchema();
        assertThat(schema).doesNotContain("\"required\"");
    }

    @Test
    void validConditionsBecomeFiltersAndUnderstoodText() {
        PolicyFilter f = filter("29살이고 경기도 안양 사는 미취업자예요", 29, "경기도 안양", null, "미취업자", null);

        assertThat(f.age()).isEqualTo(29);
        assertThat(f.regionPatterns()).contains("41171", "41173");
        assertThat(f.jobCode()).isEqualTo("0013003");
        assertThat(f.understood()).isEqualTo("29세 · 경기도 안양시 · 미취업자");
        assertThat(f.invented()).isEmpty();
    }

    @Test
    void ageIsUsedOnlyWhenTheQuestionHasThatNumberOrAKoreanNumeral() {
        assertThat(filter("스물다섯 살 대학생이야", 25, null, null, null, null).age()).isEqualTo(25);
        assertThat(filter("나는 36세야", 36, null, null, null, null).age()).isEqualTo(36);

        PolicyFilter invented = filter("청년 교통비 지원 알려줘", 25, null, null, null, null);
        assertThat(invented.age()).isNull();
        assertThat(invented.invented()).containsExactly("age");
        // "250"의 일부인 "25"는 나이로 인정하지 않는다
        assertThat(filter("월급 250 받아", 25, null, null, null, null).age()).isNull();
        assertThat(filter("나는 70살이야", 70, null, null, null, null).age()).isNull();
    }

    @Test
    void conditionsNotInTheQuestionAreDroppedAsInvented() {
        PolicyFilter f = filter("청년 교통비 지원 알려줘", null, "서울", false, "미취업자", "연봉 3천만 원");

        assertThat(f.regionPatterns()).isEmpty();
        assertThat(f.married()).isNull();
        assertThat(f.jobCode()).isNull();
        assertThat(f.income()).isNull();
        assertThat(f.invented()).containsExactlyInAnyOrder("region", "married", "job", "income");
        assertThat(f.understood()).isEqualTo("조건 없음");
    }

    @Test
    void ambiguousOrUnmappableConditionsAreDroppedWithANote() {
        PolicyFilter f = filter("광주 사는 대학생인데 창업 지원 있어?", null, "광주", null, "대학생", null);

        assertThat(f.regionPatterns()).isEmpty();
        assertThat(f.jobCode()).isNull();
        assertThat(f.invented()).isEmpty();
        assertThat(f.understood()).contains("확인하지 못한 조건").contains("여러 지역").contains("대학생");
    }

    @Test
    void jobKeywordsMapToCodes() {
        assertThat(filter("직장인이야", null, null, null, "직장인", null).jobCode()).isEqualTo("0013001");
        assertThat(filter("취준생인데", null, null, null, "취준생", null).jobCode()).isEqualTo("0013003");
        assertThat(filter("예비창업자예요", null, null, null, "예비창업자", null).jobCode()).isEqualTo("0013006");
        assertThat(filter("농사짓는 청년", null, null, null, "농사짓는", null).jobCode()).isEqualTo("0013008");
    }

    @Test
    void incomeIsParsedToAnnualManwon() {
        assertThat(filter("연봉 3천만 원", null, null, null, null, "연봉 3천만 원").income()).isEqualTo(3000);
        assertThat(filter("월급 250 받는", null, null, null, null, "월급 250").income()).isEqualTo(3000);
        assertThat(filter("연소득 3,500만원", null, null, null, null, "연소득 3,500만원").income()).isEqualTo(3500);
        assertThat(filter("연봉 1억 2천", null, null, null, null, "연봉 1억 2천").income()).isEqualTo(12000);
        assertThat(filter("소득이 적어요", null, null, null, null, "소득이 적어요").income()).isNull();
    }

    @Test
    void marriageNeedsAMarriageWordInTheQuestion() {
        assertThat(filter("미혼이고 연봉 3천", null, null, false, null, null).married()).isFalse();
        assertThat(filter("신혼부부 지원 있어?", null, null, true, null, null).married()).isTrue();
        assertThat(filter("부산 사는 청년", null, null, false, null, null).married()).isNull();
    }
}

package com.effortdev.youthpolicybot;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RuleExtractorTest {

    private static final RegionCodes REGIONS = new RegionCodes();
    private static final RuleExtractor RULES = new RuleExtractor(REGIONS);

    @Test
    void agesInDigitsAndKoreanNumerals() {
        assertThat(RULES.extract("저는 28살 청년이에요").age()).isEqualTo(28);
        assertThat(RULES.extract("만 33세 직장인").age()).isEqualTo(33);
        assertThat(RULES.extract("스무 살인데").age()).isEqualTo(20);
        assertThat(RULES.extract("서른일곱 살이야").age()).isEqualTo(37);
        assertThat(RULES.extract("월급 250 받아요").age()).isNull();
        assertThat(RULES.extract("청년 지원 알려줘").age()).isNull();
    }

    @Test
    void regionIsFoundFromTheRegionTable() {
        assertThat(RULES.extract("성남에서 자취해요").region()).isEqualTo("성남");
        assertThat(RULES.extract("충남 천안시 사는 청년").region()).isEqualTo("충남 천안시");
        assertThat(RULES.extract("수내동 살아요").region()).isEqualTo("수내동");
        assertThat(RULES.extract("청년 월세 지원 알려줘").region()).isNull();
    }

    @Test
    void marriageKeywords() {
        assertThat(RULES.extract("미혼 청년인데").married()).isFalse();
        assertThat(RULES.extract("결혼 안 했어요").married()).isFalse();
        assertThat(RULES.extract("결혼한 지 2년 됐어요").married()).isTrue();
        assertThat(RULES.extract("예비부부인데 지원 있어?").married()).isNull();
        assertThat(RULES.extract("주거 지원 알려줘").married()).isNull();
    }

    @Test
    void jobKeywordsButNotSupportFieldNames() {
        PolicyConditions jobSeeker = RULES.extract("구직 중인 청년이에요");
        assertThat(jobSeeker.job()).isEqualTo("구직");
        assertThat(PolicyFilter.from(jobSeeker, "구직 중인 청년이에요", REGIONS).jobCode()).isEqualTo("0013003");
        assertThat(RULES.extract("창업 지원금 알려줘").job()).isNull();
        assertThat(RULES.extract("예비 창업자예요").job()).isEqualTo("창업");
    }

    @Test
    void incomeKeepsTheOriginalExpressionForTheFilterParser() {
        String message = "연봉 2천 5백만 원 받아요";
        PolicyConditions c = RULES.extract(message);
        assertThat(c.income()).isEqualTo("연봉 2천 5백만 원");
        assertThat(PolicyFilter.from(c, message, REGIONS).income()).isEqualTo(2500);
        assertThat(RULES.extract("월세 지원 알려줘").income()).isNull();
    }
}

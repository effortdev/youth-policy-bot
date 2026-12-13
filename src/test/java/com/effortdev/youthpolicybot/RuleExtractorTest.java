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

    @Test
    void stripConditionsKeepsOnlyWhatTheUserIsLookingFor() {
        assertThat(RULES.stripConditions("저는 28살 대학생인데 성남에서 자취하는 중이고 장학금 알려줘"))
                .isEqualTo("저는 대학생인데 자취하는 중이고 장학금 알려줘");
        assertThat(RULES.stripConditions("만 33세 충남 천안시 사는 직장인 교통비 있나요"))
                .isEqualTo("교통비 있나요");
        assertThat(RULES.stripConditions("비혼이고 월소득 200만 원인데 주거 지원 있어?"))
                .isEqualTo("주거 지원 있어?");
        assertThat(RULES.stripConditions("스물다섯 살 프리랜서예요 문화 혜택 궁금해"))
                .isEqualTo("문화 혜택 궁금해");
    }

    @Test
    void stripConditionsLeavesTopicWordsThatLookLikeConditions() {
        // "창업 지원"의 창업은 직업이 아니라 찾는 분야다
        assertThat(RULES.stripConditions("창업 지원 알려줘")).isEqualTo("창업 지원 알려줘");
        assertThat(RULES.stripConditions("신혼부부 지원 알려줘")).isEqualTo("신혼부부 지원 알려줘");
        assertThat(RULES.stripConditions("청년 교통비 지원 알려줘")).isEqualTo("청년 교통비 지원 알려줘");
        // 조건뿐이면 빈 문자열 (대체 문구는 호출하는 쪽이 정한다)
        assertThat(RULES.stripConditions("서울 사는 27살")).isEmpty();
    }

    @Test
    void questionWithoutTopicAsksForCategory() {
        assertThat(RULES.hasTopic("받을 수 있는 거 있어?")).isFalse();
        assertThat(RULES.hasTopic("26살 서울 사는데 받을 수 있는 거 있어?")).isFalse();
        assertThat(RULES.hasTopic("저는 미혼이고 월급 200만 원인데 혜택 뭐 있나요")).isFalse();
    }

    @Test
    void topicWordsAndTopicalConditionsCountAsTopic() {
        assertThat(RULES.hasTopic("29살이고 안양 사는데 월세 지원 있어?")).isTrue();
        assertThat(RULES.hasTopic("청년 교통비 지원 알려줘")).isTrue();
        // 신혼부부·미취업처럼 대상 자체가 찾는 분야를 말해 주는 조건은 주제로 본다
        assertThat(RULES.hasTopic("부산 사는 신혼부부인데 지원 있어?")).isTrue();
        assertThat(RULES.hasTopic("미취업자인데 받을 수 있는 거 있어?")).isTrue();
    }
}

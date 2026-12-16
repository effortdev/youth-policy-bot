package com.effortdev.youthpolicybot;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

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

    // 실험 11 외부 평가에서 놓친 표현과 그 오인 방지
    @Test
    void negatedMarriageWithParticleIsSingle() {
        assertThat(RULES.extract("결혼은 안 했고 월 200 정도 버는 프리랜서야").married()).isFalse();
        assertThat(RULES.extract("결혼을 안 해서").married()).isFalse();
        assertThat(RULES.extract("결혼도 못 했어요").married()).isFalse();
        assertThat(RULES.extract("와이프랑 대전 사는 34살인데").married()).isTrue();
        assertThat(RULES.extract("결혼 3년차고 인천 살아요").married()).isTrue();
    }

    @Test
    void conflictingOrBareMarriageWordsAreLeftEmpty() {
        assertThat(RULES.extract("미혼인데 와이프랑 같이 살아요").married()).isNull();
        assertThat(RULES.extract("결혼 생각 없어요").married()).isNull();
        assertThat(RULES.extract("결혼 준비 중").married()).isNull();
        assertThat(RULES.extract("결혼하면 받을 수 있는 거").married()).isNull();
    }

    @Test
    void koreanNumeralAgeWithoutSalOnlyBeforeCopulaOrEnd() {
        assertThat(RULES.extract("올해 서른이고 동안구 사는데").age()).isEqualTo(30);
        assertThat(RULES.extract("카페 하는 스물아홉인데 대출 지원").age()).isEqualTo(29);
        assertThat(RULES.extract("나이는 스물셋.").age()).isEqualTo(23);
        // 검증 단계(PolicyFilter)도 같은 표현을 나이 언급으로 인정해야 한다
        assertThat(filter("올해 서른이고 동안구 사는데").age()).isEqualTo(30);
        assertThat(filter("카페 하는 스물아홉인데 대출 지원").age()).isEqualTo(29);
        assertThat(RULES.extract("서른 명이 신청했대").age()).isNull();
        assertThat(RULES.extract("스물두 개 정책").age()).isNull();
        assertThat(RULES.stripConditions("올해 서른이고 월세 지원 있어?")).isEqualTo("올해 월세 지원 있어?");
    }

    @Test
    void monthlyEarningsWithVerb() {
        assertThat(RULES.extract("월 200 정도 버는 프리랜서야").income()).isNotNull();
        assertThat(filter("월 200 정도 버는 프리랜서야").income()).isEqualTo(2400);
        assertThat(filter("월 250 받는 직장인").income()).isEqualTo(3000);
        assertThat(RULES.extract("월 200 지원 있어?").income()).isNull();
        assertThat(RULES.stripConditions("월 200 정도 버는 프리랜서 지원")).isEqualTo("프리랜서 지원");
    }

    @Test
    void businessOwnerPhrasesMeanSelfEmployed() {
        assertThat(RULES.extract("사업자 내고 카페 하는 스물아홉인데").job()).isNotNull();
        assertThat(filter("사업자 내고 카페 하는 스물아홉인데").jobCode()).isEqualTo("0013002");
        assertThat(filter("가게 운영하고 있어요").jobCode()).isEqualTo("0013002");
        assertThat(filter("카페 창업 하고 싶어").jobCode()).isEqualTo("0013006");
        assertThat(filter("카페 알바 중").jobCode()).isEqualTo("0013007");
    }

    @Test
    void neighborhoodAliasBeomgye() {
        assertThat(filter("범계 사는 직장인인데").regionPatterns()).contains("41173");
    }

    private static PolicyFilter filter(String message) {
        return PolicyFilter.from(RULES.extract(message), message, REGIONS);
    }

    // 12/14 사전 방식 hasTopic. 막연한 질문 회귀 세트 ("안양에서 지원하는 정책들 알려줘", "정책 어떤게있지")
    @Test
    void vagueQuestionsWithoutDictionaryWordHaveNoTopic() {
        assertThat(RULES.hasTopic("안양에서 지원하는 정책들 알려줘")).isFalse();
        assertThat(RULES.hasTopic("정책 어떤게있지")).isFalse();
        assertThat(RULES.hasTopic("지원 사업 추천해줘")).isFalse();
        assertThat(RULES.hasTopic("서울 정책 알려줘")).isFalse();
        assertThat(RULES.hasTopic("청년 혜택 뭐 있어")).isFalse();
    }

    @Test
    void singleCharTopicWordOnlyAsWholeWord() {
        assertThat(RULES.hasTopic("집 살 때 지원 있어?")).isTrue();
        assertThat(RULES.hasTopic("빚이 많은데 도움 되는 거")).isTrue();
        assertThat(RULES.hasTopic("모집 중인 거 있어?")).isFalse();
        assertThat(RULES.hasTopic("결혼 장려금")).isTrue();
    }

    @Test
    void spacedPhraseTopicMatchesWithOrWithoutSpace() {
        assertThat(RULES.hasTopic("가게 차리려는데 초기 자금 지원")).isTrue();
        assertThat(RULES.hasTopic("가게차리고 싶어")).isTrue();
        assertThat(RULES.hasTopic("이 가게 어디야")).isFalse();
    }

    // 실험 13: 사용자 말과 정책 쪽 말이 다를 때 "확인용 단어"로 검색을 넓히고 결과를 확인한다
    @Test
    void topicTermsCarryCheckWordsFromDictionary() {
        assertThat(RULES.topicTerms("헬스장 이용료 지원"))
                .containsExactly(new RuleExtractor.TopicTerm("헬스", List.of("운동", "체육", "피트니스")));
        assertThat(RULES.topicTerms("가게 차리려는데 초기 자금 지원"))
                .containsExactly(new RuleExtractor.TopicTerm("가게 차리", List.of("창업", "소상공인")));
        assertThat(RULES.topicTerms("월세 지원")).containsExactly(new RuleExtractor.TopicTerm("월세", List.of()));
        assertThat(RULES.topicTerms("백수인데 돈 주는 거 있음?")).isEmpty();
    }

    @Test
    void expandAppendsCheckWordsOnly() {
        assertThat(RULES.expand("헬스장 이용료 지원")).isEqualTo("헬스장 이용료 지원 운동 체육 피트니스");
        assertThat(RULES.expand("월세 지원")).isEqualTo("월세 지원");
    }

    @Test
    void mentionsUsesSingleCharBoundary() {
        List<RuleExtractor.TopicTerm> house = RULES.topicTerms("집 구하는데 지원 있어?");
        assertThat(RuleExtractor.mentions("청년 참여자 모집 공고", house)).isFalse();
        assertThat(RuleExtractor.mentions("내 집 마련 지원", house)).isTrue();
        assertThat(RuleExtractor.mentions("공공임대주택 공급", house)).isTrue();
    }
}

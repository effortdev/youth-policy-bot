package com.effortdev.youthpolicybot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.embedding.EmbeddingModel;
import tools.jackson.databind.json.JsonMapper;

class PolicyAnswerServiceTest {

    @Test
    void headingMarksAtLineStartAreRemoved() {
        assertThat(AnswerFilter.clean("## 청년월세 지원\n월세를 지원합니다. #해시는 그대로\n  ### 둘째"))
                .isEqualTo("청년월세 지원\n월세를 지원합니다. #해시는 그대로\n둘째");
    }

    @Test
    void streamingHeadingFilterDropsHashesSplitAcrossChunks() {
        assertThat(stream("##", " 청년", "월세 지원", "\n", "#", "## ", "둘째 줄 #해시")).isEqualTo("청년월세 지원\n둘째 줄 #해시");
    }

    // 정책 지원내용 본문의 주소를 LLM이 옮겨 쓰는 경우가 있다 (12/14 "정책 어떤게있지")
    @Test
    void urlsAreRemovedEvenWhenSplitAcrossChunks() {
        assertThat(stream("도메인 주소 www.ul", "san.go.kr/ulsan", "youth 에서 운영됩니다.")).isEqualTo("도메인 주소 에서 운영됩니다.");
        assertThat(AnswerFilter.clean("울산 플랫폼(https://ulsan.go.kr/x)에서 확인")).isEqualTo("울산 플랫폼에서 확인");
        assertThat(AnswerFilter.clean("자세한 내용은 youth.seoul.go.kr 참고")).isEqualTo("자세한 내용은 참고");
        assertThat(AnswerFilter.clean("월 20만 원, 금리 2.5% 지원합니다.")).isEqualTo("월 20만 원, 금리 2.5% 지원합니다.");
    }

    @Test
    void cityOnlyNoticeOnlyWhenUserNamedCityAndNoneFound() {
        PolicyFilter anyang = filter(List.of("41170", "41171", "41173", "41000"), "경기도 안양시");
        assertThat(PolicyAnswerService.regionNotice(anyang, 0))
                .isEqualTo("※ 안양시 전용 정책은 찾지 못해서 경기도·전국 정책을 보여드려요");
        assertThat(PolicyAnswerService.regionNotice(anyang, 2)).isNull();
        assertThat(PolicyAnswerService.regionNotice(filter(List.of("30%"), "대전광역시"), 0)).isNull();
        assertThat(PolicyAnswerService.regionNotice(filter(List.of(), null), 0)).isNull();
    }

    // 실험 13: 상위 결과에 주제어도 확인용 단어도 없으면 안내한다
    @Test
    void topicNoticeOnlyWhenNoResultMentionsTopic() {
        RuleExtractor rules = new RuleExtractor(new RegionCodes());
        List<RuleExtractor.TopicTerm> health = rules.topicTerms("헬스할려고하는데 안양에서 지원해주는거있나?");
        Policy mind = policy("P1", "청년 마음건강 AI 시스템", "정신건강 상담");
        Policy run = policy("P2", "서울 러닝크루", "청년 운동 모임 지원");

        assertThat(PolicyAnswerService.topicNotice(health, List.of(mind)))
                .isEqualTo("※ '헬스' 관련 정책을 찾지 못했어요. 비슷한 정책을 보여드려요");
        assertThat(PolicyAnswerService.topicNotice(health, List.of(mind, run))).isNull();
        assertThat(PolicyAnswerService.topicNotice(List.of(), List.of(mind))).isNull();
    }

    // 안내가 붙으면 관련 없는 정책을 LLM이 소개하지 않도록 답변을 생략한다 (실험 13)
    @Test
    void prepareSkipsLlmWhenTopicNoticeApplies() {
        PolicyAnswerService service = service(policy("P1", "청년 마음건강 AI 시스템", "정신건강 상담"));
        PolicyAnswerService.Prepared skipped = service.prepare("헬스장 이용료 지원", null);
        assertThat(skipped.topicNotice()).isNotNull();
        assertThat(skipped.cards()).hasSize(1);
        assertThat(skipped.request()).isNull();

        PolicyAnswerService.Prepared answered = service(policy("P1", "청년 월세 지원", "월세 20만 원")).prepare("월세 지원", null);
        assertThat(answered.topicNotice()).isNull();
        assertThat(answered.request()).isNotNull();
    }

    private static PolicyAnswerService service(Policy policy) {
        RegionCodes regions = new RegionCodes();
        RuleExtractor rules = new RuleExtractor(regions);
        ChatClient.Builder builder = mock(ChatClient.Builder.class, RETURNS_DEEP_STUBS);
        PolicyRepository repository = mock(PolicyRepository.class);
        when(repository.search(any(), any(), any(), anyInt(), anyBoolean())).thenReturn(new PolicyRepository.Found(
                List.of(new PolicyRepository.PolicyHit(policy.plcyNo(), policy.plcyNm(), "", 0.5)), 0));
        when(repository.findByIds(any())).thenReturn(List.of(policy));
        EmbeddingModel embedding = mock(EmbeddingModel.class);
        when(embedding.embed(anyString())).thenReturn(new float[] {0f});
        return new PolicyAnswerService(new ConditionExtractor(builder, "m", rules, "rule"), regions, rules, repository,
                embedding, builder, 3, "core", 0, "stripped");
    }

    private static Policy policy(String id, String name, String support) {
        Map<String, String> raw = new HashMap<>(Map.of("plcyNo", id, "plcyNm", name, "plcySprtCn", support));
        return new PolicyNormalizer().normalize(JsonMapper.builder().build().valueToTree(raw)).policy();
    }

    private static PolicyFilter filter(List<String> patterns, String label) {
        return new PolicyFilter(null, patterns, label, null, null, null, null, List.of(), List.of());
    }

    private static String stream(String... chunks) {
        AnswerFilter f = new AnswerFilter();
        StringBuilder out = new StringBuilder();
        for (String chunk : chunks) {
            out.append(f.apply(chunk));
        }
        return out.append(f.finish()).toString();
    }
}

package com.effortdev.youthpolicybot;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;

/** 조건 추출 → 검증 → SQL 필터 + 벡터 검색 → 답변 */
@Service
public class PolicyAnswerService {

    private static final int TOP_K = 5;

    private final ConditionExtractor extractor;
    private final RegionCodes regions;
    private final PolicyRepository repository;
    private final EmbeddingModel embeddingModel;
    private final ChatClient chatClient;

    public PolicyAnswerService(ConditionExtractor extractor, RegionCodes regions, PolicyRepository repository,
            EmbeddingModel embeddingModel, ChatClient.Builder builder) {
        this.extractor = extractor;
        this.regions = regions;
        this.repository = repository;
        this.embeddingModel = embeddingModel;
        this.chatClient = builder
                .defaultSystem("너는 한국 청년정책 안내 상담원이야. "
                        + "[정책 목록]에 있는 내용만 근거로 답해. 목록에 맞는 정책이 없으면 '해당 정보를 찾을 수 없습니다'라고 답해. "
                        + "질문에 맞는 정책 이름을 들어 3~5문장으로 답하고, 사용자가 말하지 않은 자격 조건은 확인이 필요하다고 안내해. "
                        + "표나 제목은 쓰지 마.")
                .build();
    }

    public record Extraction(String model, PolicyConditions conditions, PolicyFilter filter, String understood,
            long elapsedMs) {
    }

    public record SearchResponse(String understood, List<PolicyRepository.PolicyHit> hits) {
    }

    public Extraction extract(String message) {
        long start = System.currentTimeMillis();
        PolicyConditions conditions = extractor.extract(message);
        PolicyFilter filter = PolicyFilter.from(conditions, message, regions);
        return new Extraction(extractor.model(), conditions, filter, filter.understood(),
                System.currentTimeMillis() - start);
    }

    public SearchResponse search(String message) {
        PolicyFilter filter = extract(message).filter();
        return new SearchResponse(filter.understood(), repository.search(filter, embeddingModel.embed(message), TOP_K));
    }

    public String ask(String message) {
        SearchResponse found = search(message);
        String understood = "이렇게 이해했어요: " + found.understood();
        if (found.hits().isEmpty()) {
            return understood + "\n\n조건에 맞는 정책을 찾지 못했어요.";
        }
        String context = found.hits().stream().map(PolicyRepository.PolicyHit::content)
                .collect(Collectors.joining("\n\n"));
        // 정책 본문에 중괄호가 있을 수 있어 템플릿을 거치지 않는 UserMessage로 넣는다
        String answer = chatClient.prompt()
                .messages(new UserMessage("[정책 목록]\n" + context + "\n\n[질문]\n" + message))
                .call()
                .content();
        return understood + "\n\n" + answer;
    }
}

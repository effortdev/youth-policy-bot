package com.effortdev.youthpolicybot;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** 질문에서 조건을 "추출"만 한다. youth.extractor=llm(모델: youth.extract-model) 또는 rule (실험 4). */
@Service
public class ConditionExtractor {

    private static final String SYSTEM = """
            너는 청년정책 질문에서 조건을 뽑는 추출기야.
            질문에 직접 나온 정보만 옮기고, 말하지 않은 조건은 추측하지 말고 생략해.
            지역, 취업 상태, 소득은 질문에 쓴 표현을 그대로 옮겨.
            """;

    private final ChatClient chatClient;
    private final String model;
    private final RuleExtractor rules;
    private final boolean useRules;

    public ConditionExtractor(ChatClient.Builder builder, @Value("${youth.extract-model}") String model,
            RuleExtractor rules, @Value("${youth.extractor:llm}") String extractor) {
        this.chatClient = builder.defaultSystem(SYSTEM).build();
        this.model = model;
        this.rules = rules;
        this.useRules = "rule".equals(extractor);
    }

    public PolicyConditions extract(String message) {
        if (useRules) {
            return rules.extract(message);
        }
        PolicyConditions conditions = chatClient.prompt()
                .user(message)
                .options(OllamaChatOptions.builder().model(model).temperature(0.0))
                .call()
                .entity(PolicyConditions.class, spec -> spec.useProviderStructuredOutput());
        return conditions != null ? conditions : new PolicyConditions(null, null, null, null, null, null);
    }

    public String model() {
        return useRules ? "rule" : model;
    }
}

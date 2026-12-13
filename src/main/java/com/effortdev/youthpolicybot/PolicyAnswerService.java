package com.effortdev.youthpolicybot;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 조건 추출 → 검증 → SQL 필터 + 벡터 검색 → 답변.
 * 실험 5: youth.answer.top-k(근거 건수), youth.answer.context(full=임베딩 텍스트 전체, core=핵심 필드),
 * youth.answer.num-ctx(Ollama 컨텍스트 크기, 0이면 Ollama 기본값)
 */
@Service
public class PolicyAnswerService {

    private static final String SYSTEM = "너는 한국 청년정책 안내 상담원이야. "
            + "[정책 목록]에 있는 내용만 근거로 답해. 목록에 맞는 정책이 없으면 '해당 정보를 찾을 수 없습니다'라고 답해. "
            + "질문에 맞는 정책 이름을 들어 3~5문장으로 답하고, 사용자가 말하지 않은 자격 조건은 확인이 필요하다고 안내해. "
            + "표나 제목은 쓰지 마.";
    /** core: 링크와 관련 정책 목록은 Java가 답변 뒤에 붙이므로 LLM은 쓰지 않게 한다 */
    private static final String CORE_SYSTEM_EXTRA = " 링크(URL)나 웹사이트 주소는 쓰지 마."
            + " 소득 기준은 사용자가 충족하는지 판단하지 말고 기준만 그대로 알려줘. 연봉과 중위소득 %는 서로 비교할 수 없어."
            + " 정책에 '※ 거주지와 등록 지역이 다름' 줄이 있으면 그 내용을 안내해."
            + " 답변 끝에 사용자에게 되묻는 질문은 하지 마.";

    private final ConditionExtractor extractor;
    private final RegionCodes regions;
    private final PolicyRepository repository;
    private final EmbeddingModel embeddingModel;
    private final ChatClient chatClient;
    private final int topK;
    private final boolean coreContext;
    private final int numCtx;

    public PolicyAnswerService(ConditionExtractor extractor, RegionCodes regions, PolicyRepository repository,
            EmbeddingModel embeddingModel, ChatClient.Builder builder,
            @Value("${youth.answer.top-k:5}") int topK,
            @Value("${youth.answer.context:full}") String context,
            @Value("${youth.answer.num-ctx:0}") int numCtx) {
        this.extractor = extractor;
        this.regions = regions;
        this.repository = repository;
        this.embeddingModel = embeddingModel;
        this.topK = topK;
        this.coreContext = "core".equals(context);
        this.numCtx = numCtx;
        this.chatClient = builder.defaultSystem(coreContext ? SYSTEM + CORE_SYSTEM_EXTRA : SYSTEM).build();
    }

    public record Extraction(String model, PolicyConditions conditions, PolicyFilter filter, String understood,
            long elapsedMs) {
    }

    public record SearchResponse(String understood, List<PolicyRepository.PolicyHit> hits) {
    }

    /** 답변과 단계별 시간. Ollama 값: 프롬프트 토큰·평가 시간, 생성 토큰·시간, 모델 로딩, 전체 */
    public record Answer(String text, String variant, String understood, List<String> policies, long extractMs,
            long searchMs, @Nullable Long promptTokens, @Nullable Long promptEvalMs, @Nullable Long completionTokens,
            @Nullable Long evalMs, @Nullable Long loadMs, @Nullable Long totalMs) {
    }

    public Extraction extract(String message) {
        long start = System.currentTimeMillis();
        PolicyConditions conditions = extractor.extract(message);
        PolicyFilter filter = PolicyFilter.from(conditions, message, regions);
        return new Extraction(extractor.model(), conditions, filter, filter.understood(),
                System.currentTimeMillis() - start);
    }

    public SearchResponse search(String message) {
        return search(extract(message).filter(), message);
    }

    public Answer ask(String message) {
        Extraction extraction = extract(message);
        long searchStart = System.currentTimeMillis();
        SearchResponse found = search(extraction.filter(), message);
        long searchMs = System.currentTimeMillis() - searchStart;
        List<String> names = found.hits().stream().map(PolicyRepository.PolicyHit::plcyNm).toList();
        String understood = "이렇게 이해했어요: " + found.understood();
        if (found.hits().isEmpty()) {
            return new Answer(understood + "\n\n조건에 맞는 정책을 찾지 못했어요.", variant(), found.understood(), names,
                    extraction.elapsedMs(), searchMs, null, null, null, null, null, null);
        }

        List<String> ids = found.hits().stream().map(PolicyRepository.PolicyHit::plcyNo).toList();
        List<Policy> policies = coreContext ? repository.findByIds(ids) : List.of();
        String context = coreContext
                ? coreContext(policies, repository.registrars(ids), extraction.filter().regionPatterns())
                : found.hits().stream().map(PolicyRepository.PolicyHit::content).collect(Collectors.joining("\n\n"));
        // 정책 본문에 중괄호가 있을 수 있어 템플릿을 거치지 않는 UserMessage로 넣는다
        ChatClient.ChatClientRequestSpec request = chatClient.prompt()
                .messages(new UserMessage("[정책 목록]\n" + context + "\n\n[질문]\n" + message));
        if (numCtx > 0) {
            request = request.options(OllamaChatOptions.builder().numCtx(numCtx));
        }
        ChatResponse response = request.call().chatResponse();
        String answer = response == null || response.getResult() == null ? ""
                : response.getResult().getOutput().getText();

        String text = understood + "\n\n" + answer + (coreContext ? "\n\n" + sources(policies) : "");
        ChatResponseMetadata m = response == null ? null : response.getMetadata();
        return new Answer(text, variant(), found.understood(), names, extraction.elapsedMs(), searchMs,
                number(m, "prompt-eval-count"), millis(m, "prompt-eval-duration"), number(m, "eval-count"),
                millis(m, "eval-duration"), millis(m, "load-duration"), millis(m, "total-duration"));
    }

    private SearchResponse search(PolicyFilter filter, String message) {
        return new SearchResponse(filter.understood(), repository.search(filter, embeddingModel.embed(message), topK));
    }

    /** 등록 기관은 시도일 때만 싣고, 사용자 거주 시도와 다른지는 Java가 판단해 줄로 붙인다 */
    private String coreContext(List<Policy> policies, Map<String, String> registrars, List<String> userPatterns) {
        return policies.stream().map(p -> {
            String registrar = registrars.get(p.plcyNo());
            String sido = regions.sidoCode(registrar) == null ? null : registrar;
            return p.coreText(sido, regions.differentSido(sido, userPatterns));
        }).collect(Collectors.joining("\n\n"));
    }

    /** 관련 정책 목록과 신청 링크는 LLM이 아니라 Java가 붙인다 (링크를 지어내거나 바꿔 쓰지 않도록) */
    private static String sources(List<Policy> policies) {
        StringBuilder sb = new StringBuilder("관련 정책");
        for (int i = 0; i < policies.size(); i++) {
            Policy p = policies.get(i);
            String url = p.aplyUrlAddr() != null ? p.aplyUrlAddr() : p.refUrlAddr1();
            sb.append("\n").append(i + 1).append(". ").append(p.plcyNm()).append(url == null ? "" : " - " + url);
        }
        return sb.toString();
    }

    private String variant() {
        return "top-k=" + topK + ", context=" + (coreContext ? "core" : "full")
                + ", num-ctx=" + (numCtx > 0 ? numCtx : "기본");
    }

    private static @Nullable Long number(@Nullable ChatResponseMetadata m, String key) {
        Object v = m == null ? null : m.get(key);
        return v instanceof Number n ? n.longValue() : null;
    }

    private static @Nullable Long millis(@Nullable ChatResponseMetadata m, String key) {
        Object v = m == null ? null : m.get(key);
        return v instanceof Duration d ? d.toMillis() : null;
    }
}

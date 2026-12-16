package com.effortdev.youthpolicybot;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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
    /** core: LLM은 정책 소개만 한다. 자격 판단과 링크는 Java가 정책 카드로 붙인다 (실험 6) */
    private static final String CORE_SYSTEM = "너는 청년정책을 소개하는 안내원이야. "
            + "[정책 목록]에 있는 정책이 무엇을, 얼마나 지원하는지만 2~4문장으로 소개해. "
            + "사용자가 받을 수 있는지, 조건을 충족하는지는 말하지 마. "
            + "목록에 없는 내용과 링크는 쓰지 마. "
            + "제목(##)이나 표는 쓰지 마.";

    private final ConditionExtractor extractor;
    private final RegionCodes regions;
    private final PolicyRepository repository;
    private final EmbeddingModel embeddingModel;
    private final ChatClient chatClient;
    private final int topK;
    private final boolean coreContext;
    private final int numCtx;
    private final RuleExtractor rules;
    private final String questionMode;

    public PolicyAnswerService(ConditionExtractor extractor, RegionCodes regions, RuleExtractor rules,
            PolicyRepository repository,
            EmbeddingModel embeddingModel, ChatClient.Builder builder,
            @Value("${youth.answer.top-k:5}") int topK,
            @Value("${youth.answer.context:full}") String context,
            @Value("${youth.answer.num-ctx:0}") int numCtx,
            @Value("${youth.answer.question:message}") String question) {
        this.extractor = extractor;
        this.regions = regions;
        this.repository = repository;
        this.embeddingModel = embeddingModel;
        this.topK = topK;
        this.coreContext = "core".equals(context);
        this.numCtx = numCtx;
        this.rules = rules;
        this.questionMode = question;
        this.chatClient = builder.defaultSystem(coreContext ? CORE_SYSTEM : SYSTEM).build();
    }

    public record Extraction(String model, PolicyConditions conditions, PolicyFilter filter, String understood,
            long elapsedMs) {
    }

    public record SearchResponse(String understood, @Nullable String notice, @Nullable String topicNotice,
            List<PolicyRepository.PolicyHit> hits) {
    }

    /** 답변과 단계별 시간. Ollama 값: 프롬프트 토큰·평가 시간, 생성 토큰·시간, 모델 로딩, 전체 */
    public record CardsResponse(String understood, @Nullable String notice, @Nullable String topicNotice,
            List<PolicyCard> cards) {
    }

    public record Answer(String text, String variant, String understood, String llmQuestion, List<PolicyCard> cards,
            long extractMs,
            long searchMs, @Nullable Long promptTokens, @Nullable Long promptEvalMs, @Nullable Long completionTokens,
            @Nullable Long evalMs, @Nullable Long loadMs, @Nullable Long totalMs) {
    }

    /** 5단계 화면의 분야 버튼. 정책 대분류(lclsf_nm) 값과 같다 */
    public static final List<String> CATEGORIES = List.of("주거", "일자리", "교육", "복지문화", "참여권리");

    /**
     * 스트리밍 전 준비 (1초 안): 이해한 조건, 카드, 분야 선택지, LLM 요청.
     * 주제 없는 질문이면 검색이 제각각이므로(실험 9) 검색과 LLM 없이 choices만 돌려준다. request가 null이면 LLM을 부르지 않는다.
     * topicNotice가 있으면(실험 13) 관련 없는 정책을 LLM이 소개하지 않도록 안내와 카드만 보여 준다.
     */
    public record Prepared(String understood, @Nullable String notice, @Nullable String topicNotice,
            List<PolicyCard> cards, List<String> choices,
            ChatClient.@Nullable ChatClientRequestSpec request) {
    }

    public Prepared prepare(String message, @Nullable String category) {
        Extraction extraction = extract(message);
        if (category == null && !rules.hasTopic(message)) {
            return new Prepared(extraction.understood(), null, null, List.of(), CATEGORIES, null);
        }
        // 분야 버튼으로 온 막연한 질문만 지역 단계를 거리보다 먼저 본다 (12/14)
        boolean buttonOnly = category != null && !rules.hasTopic(message);
        SearchResponse found = search(extraction.filter(), category, message, buttonOnly);
        List<PolicyCard> cards = cards(found, extraction.filter());
        if (found.hits().isEmpty() || found.topicNotice() != null) {
            return new Prepared(extraction.understood(), found.notice(), found.topicNotice(), cards, List.of(), null);
        }
        String context = repository.findByIds(ids(found)).stream().map(Policy::coreText)
                .collect(Collectors.joining("\n\n"));
        String question = buttonOnly ? category + " 정책" : llmQuestion(message, extraction.conditions());
        return new Prepared(extraction.understood(), found.notice(), null, cards, List.of(), request(context, question));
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

    /** LLM 없이 추출·검색·카드만 (확인용) */
    public CardsResponse cards(String message) {
        Extraction extraction = extract(message);
        SearchResponse found = search(extraction.filter(), message);
        return new CardsResponse(found.understood(), found.notice(), found.topicNotice(), cards(found, extraction.filter()));
    }

    public Answer ask(String message) {
        Extraction extraction = extract(message);
        long searchStart = System.currentTimeMillis();
        SearchResponse found = search(extraction.filter(), message);
        long searchMs = System.currentTimeMillis() - searchStart;
        List<PolicyCard> cards = cards(found, extraction.filter());
        String understood = "이렇게 이해했어요: " + found.understood() + (found.notice() == null ? "" : "\n" + found.notice());
        if (found.hits().isEmpty()) {
            return new Answer(understood + "\n\n조건에 맞는 정책을 찾지 못했어요.", variant(), found.understood(), "", cards,
                    extraction.elapsedMs(), searchMs, null, null, null, null, null, null);
        }
        if (found.topicNotice() != null) {
            return new Answer(understood + "\n" + found.topicNotice() + "\n\n" + cardsText(cards), variant(),
                    found.understood(), "", cards, extraction.elapsedMs(), searchMs, null, null, null, null, null, null);
        }

        String context = coreContext
                ? repository.findByIds(ids(found)).stream().map(Policy::coreText).collect(Collectors.joining("\n\n"))
                : found.hits().stream().map(PolicyRepository.PolicyHit::content).collect(Collectors.joining("\n\n"));
        String llmQuestion = llmQuestion(message, extraction.conditions());
        ChatResponse response = request(context, llmQuestion).call().chatResponse();
        String answer = response == null || response.getResult() == null ? ""
                : AnswerFilter.clean(response.getResult().getOutput().getText());

        String text = understood + "\n\n" + answer + (coreContext ? "\n\n" + cardsText(cards) : "");
        ChatResponseMetadata m = response == null ? null : response.getMetadata();
        return new Answer(text, variant(), found.understood(), llmQuestion, cards, extraction.elapsedMs(), searchMs,
                number(m, "prompt-eval-count"), millis(m, "prompt-eval-duration"), number(m, "eval-count"),
                millis(m, "eval-duration"), millis(m, "load-duration"), millis(m, "total-duration"));
    }

    /** 정책 본문에 중괄호가 있을 수 있어 템플릿을 거치지 않는 UserMessage로 넣는다 */
    private ChatClient.ChatClientRequestSpec request(String context, String question) {
        ChatClient.ChatClientRequestSpec request = chatClient.prompt()
                .messages(new UserMessage("[정책 목록]\n" + context + "\n\n[질문]\n" + question));
        return numCtx > 0 ? request.options(OllamaChatOptions.builder().numCtx(numCtx)) : request;
    }

    private SearchResponse search(PolicyFilter filter, String message) {
        return search(filter, null, message, false);
    }

    /** 실험 13: 질문에 걸린 주제어의 확인용 단어를 붙여 임베딩하고, 상위 결과에 주제어가 있는지 확인한다 */
    private SearchResponse search(PolicyFilter filter, @Nullable String category, String message, boolean regionFirst) {
        String query = rules.expand(category == null ? message : category + " " + message);
        PolicyRepository.Found found = repository.search(filter, category, embeddingModel.embed(query), topK, regionFirst);
        if (found.hits().isEmpty()) {
            return new SearchResponse(filter.understood(), null, null, found.hits());
        }
        String topic = topicNotice(rules.topicTerms(message),
                repository.findByIds(found.hits().stream().map(PolicyRepository.PolicyHit::plcyNo).toList()));
        return new SearchResponse(filter.understood(), regionNotice(filter, found.cityOnly()), topic, found.hits());
    }

    /** 주제어가 있는데 결과 어디에도(정책명·키워드·분류·설명·지원내용) 주제어와 확인용 단어가 없으면 안내 */
    static @Nullable String topicNotice(List<RuleExtractor.TopicTerm> terms, List<Policy> policies) {
        if (terms.isEmpty() || policies.isEmpty()) {
            return null;
        }
        String text = policies.stream()
                .flatMap(p -> Stream.of(p.plcyNm(), p.plcyKywdNm(), p.lclsfNm(), p.mclsfNm(), p.plcyExplnCn(), p.plcySprtCn()))
                .filter(Objects::nonNull).collect(Collectors.joining(" "));
        if (RuleExtractor.mentions(text, terms)) {
            return null;
        }
        String words = terms.stream().map(RuleExtractor.TopicTerm::word).distinct().collect(Collectors.joining("·"));
        return "※ '" + words + "' 관련 정책을 찾지 못했어요. 비슷한 정책을 보여드려요";
    }

    /** 거주지-등록지역 비교와 소득 비교 가능 여부는 Java가 판단한다 */
    private List<PolicyCard> cards(SearchResponse found, PolicyFilter filter) {
        List<String> ids = ids(found);
        Map<String, String> registrars = repository.registrars(ids);
        return repository.findByIds(ids).stream().map(p -> {
            String registrar = registrars.get(p.plcyNo());
            String differentRegion = regions.differentSido(registrar, filter.regionPatterns()) ? registrar : null;
            return PolicyCard.of(p, differentRegion, filter.income() != null);
        }).toList();
    }

    private static List<String> ids(SearchResponse found) {
        return found.hits().stream().map(PolicyRepository.PolicyHit::plcyNo).toList();
    }

    /** 관련 정책 카드와 신청 링크는 LLM이 아니라 Java가 붙인다 (링크를 지어내거나 바꿔 쓰지 않도록) */
    private static String cardsText(List<PolicyCard> cards) {
        StringBuilder sb = new StringBuilder("관련 정책");
        for (int i = 0; i < cards.size(); i++) {
            sb.append("\n").append(cards.get(i).toText(i + 1));
        }
        return sb.toString();
    }

    /**
     * LLM에 넘길 질문. message: 원문, topic(실험 8): 추출된 주제만,
     * stripped(실험 9): 규칙이 찾은 조건 표현을 지운 질문. 비면 일반 소개 요청으로 대신한다.
     */
    private String llmQuestion(String message, PolicyConditions conditions) {
        String q = switch (questionMode) {
            case "topic" -> conditions.topic();
            case "stripped" -> rules.stripConditions(message);
            default -> message;
        };
        return q == null || q.isBlank() ? "청년 지원 정책" : q.strip();
    }

    /**
     * 사용자가 시군을 말했는데 조건에 맞는 정책 중 그 시군 전용이 하나도 없으면 안내한다 (12/14).
     * regionLabel은 "경기도 안양시"처럼 시도가 맨 앞이다.
     */
    static @Nullable String regionNotice(PolicyFilter filter, long cityOnly) {
        if (filter.cityCodes().isEmpty() || cityOnly > 0 || filter.regionLabel() == null) {
            return null;
        }
        String[] parts = filter.regionLabel().split(" ", 2);
        return parts.length < 2 ? null : "※ " + parts[1] + " 전용 정책은 찾지 못해서 " + parts[0] + "·전국 정책을 보여드려요";
    }

    private String variant() {
        return "top-k=" + topK + ", context=" + (coreContext ? "core" : "full")
                + ", num-ctx=" + (numCtx > 0 ? numCtx : "기본")
                + ("message".equals(questionMode) ? "" : ", question=" + questionMode);
    }

    static @Nullable Long number(@Nullable ChatResponseMetadata m, String key) {
        Object v = m == null ? null : m.get(key);
        return v instanceof Number n ? n.longValue() : null;
    }

    static @Nullable Long millis(@Nullable ChatResponseMetadata m, String key) {
        Object v = m == null ? null : m.get(key);
        return v instanceof Duration d ? d.toMillis() : null;
    }
}

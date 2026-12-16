package com.effortdev.youthpolicybot;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * 5단계 웹 화면용 SSE. 이벤트 순서: understood → cards 또는 choices → token… → done (실패 시 failure).
 * 클라이언트 연결이 끊기면 구독이 취소되고, 구독 취소는 Ollama로 가는 스트리밍 요청을 끊는다.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class PolicyStreamController {

    private static final int MAX_MESSAGE_CHARS = 500;

    private final PolicyAnswerService service;

    @GetMapping(value = "/api/policy/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<Object>> stream(@RequestParam String message,
            @RequestParam(required = false) @Nullable String category) {
        if (message.isBlank() || message.length() > MAX_MESSAGE_CHARS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "질문은 1~500자로 입력해 주세요");
        }
        if (category != null && !PolicyAnswerService.CATEGORIES.contains(category)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "알 수 없는 분야입니다");
        }
        long start = System.nanoTime();
        // 추출·검색은 JDBC(블로킹)라 요청 스레드가 아닌 boundedElastic에서 돌린다
        return Mono.fromCallable(() -> service.prepare(message, category))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMapMany(prepared -> events(prepared, start))
                .onErrorResume(e -> {
                    log.warn("스트리밍 답변 실패: {}", e.toString());
                    return Flux.just(event("failure", Map.of("message", "답변을 만들지 못했어요. 잠시 후 다시 시도해 주세요")));
                });
    }

    private Flux<ServerSentEvent<Object>> events(PolicyAnswerService.Prepared p, long start) {
        long cardsMs = elapsedMs(start);
        Flux<ServerSentEvent<Object>> head = Flux.just(
                event("understood", understood(p)),
                p.choices().isEmpty() ? event("cards", p.cards()) : event("choices", p.choices()));
        if (p.request() == null) {
            return head.concatWith(Mono.fromSupplier(() -> event("done", metrics(cardsMs, -1, start, null))));
        }
        AnswerFilter headings = new AnswerFilter();
        AtomicLong firstTokenMs = new AtomicLong(-1);
        AtomicReference<ChatResponseMetadata> last = new AtomicReference<>();
        Flux<ServerSentEvent<Object>> tokens = p.request().stream().chatResponse()
                .doOnNext(r -> last.set(r.getMetadata()))
                .map(r -> headings.apply(text(r)))
                .concatWith(Mono.fromSupplier(headings::finish))
                .filter(t -> !t.isEmpty())
                .doOnNext(t -> firstTokenMs.compareAndSet(-1, elapsedMs(start)))
                .map(t -> event("token", Map.of("t", t)));
        return head.concatWith(tokens)
                .concatWith(Mono.fromSupplier(() -> event("done", metrics(cardsMs, firstTokenMs.get(), start, last.get()))));
    }

    /** 시간은 요청을 받은 때부터 (서버 기준). Ollama 값은 마지막 조각의 메타데이터 */
    private static Map<String, Object> metrics(long cardsMs, long firstTokenMs, long start,
            @Nullable ChatResponseMetadata m) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("cardsMs", cardsMs);
        result.put("firstTokenMs", firstTokenMs < 0 ? null : firstTokenMs);
        result.put("totalMs", elapsedMs(start));
        for (String key : List.of("prompt-eval-count", "eval-count")) {
            result.put(key, PolicyAnswerService.number(m, key));
        }
        for (String key : List.of("prompt-eval-duration", "eval-duration", "load-duration")) {
            result.put(key, PolicyAnswerService.millis(m, key));
        }
        return result;
    }

    /** notice: 시군 전용 정책이 없을 때 안내 (12/14). topicNotice: 결과에 주제어가 없을 때 안내 (실험 13). 없으면 넣지 않는다 */
    private static Map<String, Object> understood(PolicyAnswerService.Prepared p) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("text", p.understood());
        if (p.notice() != null) {
            data.put("notice", p.notice());
        }
        if (p.topicNotice() != null) {
            data.put("topicNotice", p.topicNotice());
        }
        return data;
    }

    private static String text(ChatResponse r) {
        String t = r.getResult() == null ? null : r.getResult().getOutput().getText();
        return t == null ? "" : t;
    }

    /** 토큰은 앞 공백이 SSE에서 깎이지 않도록 문자열이 아니라 JSON({"t": …})으로 보낸다 */
    private static ServerSentEvent<Object> event(String name, Object data) {
        return ServerSentEvent.builder(data).event(name).build();
    }

    private static long elapsedMs(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }
}

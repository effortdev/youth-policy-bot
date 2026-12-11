package com.effortdev.youthpolicybot;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 온통청년 정책 수집 → 정규화 → policy/policy_region 저장 → 임베딩. collect 프로필에서만 동작한다.
 * 실행: --spring.profiles.active=collect --spring.main.web-application-type=none [--limit=100]
 */
@Slf4j
@Profile("collect")
@Component
@RequiredArgsConstructor
public class PolicyCollectRunner implements ApplicationRunner {

    private static final int DEFAULT_LIMIT = 4000;
    private static final int PAGE_SIZE = 100;
    private static final int EMBED_BATCH = 100;

    private final YouthcenterClient client;
    private final JsonMapper jsonMapper;
    private final PolicyNormalizer normalizer;
    private final PolicyRepository repository;
    private final PgVectorStore policyVectorStore;

    /** 필드 → (값 → 건수) */
    private final Map<String, Map<String, Integer>> warnings = new TreeMap<>();

    @Override
    public void run(ApplicationArguments args) {
        int limit = args.containsOption("limit") ? Integer.parseInt(args.getOptionValues("limit").getFirst()) : DEFAULT_LIMIT;

        long t0 = System.nanoTime();
        int[] collected = collect(limit);
        double collectSec = seconds(t0);

        long t1 = System.nanoTime();
        int embedded = embed();
        double embedSec = seconds(t1);

        log.info("===== 수집 요약 =====");
        log.info("수집 {}건 (저장 실패 {}건), {}초", collected[0], collected[1], fmt(collectSec));
        log.info("DB: policy {}건, policy_region {}행, policy_vector {}건",
                repository.count("policy"), repository.count("policy_region"), repository.count("policy_vector"));
        log.info("임베딩 {}건, {}초 (건당 {}초)", embedded, fmt(embedSec), embedded == 0 ? "-" : fmt(embedSec / embedded));
        if (warnings.isEmpty()) {
            log.info("정규화 경고 없음");
        }
        warnings.forEach((field, values) -> log.warn("정규화 경고 [{}] {}건, 값 {}종: {}", field,
                values.values().stream().mapToInt(Integer::intValue).sum(), values.size(), top(values)));
    }

    /** [수집 건수, 저장 실패 건수] */
    private int[] collect(int limit) {
        int collected = 0;
        int failed = 0;
        for (int page = 1; collected < limit; page++) {
            JsonNode list = jsonMapper.readTree(client.fetchPolicies(page, PAGE_SIZE)).path("result").path("youthPolicyList");
            if (list.isEmpty()) {
                break;
            }
            for (JsonNode raw : list) {
                if (collected == limit) {
                    break;
                }
                collected++;
                PolicyNormalizer.Result result = normalizer.normalize(raw);
                result.warnings().forEach(w -> warnings.computeIfAbsent(w.field(), k -> new TreeMap<>()).merge(w.value(), 1, Integer::sum));
                try {
                    repository.upsert(result.policy(), result.zipCodes());
                } catch (DataAccessException e) {
                    failed++;
                    log.error("저장 실패 plcyNo={}: {}", result.policy().plcyNo(), e.getMostSpecificCause().getMessage());
                }
            }
            log.info("수집 page {} → 누적 {}건", page, collected);
        }
        return new int[] {collected, failed};
    }

    private int embed() {
        List<Policy> todo = repository.findNeedingEmbedding();
        log.info("임베딩 대상 {}건 (벡터 없음 또는 수정일 변경)", todo.size());
        long start = System.nanoTime();
        for (int i = 0; i < todo.size(); i += EMBED_BATCH) {
            List<Policy> batch = todo.subList(i, Math.min(i + EMBED_BATCH, todo.size()));
            policyVectorStore.add(batch.stream().map(PolicyCollectRunner::toDocument).toList());
            repository.markEmbedded(batch);
            int done = i + batch.size();
            double elapsed = seconds(start);
            log.info("임베딩 {}/{} 완료, 경과 {}, 남은 예상 {}", done, todo.size(),
                    minutes(elapsed), minutes(elapsed / done * (todo.size() - done)));
        }
        return todo.size();
    }

    private static Document toDocument(Policy p) {
        return new Document(p.plcyNo(), p.embeddingText(), Map.of(
                "plcy_no", p.plcyNo(),
                "plcy_nm", p.plcyNm(),
                "lclsf_nm", Objects.requireNonNullElse(p.lclsfNm(), "")));
    }

    private static String top(Map<String, Integer> values) {
        return values.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(5)
                .map(e -> e.getKey() + "(" + e.getValue() + ")")
                .toList()
                .toString();
    }

    private static double seconds(long startNanos) {
        return (System.nanoTime() - startNanos) / 1e9;
    }

    private static String minutes(double seconds) {
        return "%d분 %02d초".formatted((long) seconds / 60, (long) seconds % 60);
    }

    private static String fmt(double value) {
        return "%.2f".formatted(value);
    }
}

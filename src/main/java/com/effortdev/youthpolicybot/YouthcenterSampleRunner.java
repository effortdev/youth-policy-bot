package com.effortdev.youthpolicybot;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 데이터 파악용 1회성 실행기. sample 프로필에서만 동작한다.
 * ponytail: 탐색용 코드, 수집 파이프라인(DB 저장) 단계에서 대체할 것
 */
@Slf4j
@Profile("sample")
@Component
@RequiredArgsConstructor
public class YouthcenterSampleRunner implements ApplicationRunner {

    private static final int PAGE_SIZE = 50;
    private static final int[] SAMPLE_PAGES = {1, 40, 80};
    private static final Path SAMPLE_DIR = Path.of("docs", "sample");

    private final YouthcenterClient client;
    private final JsonMapper jsonMapper;

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (args.containsOption("category-probe")) {
            probeCategories();
            return;
        }
        Files.createDirectories(SAMPLE_DIR);
        for (int page : SAMPLE_PAGES) {
            String body = client.fetchPolicies(page, PAGE_SIZE);
            String safe = client.scrubKey(body);
            if (!safe.equals(body)) {
                log.warn("page {} 응답에 키 문자열이 포함되어 *** 로 가렸습니다", page);
            }
            Path file = SAMPLE_DIR.resolve("policies_page%d_size%d.json".formatted(page, PAGE_SIZE));
            Files.writeString(file, safe);
            logSummary("sample", page, PAGE_SIZE, safe);
            log.info("  저장: {}", file);
        }
        // 4000이 실제 개수인지 API 상한인지 확인: 4000건 경계 너머 페이지 호출
        logSummary("probe", 81, PAGE_SIZE, client.fetchPolicies(81, PAGE_SIZE));
        logSummary("probe", 41, 100, client.fetchPolicies(41, 100));
    }

    /** 분류별 totCount 합이 4000을 넘으면 전체 totCount는 API 상한이다. */
    private void probeCategories() {
        List<String> categories = List.of("일자리", "주거", "교육･직업훈련", "금융･복지･문화", "참여･기반",
                "복지문화", "참여권리", "교육");
        int sum = 0;
        for (String category : categories) {
            JsonNode result = jsonMapper.readTree(client.fetchPolicies(1, 1, Map.of("lclsfNm", category))).path("result");
            int count = result.path("pagging").path("totCount").asInt(0);
            sum += count;
            log.info("[category] lclsfNm={} -> totCount={}", category, count);
        }
        log.info("[category] 분류별 totCount 합계={}", sum);
        // 필터가 부분 일치인지 확인: '교육' 결과에 '교육･직업훈련'이 섞이는지
        JsonNode list = jsonMapper.readTree(client.fetchPolicies(1, 100, Map.of("lclsfNm", "교육")))
                .path("result").path("youthPolicyList");
        Map<String, Long> names = new java.util.TreeMap<>();
        list.forEach(p -> names.merge(p.path("lclsfNm").asString(""), 1L, Long::sum));
        log.info("[category] lclsfNm=교육 첫 100건의 실제 분류명 분포={}", names);
    }

    private void logSummary(String kind, int page, int size, String body) {
        JsonNode root = jsonMapper.readTree(body);
        JsonNode result = root.path("result");
        log.info("[{}] pageNum={} pageSize={} -> resultCode={} totCount={} 받은 건수={} 최상위 필드={}",
                kind, page, size, root.path("resultCode").asString(""),
                result.path("pagging").path("totCount").asString(""),
                result.path("youthPolicyList").size(), root.propertyNames());
    }
}

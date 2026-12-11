package com.effortdev.youthpolicybot;

import java.net.URI;
import java.util.Map;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

@Slf4j
@Component
public class YouthcenterClient {

    private static final String BASE_URL = "https://www.youthcenter.go.kr/go/ythip/getPlcy";

    private final RestClient restClient;
    private final String apiKey;

    public YouthcenterClient(RestClient youthcenterRestClient, @Value("${youthcenter.api-key}") String apiKey) {
        this.restClient = youthcenterRestClient;
        this.apiKey = apiKey;
    }

    /** 정책 목록 원문 JSON. 키 값은 로그에 남기지 않는다. */
    public String fetchPolicies(int pageNum, int pageSize) {
        return fetchPolicies(pageNum, pageSize, Map.of());
    }

    /** filters: 명세의 선택 파라미터 (예: lclsfNm, zipCd) */
    public String fetchPolicies(int pageNum, int pageSize, Map<String, String> filters) {
        if (apiKey.isBlank()) {
            throw new IllegalStateException("youthcenter.api-key가 설정되지 않았습니다 (.env의 YOUTHCENTER_API_KEY 확인)");
        }
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(BASE_URL)
                .queryParam("apiKeyNm", apiKey)
                .queryParam("pageNum", pageNum)
                .queryParam("pageSize", pageSize)
                .queryParam("pageType", 1)
                .queryParam("rtnType", "json");
        filters.forEach(builder::queryParam);
        URI uri = builder.encode().build().toUri();
        log.info("GET {}", mask(uri.toString()));
        return restClient.get().uri(uri).retrieve().body(String.class);
    }

    /** 응답에 키가 섞여 들어온 경우를 대비해 키 문자열을 가린다. */
    public String scrubKey(String text) {
        return apiKey.isBlank() ? text : text.replace(apiKey, "***");
    }

    static String mask(String url) {
        return url.replaceAll("apiKeyNm=[^&]*", "apiKeyNm=***");
    }
}

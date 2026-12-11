package com.effortdev.youthpolicybot;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Slf4j
@Configuration
public class YouthcenterConfig {

    public YouthcenterConfig(@Value("${youthcenter.api-key}") String apiKey) {
        // 키 값은 절대 출력하지 않는다: 설정 여부와 길이만 기록
        log.info("youthcenter.api-key 설정 여부: {}, 키 길이: {}", !apiKey.isBlank(), apiKey.length());
    }

    @Bean
    RestClient youthcenterRestClient(RestClient.Builder builder) {
        return builder.baseUrl("https://www.youthcenter.go.kr/go/ythip").build();
    }
}

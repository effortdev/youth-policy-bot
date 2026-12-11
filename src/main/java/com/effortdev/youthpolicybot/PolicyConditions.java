package com.effortdev.youthpolicybot;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import org.jspecify.annotations.Nullable;

/**
 * LLM이 질문에서 "추출"만 한 조건. 검증과 코드 변환은 {@link PolicyFilter}가 한다.
 * 모든 필드는 @Nullable이라 JSON 스키마에서 필수가 아니다 (필수면 모델이 값을 지어내게 된다).
 */
public record PolicyConditions(
        @JsonPropertyDescription("사용자가 직접 말한 나이(숫자). 말하지 않았으면 생략")
        @Nullable Integer age,
        @JsonPropertyDescription("사용자가 말한 거주 지역 표현을 질문에 쓴 그대로. 예: '경기도 안양', '평촌'. 말하지 않았으면 생략")
        @Nullable String region,
        @JsonPropertyDescription("기혼·신혼이면 true, 미혼이면 false. 말하지 않았으면 생략")
        @Nullable Boolean married,
        @JsonPropertyDescription("취업 상태 표현을 질문에 쓴 그대로. 예: '미취업자', '직장인'. 말하지 않았으면 생략")
        @Nullable String job,
        @JsonPropertyDescription("소득 표현을 질문에 쓴 그대로. 예: '연봉 3천만 원', '월급 250'. 말하지 않았으면 생략")
        @Nullable String income,
        @JsonPropertyDescription("찾는 지원 분야. 예: '월세', '취업', '창업'. 없으면 생략")
        @Nullable String topic) {
}

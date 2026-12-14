package com.effortdev.youthpolicybot;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class PolicyAnswerServiceTest {

    @Test
    void headingMarksAtLineStartAreRemoved() {
        assertThat(AnswerFilter.clean("## 청년월세 지원\n월세를 지원합니다. #해시는 그대로\n  ### 둘째"))
                .isEqualTo("청년월세 지원\n월세를 지원합니다. #해시는 그대로\n둘째");
    }

    @Test
    void streamingHeadingFilterDropsHashesSplitAcrossChunks() {
        assertThat(stream("##", " 청년", "월세 지원", "\n", "#", "## ", "둘째 줄 #해시")).isEqualTo("청년월세 지원\n둘째 줄 #해시");
    }

    // 정책 지원내용 본문의 주소를 LLM이 옮겨 쓰는 경우가 있다 (12/14 "정책 어떤게있지")
    @Test
    void urlsAreRemovedEvenWhenSplitAcrossChunks() {
        assertThat(stream("도메인 주소 www.ul", "san.go.kr/ulsan", "youth 에서 운영됩니다.")).isEqualTo("도메인 주소 에서 운영됩니다.");
        assertThat(AnswerFilter.clean("울산 플랫폼(https://ulsan.go.kr/x)에서 확인")).isEqualTo("울산 플랫폼에서 확인");
        assertThat(AnswerFilter.clean("자세한 내용은 youth.seoul.go.kr 참고")).isEqualTo("자세한 내용은 참고");
        assertThat(AnswerFilter.clean("월 20만 원, 금리 2.5% 지원합니다.")).isEqualTo("월 20만 원, 금리 2.5% 지원합니다.");
    }

    @Test
    void cityOnlyNoticeOnlyWhenUserNamedCityAndNoneFound() {
        PolicyFilter anyang = filter(List.of("41170", "41171", "41173", "41000"), "경기도 안양시");
        assertThat(PolicyAnswerService.regionNotice(anyang, 0))
                .isEqualTo("※ 안양시 전용 정책은 찾지 못해서 경기도·전국 정책을 보여드려요");
        assertThat(PolicyAnswerService.regionNotice(anyang, 2)).isNull();
        assertThat(PolicyAnswerService.regionNotice(filter(List.of("30%"), "대전광역시"), 0)).isNull();
        assertThat(PolicyAnswerService.regionNotice(filter(List.of(), null), 0)).isNull();
    }

    private static PolicyFilter filter(List<String> patterns, String label) {
        return new PolicyFilter(null, patterns, label, null, null, null, null, List.of(), List.of());
    }

    private static String stream(String... chunks) {
        AnswerFilter f = new AnswerFilter();
        StringBuilder out = new StringBuilder();
        for (String chunk : chunks) {
            out.append(f.apply(chunk));
        }
        return out.append(f.finish()).toString();
    }
}

package com.effortdev.youthpolicybot;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PolicyAnswerServiceTest {

    @Test
    void headingMarksAtLineStartAreRemoved() {
        assertThat(PolicyAnswerService.stripHeadings("## 청년월세 지원\n월세를 지원합니다. #해시는 그대로\n  ### 둘째"))
                .isEqualTo("청년월세 지원\n월세를 지원합니다. #해시는 그대로\n둘째");
    }

    @Test
    void streamingHeadingFilterDropsHashesSplitAcrossChunks() {
        HeadingFilter f = new HeadingFilter();
        StringBuilder out = new StringBuilder();
        for (String chunk : new String[] {"##", " 청년", "월세 지원", "\n", "#", "## ", "둘째 줄 #해시"}) {
            out.append(f.apply(chunk));
        }
        assertThat(out.toString()).isEqualTo("청년월세 지원\n둘째 줄 #해시");
    }
}

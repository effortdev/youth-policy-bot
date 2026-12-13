package com.effortdev.youthpolicybot;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PolicyAnswerServiceTest {

    @Test
    void headingMarksAtLineStartAreRemoved() {
        assertThat(PolicyAnswerService.stripHeadings("## 청년월세 지원\n월세를 지원합니다. #해시는 그대로\n  ### 둘째"))
                .isEqualTo("청년월세 지원\n월세를 지원합니다. #해시는 그대로\n둘째");
    }
}

package com.effortdev.youthpolicybot;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 정책 카드: 판단이 필요한 안내는 Java가 조건이 맞을 때만 붙인다 (실험 6 결론). */
class PolicyCardTest {

    private static Policy policy(Map<String, String> fields) {
        Map<String, String> raw = new HashMap<>(Map.of("plcyNo", "P1", "plcyNm", "테스트 정책"));
        raw.putAll(fields);
        return new PolicyNormalizer().normalize(JsonMapper.builder().build().valueToTree(raw)).policy();
    }

    @Test
    void cardCarriesKeyFieldsAndLink() {
        PolicyCard card = PolicyCard.of(policy(Map.of("sprtTrgtMinAge", "19", "sprtTrgtMaxAge", "39",
                "earnCndSeCd", "0043003", "earnEtcCn", "중위소득 48% 이하", "aplyPrdSeCd", "0057002",
                "refUrlAddr1", "https://ref.example")), null, false);

        assertThat(card.age()).isEqualTo("19~39세");
        assertThat(card.income()).isEqualTo("기타 조건 있음");
        assertThat(card.incomeDetail()).isEqualTo("중위소득 48% 이하");
        assertThat(card.applyPeriod()).isEqualTo("상시");
        assertThat(card.url()).isEqualTo("https://ref.example");
        assertThat(card.regionNotice()).isNull();
        assertThat(card.incomeNotice()).isNull();
    }

    @Test
    void regionNoticeOnlyWhenRegistrarRegionDiffers() {
        Policy p = policy(Map.of());

        assertThat(PolicyCard.of(p, "대구광역시", false).regionNotice())
                .isEqualTo("등록 지역(대구광역시)이 거주지와 달라요. 대구광역시로 이주·귀환하는 경우 대상일 수 있어요");
        assertThat(PolicyCard.of(p, null, false).regionNotice()).isNull();
    }

    @Test
    void incomeNoticeOnlyWhenUserGaveIncomeAndCriterionIsNotAnAmount() {
        Policy median = policy(Map.of("earnCndSeCd", "0043003", "earnEtcCn", "중위소득 48% 이하"));
        Policy amount = policy(Map.of("earnCndSeCd", "0043002", "earnMaxAmt", "5000"));
        Policy any = policy(Map.of("earnCndSeCd", "0043001"));

        assertThat(PolicyCard.of(median, null, true).incomeNotice())
                .isEqualTo("연소득과 이 정책의 소득 기준(중위소득 등)은 직접 비교할 수 없어요. 기준을 확인해 주세요");
        assertThat(PolicyCard.of(median, null, false).incomeNotice()).isNull();
        // 연소득 금액 기준은 SQL 필터가 이미 걸렀고, 무관은 안내가 필요 없다
        assertThat(PolicyCard.of(amount, null, true).incomeNotice()).isNull();
        assertThat(PolicyCard.of(any, null, true).incomeNotice()).isNull();
    }

    @Test
    void textShowsNoticesOnlyWhenPresent() {
        Policy p = policy(Map.of("plcyNm", "귀환 정책", "aplyPrdSeCd", "0057002", "earnCndSeCd", "0043001",
                "aplyUrlAddr", "https://apply.example"));

        assertThat(PolicyCard.of(p, null, false).toText(1))
                .isEqualTo("1. 귀환 정책\n   나이 제한 없음 · 소득 무관 · 상시\n   https://apply.example");
        assertThat(PolicyCard.of(p, "대구광역시", false).toText(1)).endsWith(
                "\n   ※ 등록 지역(대구광역시)이 거주지와 달라요. 대구광역시로 이주·귀환하는 경우 대상일 수 있어요");
    }

    @Test
    void linkWithoutSchemeGetsHttps() {
        assertThat(PolicyCard.of(policy(Map.of("aplyUrlAddr", "plus.gov.kr")), null, false).url())
                .isEqualTo("https://plus.gov.kr");
        assertThat(PolicyCard.of(policy(Map.of("aplyUrlAddr", "http://old.example")), null, false).url())
                .isEqualTo("http://old.example");
        assertThat(PolicyCard.of(policy(Map.of()), null, false).url()).isNull();
    }
}

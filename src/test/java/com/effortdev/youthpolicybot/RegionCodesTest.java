package com.effortdev.youthpolicybot;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RegionCodesTest {

    private static final RegionCodes REGIONS = new RegionCodes();

    @Test
    void cityNameExpandsToItsDistrictsAndParentCodes() {
        for (String text : new String[] {"안양", "안양시", "경기도 안양", "경기 안양시", "안양에"}) {
            RegionCodes.Resolution r = REGIONS.resolve(text);
            assertThat(r.problem()).as(text).isNull();
            assertThat(r.label()).as(text).isEqualTo("경기도 안양시");
            assertThat(r.patterns()).as(text).containsExactlyInAnyOrder("41170", "41171", "41173", "41000");
        }
    }

    @Test
    void districtAndNeighborhoodNamesResolveToOneDistrict() {
        assertThat(REGIONS.resolve("분당").patterns()).containsExactlyInAnyOrder("41135", "41130", "41000");
        assertThat(REGIONS.resolve("분당").label()).isEqualTo("경기도 성남시 분당구");
        assertThat(REGIONS.resolve("안양시 동안구").patterns()).contains("41173").doesNotContain("41171");
        assertThat(REGIONS.resolve("평촌").label()).isEqualTo("경기도 안양시 동안구");
        assertThat(REGIONS.resolve("일산").patterns()).contains("41285", "41287").doesNotContain("41281");
        assertThat(REGIONS.resolve("서울 중구").patterns()).containsExactlyInAnyOrder("11140", "11000");
    }

    @Test
    void provinceOnlyMatchesEveryCodeInTheProvince() {
        assertThat(REGIONS.resolve("부산").patterns()).containsExactly("26%");
        assertThat(REGIONS.resolve("부산").label()).isEqualTo("부산광역시");
        assertThat(REGIONS.resolve("세종").patterns()).containsExactly("36%");
        // "제주"는 시도이자 제주시: 넓은 쪽(시도 전체)으로 본다
        assertThat(REGIONS.resolve("제주").patterns()).containsExactly("50%");
        assertThat(REGIONS.resolve("제주 서귀포").label()).isEqualTo("제주특별자치도 서귀포시");
    }

    @Test
    void newProvinceCodesAreUsed() {
        assertThat(REGIONS.resolve("강원도 춘천").patterns()).containsExactlyInAnyOrder("51110", "51000");
        assertThat(REGIONS.resolve("전주").patterns()).contains("52111", "52113");
        assertThat(REGIONS.resolve("경기 광주").patterns()).containsExactlyInAnyOrder("41610", "41000");
    }

    @Test
    void ambiguousOrUnknownRegionsAreRejected() {
        assertThat(REGIONS.resolve("광주").problem()).contains("여러 지역");
        assertThat(REGIONS.resolve("중구").problem()).contains("여러 지역");
        assertThat(REGIONS.resolve("인천 중구").problem()).isNotNull();
        assertThat(REGIONS.resolve("없는마을").problem()).isNotNull();
        assertThat(REGIONS.resolve("  ").problem()).isNotNull();
    }
}

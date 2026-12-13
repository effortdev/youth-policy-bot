package com.effortdev.youthpolicybot;

import org.jspecify.annotations.Nullable;

/**
 * 답변과 별도로 Java가 만든 정책 카드. 자격 판단에 쓰일 값과 안내는 LLM을 거치지 않는다 (실험 6 결론).
 * regionNotice: 사용자가 말한 거주 시도와 등록 기관 시도가 다를 때만.
 * incomeNotice: 사용자가 소득을 말했고 정책 기준이 금액이 아닐 때(중위소득 % 등)만.
 */
public record PolicyCard(String plcyNo, String name, String age, @Nullable String income,
        @Nullable String incomeDetail, @Nullable String applyPeriod, @Nullable String url,
        @Nullable String regionNotice, @Nullable String incomeNotice) {

    private static final int TEXT_INCOME_CHARS = 80;

    /** differentRegion: 거주 시도와 다른 등록 기관 시도 이름 (같거나 비교할 수 없으면 null) */
    static PolicyCard of(Policy p, @Nullable String differentRegion, boolean userGaveIncome) {
        String region = differentRegion == null ? null
                : "등록 지역(" + differentRegion + ")이 거주지와 달라요. " + differentRegion + "로 이주·귀환하는 경우 대상일 수 있어요";
        String income = userGaveIncome && !p.incomeComparable()
                ? "연소득과 이 정책의 소득 기준(중위소득 등)은 직접 비교할 수 없어요. 기준을 확인해 주세요" : null;
        String url = p.aplyUrlAddr() != null ? p.aplyUrlAddr() : p.refUrlAddr1();
        return new PolicyCard(p.plcyNo(), p.plcyNm(), p.ageText(), p.incomeSummary(), p.earnEtcCn(), p.applyText(),
                withScheme(url), region, income);
    }

    /** 원본에 "plus.gov.kr"처럼 scheme 없이 저장된 링크가 있다 */
    private static @Nullable String withScheme(@Nullable String url) {
        return url == null || url.startsWith("http://") || url.startsWith("https://") ? url : "https://" + url;
    }

    /** 텍스트 답변 뒤에 붙이는 형태. 값이 없는 칸과 안내는 생략한다. */
    String toText(int n) {
        StringBuilder sb = new StringBuilder(n + ". " + name + "\n   나이 " + age);
        String incomeText = incomeDetail != null ? incomeDetail : income;
        if (incomeText != null) {
            sb.append(" · 소득 ").append(incomeText.length() <= TEXT_INCOME_CHARS
                    ? incomeText : incomeText.substring(0, TEXT_INCOME_CHARS) + "…");
        }
        if (applyPeriod != null) {
            sb.append(" · ").append(applyPeriod);
        }
        for (String line : new String[] {url, regionNotice == null ? null : "※ " + regionNotice,
                incomeNotice == null ? null : "※ " + incomeNotice}) {
            if (line != null) {
                sb.append("\n   ").append(line);
            }
        }
        return sb.toString();
    }
}

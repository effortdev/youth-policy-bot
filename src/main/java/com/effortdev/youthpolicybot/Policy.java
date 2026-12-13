package com.effortdev.youthpolicybot;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 정규화된 정책 1건 = policy 테이블 1행 (컬럼명은 컴포넌트명의 snake_case). */
public record Policy(
        String plcyNo,
        String plcyNm,
        String plcyKywdNm,
        String lclsfNmRaw,
        String mclsfNmRaw,
        String lclsfNm,
        String mclsfNm,
        String plcyExplnCn,
        String plcySprtCn,
        String addAplyQlfcCndCn,
        String ptcpPrpTrgtCn,
        Integer minAge,
        Integer maxAge,
        String ageLmtYn,
        String earnCndSeCd,
        Integer earnMinAmt,
        Integer earnMaxAmt,
        String earnEtcCn,
        String mrgSttsCd,
        String aplyPrdSeCd,
        LocalDate aplyBgngYmd,
        LocalDate aplyEndYmd,
        LocalDate bizPrdBgngYmd,
        LocalDate bizPrdEndYmd,
        String jobCd,
        String schoolCd,
        String sbizCd,
        String plcyMajorCd,
        String sprvsnInstCdNm,
        String operInstCdNm,
        String plcyAplyMthdCn,
        String sbmsnDcmntCn,
        String srngMthdCn,
        String etcMttrCn,
        String aplyUrlAddr,
        String refUrlAddr1,
        String refUrlAddr2,
        LocalDateTime frstRegDt,
        LocalDateTime lastMdfcnDt,
        String rawJson) {

    static final String EARN_ANY = "0043001";
    static final String EARN_ANNUAL = "0043002";
    static final String EARN_ETC = "0043003";
    private static final int CORE_SUPPORT_CHARS = 400;

    /** docs/data-analysis.md §10 임베딩 텍스트 템플릿. 값이 없는 줄은 생략한다. */
    public String embeddingText() {
        List<String> lines = new ArrayList<>();
        lines.add("## " + plcyNm);
        add(lines, "분류", lclsfNm == null ? null : lclsfNm + (mclsfNm == null ? "" : " > " + mclsfNm));
        add(lines, "설명", plcyExplnCn);
        add(lines, "지원내용", plcySprtCn);
        add(lines, "나이", ageText());
        add(lines, "소득", earnText());
        add(lines, "추가자격", addAplyQlfcCndCn);
        add(lines, "참여제한", ptcpPrpTrgtCn);
        add(lines, "결혼", marriageText());
        add(lines, "신청기간", applyPeriodText());
        return String.join("\n", lines);
    }

    /**
     * 답변 C안용 핵심 필드: 정책명, 지원내용(앞 400자), 나이, 소득, 소득 조건 원문, 결혼, 신청기간, 등록 기관.
     * 링크는 넣지 않는다. registrarSido는 등록 기관이 시도일 때만, regionDiffers는 사용자 거주 시도와 다를 때만.
     */
    public String coreText(String registrarSido, boolean regionDiffers) {
        List<String> lines = new ArrayList<>();
        lines.add("## " + plcyNm);
        add(lines, "지원내용", plcySprtCn == null || plcySprtCn.length() <= CORE_SUPPORT_CHARS
                ? plcySprtCn : plcySprtCn.substring(0, CORE_SUPPORT_CHARS) + "…");
        add(lines, "나이", ageText());
        add(lines, "소득", incomeSummary());
        add(lines, "소득 조건 원문", earnEtcCn);
        add(lines, "결혼", marriageText());
        add(lines, "신청기간", "0057001".equals(aplyPrdSeCd) && aplyBgngYmd != null
                ? "기간 " + applyPeriodText() : applyPeriodText());
        add(lines, "등록 기관", registrarSido);
        if (regionDiffers) {
            lines.add(REGION_DIFFERS);
        }
        return String.join("\n", lines);
    }

    static final String REGION_DIFFERS = "※ 거주지와 등록 지역이 다름: 해당 지역으로 이주·귀환하는 경우 대상일 수 있음";

    /** 코드 기준 소득 요약. 원문(earnEtcCn)은 coreText에서 따로 싣는다. */
    private String incomeSummary() {
        return switch (earnCndSeCd == null ? "" : earnCndSeCd) {
            case EARN_ANY -> "무관";
            case EARN_ANNUAL -> annualText();
            case EARN_ETC -> earnEtcCn != null ? "기타 조건 있음" : "기타 조건 있음 (세부 내용 확인 필요)";
            default -> null;
        };
    }

    private String marriageText() {
        return switch (mrgSttsCd == null ? "" : mrgSttsCd) {
            case "0055001" -> "기혼";
            case "0055002" -> "미혼";
            default -> null;
        };
    }

    private String ageText() {
        if (minAge == null && maxAge == null) {
            return "제한 없음";
        }
        if (minAge == null) {
            return maxAge + "세 이하";
        }
        return maxAge == null ? minAge + "세 이상" : minAge + "~" + maxAge + "세";
    }

    private String earnText() {
        if (earnCndSeCd == null) {
            return earnEtcCn;
        }
        return switch (earnCndSeCd) {
            case EARN_ANY -> "무관";
            case EARN_ANNUAL -> joinNonNull(annualText(), earnEtcCn);
            // 0043003(기타): 금액이 0이어도 조건이 있다. 본문이 비어 있으면 확인이 필요하다고 남긴다.
            case EARN_ETC -> earnEtcCn != null ? earnEtcCn : "소득 조건 있음 (세부 내용 확인 필요)";
            default -> earnEtcCn;
        };
    }

    /** 0043002(연소득): 금액이 없어도 조건이 있으므로 소득 줄을 빼지 않는다. */
    private String annualText() {
        if (earnMinAmt != null && earnMaxAmt != null) {
            return "연소득 " + earnMinAmt + "만~" + earnMaxAmt + "만 원";
        }
        if (earnMaxAmt != null) {
            return "연소득 " + earnMaxAmt + "만 원 이하";
        }
        return earnMinAmt != null ? "연소득 " + earnMinAmt + "만 원 이상" : "소득 조건 있음 (세부 내용 확인 필요)";
    }

    private String applyPeriodText() {
        if (aplyPrdSeCd == null) {
            return null;
        }
        return switch (aplyPrdSeCd) {
            case "0057001" -> aplyBgngYmd == null ? null : aplyBgngYmd + "~" + aplyEndYmd;
            case "0057002" -> "상시";
            case "0057003" -> "마감";
            default -> null;
        };
    }

    private static String joinNonNull(String a, String b) {
        if (a == null) {
            return b;
        }
        return b == null ? a : a + " (" + b + ")";
    }

    private static void add(List<String> lines, String label, String value) {
        if (value != null && !value.isBlank()) {
            lines.add(label + ": " + value);
        }
    }
}

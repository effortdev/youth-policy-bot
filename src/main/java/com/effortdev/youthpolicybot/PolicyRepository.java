package com.effortdev.youthpolicybot;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
public class PolicyRepository {

    /** policy 컬럼 = Policy 레코드 컴포넌트의 snake_case (raw_json만 jsonb 변환 필요) */
    private static final List<String> COLUMNS = Arrays.stream(Policy.class.getRecordComponents())
            .map(c -> c.getName().replaceAll("([A-Z])", "_$1").toLowerCase())
            .toList();

    private static final String UPSERT = "INSERT INTO policy (" + String.join(", ", COLUMNS) + ", collected_at) VALUES ("
            + COLUMNS.stream().map(c -> c.equals("raw_json") ? "CAST(:rawJson AS jsonb)" : ":" + camel(c))
                    .collect(Collectors.joining(", "))
            + ", now()) ON CONFLICT (plcy_no) DO UPDATE SET "
            + COLUMNS.stream().filter(c -> !c.equals("plcy_no")).map(c -> c + " = EXCLUDED." + c)
                    .collect(Collectors.joining(", "))
            + ", collected_at = EXCLUDED.collected_at";

    private static final String SELECT = "SELECT " + COLUMNS.stream()
            .map(c -> c.equals("raw_json") ? "raw_json::text AS raw_json" : c)
            .collect(Collectors.joining(", ")) + " FROM policy p";

    private final JdbcClient jdbcClient;
    private final JdbcTemplate jdbcTemplate;

    /** 같은 plcy_no는 덮어쓰고, 지역은 전부 지운 뒤 다시 넣는다. */
    @Transactional
    public void upsert(Policy policy, List<String> zipCodes) {
        jdbcClient.sql(UPSERT).paramSource(policy).update();
        jdbcTemplate.update("DELETE FROM policy_region WHERE plcy_no = ?", policy.plcyNo());
        jdbcTemplate.batchUpdate("INSERT INTO policy_region (plcy_no, zip_cd) VALUES (?, ?)",
                zipCodes.stream().map(zip -> new Object[] {policy.plcyNo(), zip}).toList());
    }

    /** 벡터가 없거나, 임베딩 이후 수정일(last_mdfcn_dt)이 바뀐 정책 */
    public List<Policy> findNeedingEmbedding() {
        return jdbcClient.sql(SELECT + """
                 WHERE NOT EXISTS (SELECT 1 FROM policy_vector v WHERE v.id = p.plcy_no)
                    OR p.embedded_mdfcn_dt IS DISTINCT FROM p.last_mdfcn_dt
                 ORDER BY p.plcy_no
                """).query(Policy.class).list();
    }

    public record PolicyHit(String plcyNo, String plcyNm, String content, double distance) {
    }

    /** cityOnly: 조건에 맞는 정책 중 사용자 시군 전용(지역 행이 모두 그 시군)인 정책 수 */
    public record Found(List<PolicyHit> hits, long cityOnly) {
    }

    private record Row(PolicyHit hit, long cityOnly) {
    }

    /** 거리 상위 이만큼 안에서만 정책인프라구축을 뒤로 미룬다. 전체에서 미루면 행정 사업을 찾는 질문에 무관한 정책이 채워진다 */
    private static final int CANDIDATES = 20;

    /**
     * SQL 필터 + 벡터 거리 정렬을 쿼리 하나로. 사용자가 말하지 않은 조건은 WHERE에 넣지 않는다.
     * 마감(0057003)과 종료일이 지난 정책은 항상 제외한다.
     * 정렬 (12/14): 거리 상위 {@link #CANDIDATES}건 안에서 중분류 정책인프라구축(포털·홍보·위원회 등)을 뒤로 미룬다.
     * regionFirst(분야 버튼으로 온 막연한 질문)면 지역 단계(사용자 시군 전용 → 시도 전용 → 여러 시도·전국)를 거리보다 먼저 본다.
     * 주제 있는 질문에 지역 단계를 먼저 쓰면 관련 있는 전국 정책이 밀려나 거리순을 유지한다 (12/14 시뮬레이션).
     */
    // ponytail: 필터 후 전체 거리 계산(HNSW 미사용). 4,000건은 수 ms. 수만 건이면 hnsw.iterative_scan 검토.
    public Found search(PolicyFilter f, @Nullable String category, float[] queryEmbedding, int topK,
            boolean regionFirst) {
        Map<String, Object> params = new HashMap<>();
        StringBuilder sql = new StringBuilder("SELECT p.plcy_no, p.plcy_nm, v.content, v.embedding <=> CAST(:q AS vector) AS distance, "
                + regionTier(f, params) + " AS tier, "
                + "COALESCE('정책인프라구축' = ANY(string_to_array(p.mclsf_nm, ',')), FALSE) AS infra");
        sql.append("""

                  FROM policy p JOIN policy_vector v ON v.id = p.plcy_no
                 WHERE p.aply_prd_se_cd IS DISTINCT FROM '0057003'
                   AND (p.aply_end_ymd IS NULL OR p.aply_end_ymd >= CURRENT_DATE)
                """);
        params.put("q", Arrays.toString(queryEmbedding));
        if (f.age() != null) {
            sql.append(" AND (p.min_age IS NULL OR p.min_age <= :age) AND (p.max_age IS NULL OR p.max_age >= :age)");
            params.put("age", f.age());
        }
        if (!f.regionPatterns().isEmpty()) {
            // 지역 행이 없는 정책은 지역 조건을 모르므로 남긴다
            sql.append("""
                     AND (NOT EXISTS (SELECT 1 FROM policy_region r WHERE r.plcy_no = p.plcy_no)
                          OR EXISTS (SELECT 1 FROM policy_region r
                                      WHERE r.plcy_no = p.plcy_no AND r.zip_cd LIKE ANY (ARRAY[:zips])))
                    """);
            params.put("zips", f.regionPatterns());
        }
        if (f.married() != null) {
            // 기혼이면 미혼 대상(0055002)을, 미혼이면 기혼 대상(0055001)을 뺀다
            sql.append(" AND p.mrg_stts_cd IS DISTINCT FROM :excludedMrg");
            params.put("excludedMrg", f.married() ? "0055002" : "0055001");
            if (!f.married()) {
                // 결혼 코드가 제한없음이어도 정책명이 신혼·예비부부 대상이면 뺀다.
                // "신혼부부 등", "청년·신혼부부"처럼 대상을 나열한 이름은 남긴다 (\u00b7 ·, \uff65 ･)
                sql.append(" AND NOT (p.plcy_nm ~ '신혼|예비부부' AND p.plcy_nm !~ '등|및|\\u00b7|\\uff65|,')");
            }
        }
        if (f.jobCode() != null) {
            // 제한없음(0013010)·기타(0013009)·미입력은 남긴다
            sql.append(" AND (p.job_cd IS NULL OR p.job_cd ~ ('0013010|0013009|' || :job))");
            params.put("job", f.jobCode());
        }
        if (f.income() != null) {
            // 0043002(연소득)이고 금액 범위를 확실히 벗어날 때만 뺀다. 금액이 NULL이면 남긴다.
            sql.append(" AND NOT COALESCE(p.earn_cnd_se_cd = '0043002'"
                    + " AND (p.earn_max_amt < :income OR p.earn_min_amt > :income), FALSE)");
            params.put("income", f.income());
        }
        if (category != null) {
            // 분야 버튼(5단계). lclsf_nm은 "교육,교육"처럼 쉼표로 묶인 값이 있다
            sql.append(" AND :category = ANY(string_to_array(p.lclsf_nm, ','))");
            params.put("category", category);
        }
        String order = regionFirst ? "tier, distance" : "distance";
        String ranked = "SELECT * FROM (SELECT f.*, COUNT(*) FILTER (WHERE tier = 0) OVER () AS city_only FROM ("
                + sql + ") f ORDER BY " + order + " LIMIT :candidates) c ORDER BY infra, " + order + " LIMIT :topK";
        params.put("candidates", CANDIDATES);
        params.put("topK", topK);
        List<Row> rows = jdbcClient.sql(ranked).params(params)
                .query((rs, i) -> new Row(new PolicyHit(rs.getString("plcy_no"), rs.getString("plcy_nm"),
                        rs.getString("content"), rs.getDouble("distance")), rs.getLong("city_only")))
                .list();
        return new Found(rows.stream().map(Row::hit).toList(), rows.isEmpty() ? 0 : rows.getFirst().cityOnly());
    }

    /** 0: 지역 행이 모두 사용자 시군, 1: 모두 사용자 시도, 2: 그 밖 (여러 시도·전국, 지역 행 없음, 지역을 말하지 않음) */
    private static String regionTier(PolicyFilter f, Map<String, Object> params) {
        if (f.regionPatterns().isEmpty()) {
            return "2";
        }
        String cityOnly = "FALSE";
        if (!f.cityCodes().isEmpty()) {
            cityOnly = "NOT EXISTS (SELECT 1 FROM policy_region r WHERE r.plcy_no = p.plcy_no"
                    + " AND NOT r.zip_cd = ANY (ARRAY[:cities]))";
            params.put("cities", f.cityCodes());
        }
        params.put("sido", f.regionPatterns().getFirst().substring(0, 2) + "%");
        return "CASE WHEN NOT EXISTS (SELECT 1 FROM policy_region r WHERE r.plcy_no = p.plcy_no) THEN 2"
                + " WHEN " + cityOnly + " THEN 0"
                + " WHEN NOT EXISTS (SELECT 1 FROM policy_region r WHERE r.plcy_no = p.plcy_no AND r.zip_cd NOT LIKE :sido)"
                + " THEN 1 ELSE 2 END";
    }

    /** plcy_no 순서를 유지해서 돌려준다 */
    public List<Policy> findByIds(List<String> plcyNos) {
        if (plcyNos.isEmpty()) {
            return List.of();
        }
        Map<String, Policy> byId = new HashMap<>();
        jdbcClient.sql(SELECT + " WHERE p.plcy_no IN (:ids)").param("ids", plcyNos).query(Policy.class).list()
                .forEach(p -> byId.put(p.plcyNo(), p));
        return plcyNos.stream().map(byId::get).toList();
    }

    /** 정책번호 → 등록 상위기관명(rgtrHghrkInstCdNm). 컬럼이 없어 원본 JSON에서 읽는다. 값이 없으면 빠진다 */
    public Map<String, String> registrars(List<String> plcyNos) {
        if (plcyNos.isEmpty()) {
            return Map.of();
        }
        Map<String, String> result = new HashMap<>();
        jdbcClient.sql("SELECT plcy_no, raw_json ->> 'rgtrHghrkInstCdNm' AS nm FROM policy WHERE plcy_no IN (:ids)")
                .param("ids", plcyNos)
                .query((RowCallbackHandler) rs -> {
                    if (rs.getString("nm") != null) {
                        result.put(rs.getString("plcy_no"), rs.getString("nm"));
                    }
                });
        return result;
    }

    public void markEmbedded(List<Policy> policies) {
        jdbcTemplate.batchUpdate("UPDATE policy SET embedded_mdfcn_dt = ? WHERE plcy_no = ?",
                policies.stream().map(p -> new Object[] {p.lastMdfcnDt(), p.plcyNo()}).toList());
    }

    public long count(String table) {
        if (!List.of("policy", "policy_region", "policy_vector").contains(table)) {
            throw new IllegalArgumentException("unknown table: " + table);
        }
        return jdbcClient.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }

    private static String camel(String snake) {
        StringBuilder sb = new StringBuilder();
        boolean upper = false;
        for (char ch : snake.toCharArray()) {
            if (ch == '_') {
                upper = true;
            } else {
                sb.append(upper ? Character.toUpperCase(ch) : ch);
                upper = false;
            }
        }
        return sb.toString();
    }
}

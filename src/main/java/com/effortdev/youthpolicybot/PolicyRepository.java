package com.effortdev.youthpolicybot;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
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

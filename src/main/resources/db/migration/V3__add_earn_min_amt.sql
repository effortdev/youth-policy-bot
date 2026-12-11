-- 4-B: 연소득(0043002) 최소 금액 보관. 기존 행은 raw_json에서 채운다 (API 재수집 없이).
ALTER TABLE policy ADD COLUMN earn_min_amt INT;
COMMENT ON COLUMN policy.earn_min_amt IS '연소득 최소 금액(만 원). 0043002이고 0보다 클 때만';

UPDATE policy
   SET earn_min_amt = (raw_json ->> 'earnMinAmt')::int
 WHERE earn_cnd_se_cd = '0043002'
   AND raw_json ->> 'earnMinAmt' ~ '^\s*[0-9]+\s*$'
   AND (raw_json ->> 'earnMinAmt')::int > 0;

-- 소득 줄 텍스트가 바뀌는 정책(금액 없음 또는 최소 금액 있음)만 다시 임베딩되도록 표시
UPDATE policy
   SET embedded_mdfcn_dt = NULL
 WHERE earn_cnd_se_cd = '0043002'
   AND (earn_max_amt IS NULL OR earn_min_amt IS NOT NULL);

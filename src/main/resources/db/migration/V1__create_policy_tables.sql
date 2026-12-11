-- 온통청년 정책 (설계: docs/data-analysis.md §10)
CREATE TABLE policy (
    plcy_no                VARCHAR(30) PRIMARY KEY,
    plcy_nm                VARCHAR(500) NOT NULL,
    plcy_kywd_nm           VARCHAR(500),
    lclsf_nm_raw           VARCHAR(200),
    mclsf_nm_raw           VARCHAR(300),
    lclsf_nm               VARCHAR(200),
    mclsf_nm               VARCHAR(300),
    plcy_expln_cn          TEXT,
    plcy_sprt_cn           TEXT,
    add_aply_qlfc_cnd_cn   TEXT,
    ptcp_prp_trgt_cn       TEXT,
    min_age                INT,
    max_age                INT,
    age_lmt_yn             CHAR(1),
    earn_cnd_se_cd         VARCHAR(7),
    earn_max_amt           INT,
    earn_etc_cn            TEXT,
    mrg_stts_cd            VARCHAR(7),
    aply_prd_se_cd         VARCHAR(7),
    aply_bgng_ymd          DATE,
    aply_end_ymd           DATE,
    biz_prd_bgng_ymd       DATE,
    biz_prd_end_ymd        DATE,
    job_cd                 VARCHAR(200),
    school_cd              VARCHAR(200),
    sbiz_cd                VARCHAR(200),
    plcy_major_cd          VARCHAR(200),
    sprvsn_inst_cd_nm      VARCHAR(200),
    oper_inst_cd_nm        VARCHAR(200),
    plcy_aply_mthd_cn      TEXT,
    sbmsn_dcmnt_cn         TEXT,
    srng_mthd_cn           TEXT,
    etc_mttr_cn            TEXT,
    aply_url_addr          VARCHAR(1000),
    ref_url_addr1          VARCHAR(1000),
    ref_url_addr2          VARCHAR(1000),
    frst_reg_dt            TIMESTAMP,
    last_mdfcn_dt          TIMESTAMP,
    embedded_mdfcn_dt      TIMESTAMP,
    raw_json               JSONB NOT NULL,
    collected_at           TIMESTAMP NOT NULL
);

COMMENT ON COLUMN policy.min_age IS 'NULL = 하한 없음';
COMMENT ON COLUMN policy.max_age IS 'NULL = 상한 없음';
COMMENT ON COLUMN policy.age_lmt_yn IS '원본 보존, 의미 미확정이라 필터 미사용';
COMMENT ON COLUMN policy.earn_max_amt IS '0043002(연소득)일 때만, 단위 만 원';
COMMENT ON COLUMN policy.embedded_mdfcn_dt IS '마지막으로 임베딩한 시점의 last_mdfcn_dt';

CREATE TABLE policy_region (
    plcy_no  VARCHAR(30) NOT NULL REFERENCES policy (plcy_no) ON DELETE CASCADE,
    zip_cd   CHAR(5)     NOT NULL,
    PRIMARY KEY (plcy_no, zip_cd)
);

CREATE INDEX idx_policy_region_zip_cd ON policy_region (zip_cd);

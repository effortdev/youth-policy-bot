# 온통청년 청년정책 API 데이터 분석 및 DB 설계안

- 분석일: 2026-12-11
- 대상: `GET https://www.youthcenter.go.kr/go/ythip/getPlcy` (명세: [youthcenter-api.md](youthcenter-api.md))
- 표본: `pageSize=50`으로 1·40·80페이지 각 50건, 총 150건 (`docs/sample/`, git 제외)
- 재현: `java -jar build/libs/...jar --spring.profiles.active=sample --spring.main.web-application-type=none [--category-probe]`

> 150건 표본 기준 추정이 많다. 코드 의미는 코드정의서를 받으면 확정한다.

## 1. 응답 구조

```
{ resultCode, resultMessage, result: { pagging: { totCount, pageNum, pageSize }, youthPolicyList: [ ... ] } }
```

- `pagging` 철자 그대로. 정책 1건은 필드 60개, **모든 값이 문자열**(숫자·날짜 포함).
- 명세의 `sBizCd`는 실제로 `sbizCd`. 나머지 59개 필드명은 명세와 일치.
- 정렬: 최초등록일시(`frstRegDt`) 최신순. 1페이지 2026-11~12월, 80페이지 2024-01~2025-01월 등록분.
- 승인상태 `plcyAprvSttsCd`는 150건 모두 `0044002` (승인된 정책만 제공되는 것으로 추정).
- 마감된 정책도 포함: 신청기간이 있는 65건 중 43건이 이미 종료.

## 2. totCount 4000 → API 상한 (결정: 최신 4000건 기준 수집)

| 확인 | 결과 |
|---|---|
| 필터 없이 totCount | 4000 |
| pageSize 50 × 81페이지, pageSize 100 × 41페이지 | 0건 (4001번째 이후 없음) |
| 분류(`lclsfNm`)별 totCount | 일자리 1500, 주거 428, 교육･직업훈련 419, 금융･복지･문화 604, 참여･기반 352, 복지문화 354, 참여권리 196, 교육 615 → 합계 4468 |
| 필터 일치 방식 | **부분 일치**: `교육` 결과 첫 100건이 모두 `교육･직업훈련` → 중복 제외 합계 **4049** |

- 중복을 빼도 4000 초과이고, 확인하지 못한 분류가 더 있을 수 있으므로 실제 정책 수는 4000보다 많다.
- 전체 목록은 최신 등록순 4000건까지만 조회된다.
- **결정**: 최신 4000건 기준으로 수집한다.
- 참고: `일자리`가 정확히 1500건이라 필터 조회에도 별도 상한이 있을 수 있다(미확인).

## 3. 필드별 빈 값 비율 (공백만 있는 값도 빈 값)

거의 비지 않음(0~3%): 정책번호·명·설명·지원내용, 분류, 나이, 소득코드, `zipCd`, 각종 코드, 등록·수정일시

| 필드 | 전체 | p1 | p40 | p80 | 공백만 |
|---|---|---|---|---|---|
| aplyYmd (신청기간) | 57% | 34% | 68% | 68% | 0 |
| bizPrdBgngYmd / bizPrdEndYmd | 48% | 24% | 50% | 70% | 71 (공백 8칸) |
| operInstCd | 19% | 24% | 24% | 8% | 28 |
| sprtArvlSeqYn | 8% | 24% | 0% | 0% | 12 (공백 1칸) |
| srngMthdCn (심사방법) | 45% | 6% | 72% | 56% | 0 |
| sbmsnDcmntCn (제출서류) | 43% | 10% | 58% | 60% | 1 |
| addAplyQlfcCndCn (추가자격) | 52% | 22% | 94% | 40% | 0 |
| ptcpPrpTrgtCn (참여제한) | 63% | 22% | 100% | 68% | 0 |
| earnMinAmt | 10% | 0% | 0% | 30% | 0 |
| sprvsnInstPicNm | 24% | 2% | 2% | 68% | 0 |
| rgtrUpInstCdNm | 29% | 80% | 6% | 0% | 0 |
| aplyUrlAddr / etcMttrCn / earnEtcCn / refUrlAddr2 | 66% / 71% / 86% / 95% | | | | |

등록 시기별로 품질 차이가 크다. 오래된 정책(p80)일수록 날짜·금액이 비어 있는 비율이 높다.

## 4. 나이: `sprtTrgtAgeLmtYn` × `sprtTrgtMinAge` / `sprtTrgtMaxAge`

| 제한여부 | 나이 값 | 건수 | 본문 "NN세" 언급 |
|---|---|---|---|
| Y | 0 / 0 | 30 | 1 |
| Y | 0~100, 1~99 | 4 | 0 |
| Y | 빈 값 | 4 (p80) | 0 |
| Y | 실제 범위 (19~39 등) | 61 | 5 (8%) |
| N | 실제 범위 | 51 | 21 (41%) |

- 추정: 이름과 반대로 `Y` = 연령 제한 없음, `N` = 제한 있음일 가능성이 높다. 제한 없음 표시(0/0, 전 연령, 빈 값)가 모두 Y에만 나온다.
- 그러나 Y인데 실제 범위가 있는 경우가 61건이라 플래그만으로 판단할 수 없다.
- **결정**: 플래그는 원본 보존, 필터는 min/max가 실제 범위일 때만 사용.

## 5. 소득: `earnCndSeCd` × `earnMinAmt` / `earnMaxAmt`

| earnCndSeCd | Min / Max | 건수 | 추정 의미 |
|---|---|---|---|
| 0043001 | 0 / 0 | 114 | 소득 무관 (0 = 제한 없음) |
| 0043001 | 빈 값 / 빈 값 | 8 (p80) | 소득 무관 |
| 0043002 | 빈 값 / 5000, 7500, 20000 | 5 (p80) | 연소득 상한, 단위 만 원 추정 |
| 0043003 | 0 / 0 | 21 | 기타: 조건이 `earnEtcCn` 본문에 있음 (예: "기준중위소득 48% 이하") |
| 빈 값 | 빈 값 | 2 | 미상 |

## 6. 지역: `zipCd`

| 지역 수 | 건수 | p1 / p40 / p80 |
|---|---|---|
| 1 | 73 | 29 / 17 / 27 |
| 2~17 | 47 | 14 / 31 / 2 |
| 18~30 | 11 | 6 / 2 / 3 |
| 31 이상 (최대 256) | 19 | 1 / 0 / 18 |

- 코드 5,043개 모두 5자리 숫자, 시도 코드(`xx000`)는 1개뿐.
- 전국 대상 정책은 시군구 코드를 전부 나열하는 것으로 추정(256개 ≈ 전국 시군구 수).

## 7. 신청기간: `aplyYmd` × `aplyPrdSeCd`

| aplyPrdSeCd | aplyYmd | 건수 | p1 / p40 / p80 | 추정 의미 |
|---|---|---|---|---|
| 0057001 | `YYYYMMDD ~ YYYYMMDD` | 65 | 33 / 16 / 16 | 특정 기간 |
| 0057002 | 빈 값 | 42 | 13 / 19 / 10 | 상시 모집 |
| 0057003 | 빈 값 | 43 | 4 / 15 / 24 | 마감 또는 미정 (오래될수록 증가) |

코드와 형식이 완전히 대응. 날짜 형식은 한 가지뿐.

## 8. 텍스트 길이 (자)

| 필드 | 평균 | 중앙값 | p90 | 최대 |
|---|---|---|---|---|
| plcyExplnCn (설명) | 67 | 58 | 111 | 331 |
| plcySprtCn (지원내용) | 165 | 108 | 369 | 983 |
| addAplyQlfcCndCn (추가자격, 있는 경우) | 55 | 8 | 101 | 773 |
| ptcpPrpTrgtCn (참여제한, 있는 경우) | 69 | 5 | 338 | 625 |
| earnEtcCn (소득기타, 있는 경우) | 22 | 22 | 55 | 70 |
| 이름+설명+지원내용+추가자격 | 277 | | | 1,072 |

정책 1건 = 청크 1개로 충분 (2단계 가상 문서 섹션 113~276자와 비슷).

## 9. 기타 발견

- 쉼표 다중값 코드: `jobCd`, `schoolCd`, `sbizCd`, `lclsfNm`. 같은 값 중복도 있음 (`일자리,일자리`, `교육･직업훈련,교육･직업훈련`).
- 날짜 형식 두 가지: `*Ymd`는 `YYYYMMDD` 또는 공백 8칸, `frstRegDt`/`lastMdfcnDt`는 `yyyy-MM-dd HH:mm:ss`.
- 분류명이 시기별로 다르고 가운뎃점은 반각 `･`(U+FF65). API 필터는 부분 일치.

---

## 10. DB 설계안 (아직 만들지 않음)

### 원칙

1. **SQL 필터는 조건이 확실히 안 맞을 때만 제외한다.** 값이 없거나 해석이 애매하면 남기고, LLM이 본문 조건을 안내하게 한다.
2. **소득**: `earnCndSeCd = 0043003`이면 금액이 0이어도 소득 조건이 있다고 본다. `earnEtcCn`을 임베딩 텍스트와 답변 근거에 포함한다.
3. **나이**: `sprtTrgtAgeLmtYn`은 원본 보존만 하고 필터에 쓰지 않는다. min/max가 실제 범위일 때만 필터에 사용한다.
4. 원본 응답(`raw_json`)을 보존해, 해석 규칙이 바뀌어도 다시 수집하지 않고 재변환할 수 있게 한다.
5. 공백만 있는 값은 NULL. 숫자·날짜는 문자열에서 파싱하고, 실패하면 NULL + 경고 로그.

### `policy` (정책 1건 = 1행)

| 컬럼 | 타입 | 원본 → 변환 규칙 |
|---|---|---|
| plcy_no | VARCHAR PK | `plcyNo` |
| plcy_nm, plcy_kywd_nm | VARCHAR | |
| lclsf_nm_raw | VARCHAR | `lclsfNm` 원본 |
| lclsf_nm | VARCHAR | 정규화 분류 (아래 규칙), 여러 개면 쉼표 |
| mclsf_nm | VARCHAR | 원본 (시기별 차이 미분석) |
| plcy_expln_cn, plcy_sprt_cn | TEXT | 임베딩 원문 |
| add_aply_qlfc_cnd_cn, ptcp_prp_trgt_cn | TEXT | 임베딩 원문, 답변 근거 |
| min_age, max_age | INT NULL | 0/0, 빈 값, (≤1 ~ ≥99)이면 둘 다 NULL = 제한 없음 |
| age_lmt_yn | CHAR(1) | 원본 보존 (필터 미사용) |
| earn_cnd_se_cd | VARCHAR | `earnCndSeCd` |
| earn_max_amt | INT NULL | 0043002일 때만 값 (만 원 추정), 그 외 NULL |
| earn_etc_cn | TEXT | `earnEtcCn`, 0043003이면 임베딩·답변 근거에 포함 |
| mrg_stts_cd | VARCHAR | |
| aply_prd_se_cd | VARCHAR | |
| aply_bgng_ymd, aply_end_ymd | DATE NULL | `aplyYmd`를 `~`로 분리 |
| biz_prd_bgng_ymd, biz_prd_end_ymd | DATE NULL | 공백 8칸 → NULL |
| job_cd, school_cd, sbiz_cd, plcy_major_cd | VARCHAR | 쉼표 원문 (필터에 쓸 때 별도 테이블로 분리) |
| sprvsn_inst_cd_nm, oper_inst_cd_nm | VARCHAR | |
| plcy_aply_mthd_cn, sbmsn_dcmnt_cn, srng_mthd_cn, etc_mttr_cn | TEXT | 답변 근거 |
| aply_url_addr, ref_url_addr1, ref_url_addr2 | VARCHAR | |
| frst_reg_dt, last_mdfcn_dt | TIMESTAMP | 증분 수집 기준 |
| raw_json | TEXT/JSON | 원본 1건 |
| collected_at | TIMESTAMP | 수집 시각 |

### `policy_region`

| 컬럼 | 타입 | 비고 |
|---|---|---|
| plcy_no | VARCHAR | FK, 복합 PK |
| zip_cd | CHAR(5) | 복합 PK, 인덱스 |

정책당 최대 256개라 쉼표 문자열로는 필터를 걸 수 없어 분리. 4000건이면 약 13만 행으로 추정(150건에 5,043개).

### `lclsfNm` 정규화 규칙

1. 쉼표로 분리 → 앞뒤 공백 제거 → 중복 제거
2. 가운뎃점 통일: `･`(U+FF65), `・`(U+30FB), `·`(U+00B7), `ㆍ`(U+318D) → 비교용으로 제거
3. 아래 표로 표준 분류에 매핑 (현행 5개 분류 기준)

| 원본 표기 | 표준 분류 |
|---|---|
| 일자리 | 일자리 |
| 주거 | 주거 |
| 교육･직업훈련, 교육 | 교육 |
| 금융･복지･문화, 복지문화 | 복지문화 |
| 참여･기반, 참여권리 | 참여 |

4. 표에 없는 값은 원본을 그대로 쓰고 경고 로그를 남긴다 (수집 후 목록을 보고 표에 추가).
5. 정규화 결과가 여러 개면 쉼표로 저장. 분류 필터가 필요해지면 `policy_category(plcy_no, category)`로 분리.

### SQL 필터 규칙 (원칙 1 적용)

| 조건 | 제외하는 경우 (확실히 안 맞음) | 남기는 경우 (LLM이 안내) |
|---|---|---|
| 나이 | min_age/max_age가 있고 사용자 나이가 범위 밖 | min/max NULL, 사용자 나이 모름 |
| 지역 | 정책에 지역이 있고 사용자 지역 코드가 목록에 없음 | 지역 없음, 사용자 지역 모름 |
| 소득 | 0043002이고 `earn_max_amt` < 사용자 연소득 | 0043001, 0043003(본문 조건), 금액 NULL, 사용자 소득 모름 |
| 신청기간 | `aply_end_ymd` < 오늘 (마감 확정) | 0057002(상시), 0057003(의미 미확정), 날짜 NULL |
| 결혼·학력·취업 등 | 제외하지 않음 | 본문과 코드를 근거로 LLM이 안내 |

```sql
-- 예: 36세, 서울 강남구(11680), 연소득 3000만 원
SELECT p.* FROM policy p
WHERE (p.min_age IS NULL OR p.min_age <= 36)
  AND (p.max_age IS NULL OR p.max_age >= 36)
  AND (p.earn_cnd_se_cd <> '0043002' OR p.earn_max_amt IS NULL OR p.earn_max_amt >= 3000)
  AND (p.aply_end_ymd IS NULL OR p.aply_end_ymd >= CURRENT_DATE)
  AND (NOT EXISTS (SELECT 1 FROM policy_region r WHERE r.plcy_no = p.plcy_no)
       OR EXISTS (SELECT 1 FROM policy_region r WHERE r.plcy_no = p.plcy_no AND r.zip_cd = '11680'));
```

### 임베딩 텍스트 (정책 1건 = 청크 1개)

```
## {plcy_nm}
분류: {lclsf_nm} > {mclsf_nm}
설명: {plcy_expln_cn}
지원내용: {plcy_sprt_cn}
나이: {min_age}~{max_age}세 | 제한 없음
소득: 무관 | 연소득 {earn_max_amt}만 원 이하 | {earn_etc_cn}   ← 0043003이면 earn_etc_cn 필수
추가자격: {add_aply_qlfc_cnd_cn}
참여제한: {ptcp_prp_trgt_cn}
신청기간: {aply_bgng_ymd}~{aply_end_ymd} | 상시 | 확인 필요
```

- 빈 항목은 줄을 생략. 메타데이터에 `plcy_no`를 넣어 SQL 필터 결과와 연결한다.
- 길이는 평균 300~500자, 최대 약 2,000자로 추정. 수집 후 실제 분포를 보고 분할 여부 결정.

### 미결 사항

- 코드정의서 확인 후 확정: `sprtTrgtAgeLmtYn`, `earnCndSeCd`, `aplyPrdSeCd`(특히 0057003), `earnMaxAmt` 단위.
- 필터 조회에도 상한이 있는지 (`일자리` 정확히 1500건).
- `mclsfNm` 시기별 표기 차이 (미분석).
- DB 종류 선택 (4단계에서 결정).

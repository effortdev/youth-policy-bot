# 진행 상황 (2026-12-11 중단 시점)

## 완료

- 4-B 커밋 `344a2cf`: 자연어 조건 추출 → Java 검증 → SQL 필터 + 벡터 검색 → gemma3 답변. 기본 추출 모델은 gemma3:4b (실험 3).
- 이번 wip 커밋 (실행 검증은 일부만 함, 단위 테스트 36개 통과):
  - **미혼 → 신혼부부 정책 제외**: 정책명에 `신혼|예비부부`가 있고 `등|및|·|･|,`가 없으면 뺀다. DB에서 정확히 6건이 빠지는 것을 SQL로 확인했다. 앱에서의 확인은 아직이다 (gemma3가 "미혼인데 신혼부부…" 질문에서 미혼을 추출하지 못해 검증하지 못함).
  - **규칙 기반 추출 `RuleExtractor`** (`--youth.extractor=rule`): 나이 정규식(한글 수사 포함), 결혼·직업 키워드, `RegionCodes.find`로 지역을 찾고, 소득은 원문을 그대로 뽑는다.
  - **평가 스크립트 추가 10문항**: `scripts/eval_extract.py … holdout`. 규칙을 만들기 전에 확정한 문항이다.
  - **지역 해석 수정**: "제주"처럼 시도 이름이면서 그 시도의 시 이름이면 시도 전체로 본다. 추가 10문항을 돌리다 발견했다.
  - **답변 측정**: `GET /api/policy/debug`가 추출·검색 시간과 Ollama 프롬프트/생성 토큰·시간을 돌려준다. `scripts/eval_answer.py`로 측정한다.
  - **답변 방식 설정**: `--youth.answer.top-k`, `--youth.answer.context=full|core`, `--youth.answer.num-ctx`. core는 핵심 필드만 넣고(지원내용 200자), LLM에게 링크를 쓰지 말라고 지시한다. 근거 정책 목록과 링크는 Java가 답변 뒤에 붙인다.

## 실험 4 지금까지 결과 (조건 추출)

| 세트 | 추출기 | 필드 정확도 | 5필드 모두 맞음 | LLM이 지어냄 → 검증 후 남음 | 평균 시간 |
|---|---|---|---|---|---|
| 기존 15문항 × 3 | gemma3:4b (실험 3) | 198/225 | 21/45 | 9 → 0 | 5.7초 |
| 추가 10문항 × 3 | gemma3:4b | 126/150 | — | 15 → 0 | 6.3초 |
| 두 세트 | 규칙 기반 | **미측정** | | | |

- 추가 10문항의 gemma3 결과는 **"제주" 수정 전 jar**로 잰 값이다. 결과 파일이 남지 않았으므로 다시 재야 한다.
- 수정 전 jar로 돌린 첫 시도에서 요청 1건이 600초 동안 멈췄다가 타임아웃됐다. 다시 돌렸을 때는 재현되지 않았다.

## 실험 5 (답변 속도): 미측정

- Ollama가 gemma3를 **num_ctx 4096**으로 띄우고 있다 (`/api/ps`의 `context_length`). 모델 최대값은 131072다.
- A안(5건 전체)의 프롬프트 토큰이 4096 근처면 앞부분이 아무 경고 없이 잘렸을 수 있다. 그 경우 `--youth.answer.num-ctx=8192`로 A안을 한 번 더 잰다.

## 다음에 할 일 (순서)

1. `./gradlew build` → 앱 실행 (기본: gemma3 추출, A안)
2. gemma3 추가 10문항 다시 재기: `python scripts/eval_extract.py <out.json> 3 holdout`
3. A안 측정: `python scripts/eval_answer.py <out.json>`
4. `--youth.extractor=rule`로 재시작 → 15문항·10문항 각 1회 측정. 같은 서버에서 "미혼이고 … 신혼부부 임차보증금 이자지원" 검색으로 신혼부부 제외 규칙을 확인한다.
5. B안(`--youth.answer.top-k=3`), C안(`--youth.answer.top-k=3 --youth.answer.context=core`) 측정
6. A안 프롬프트가 4096 근처면 `--youth.answer.num-ctx=8192`로 A안 재측정
7. `docs/experiments.md`에 실험 4·5를 기록하고, 기본값(추출 방식, 근거 건수, 필드)을 정한다

## 주의할 점

- **`./gradlew test`는 jar를 다시 만들지 않는다.** 코드를 바꾼 뒤 앱으로 확인하려면 반드시 `./gradlew build`(또는 `bootJar`) 후 재시작한다. 이번에 이 때문에 옛 jar로 한 번 잘못 측정했다.
- Git Bash에서 `timeout … java -jar`로 띄운 앱은 셸 작업을 멈춰도 java가 남을 수 있다. 끝나면 8080 포트를 확인한다 (`netstat -ano | grep :8080`).
- Windows 명령행 인자로 넘긴 `･`(U+FF65)는 `?`로 깨진다. SQL 정규식에서는 `･`로 쓴다.
- `.env`는 읽지 않는다. DB 확인은 `.env`를 직접 로드해서 쿼리 결과만 출력하는 프로그램으로 한다.

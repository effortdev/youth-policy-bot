# youth-policy-bot

자연어로 물으면 조건에 맞는 청년정책을 찾아 주는 RAG 챗봇입니다. 로컬 LLM(Ollama)으로 GPU 없이 CPU에서 동작합니다.

<!-- 시연 GIF 자리: docs/demo.gif -->

## 주요 기능

- **조건 이해**: "29살이고 안양 사는데 월세 지원 있어?" → `29세 · 경기도 안양시`를 "이렇게 이해했어요"로 먼저 보여 줍니다.
- **정책 카드 (0.3초 이내)**: 나이, 소득 기준, 신청기간, 링크, 주의 안내(거주지와 등록 지역이 다름 등)를 Java가 만들어 답변보다 먼저 보여 줍니다.
- **스트리밍 답변**: LLM이 정책 소개 문장을 SSE로 흘려보냅니다. 첫 글자 평균 9.8초 ([실험 10](docs/experiments.md)).
- **분야 버튼**: "받을 수 있는 거 있어?"처럼 주제가 없는 질문에는 LLM을 부르지 않고 분야(주거·일자리·교육·복지문화·참여권리)를 고르게 합니다.

## 구조

```mermaid
flowchart LR
    Q[질문] --> R[규칙 추출<br/>나이·지역·결혼·직업·소득]
    R --> S[SQL 필터 + pgvector 검색]
    S --> C[정책 카드<br/>Java]
    S --> L[정책 소개<br/>gemma3:4b, SSE]
```

```mermaid
flowchart LR
    A[온통청년 API<br/>최신 4000건] --> N[정규화<br/>코드 해석, 지역 행 분리]
    N --> D[(PostgreSQL 18<br/>+ pgvector)]
    N --> E[qwen3-embedding] --> D
```

LLM에는 정책명과 지원내용, 그리고 조건 표현을 지운 질문만 넘깁니다. 자격과 관련된 값은 모두 카드에 있습니다.

## 기술 스택과 선택 이유

| 기술 | 선택 이유 |
|---|---|
| Java 21, Spring Boot 4.1 + Spring AI 2.0 | 채팅·임베딩·스트리밍(`Flux`)을 같은 API로 다룸 |
| Ollama (로컬) | 데이터가 외부로 나가지 않고 API 비용이 없음 |
| gemma3:4b (답변) | qwen3:1.7b 대비 정답 6/12 → 9/12 ([실험 2](docs/experiments.md)), 조건 추출 183 → 198/225 ([실험 3](docs/experiments.md)) |
| qwen3-embedding:0.6b | 정책 임베딩 |
| 규칙 기반 조건 추출 | gemma3 추출 129/150·6.3초 vs 규칙 50/50·0.01초 ([실험 4](docs/experiments.md)). 단, 외부 질문에서는 43/50 (아래 "평가와 한계") |
| PostgreSQL 18 + pgvector | 조건 필터(SQL)와 벡터 검색을 한 쿼리로 처리 |
| Flyway | 스키마 마이그레이션 (V1~V3) |

## 핵심 설계 원칙: "판단은 코드로, 설명은 LLM으로"

실험으로 확인한 흐름입니다.

1. **작은 모델은 조건을 비교하지 못했다** ([실험 1·2](docs/experiments.md), 가상 문서): "36살"과 "만 19~34세"를 비교해 "불가"라고 답하지 못했고, 프롬프트로 금지해도 같았다.
2. **프롬프트로 막기 실패** ([실험 6](docs/experiments.md)): "소득 충족 여부를 단정하지 말라"는 규칙을 넣어도 "소득 기준을 충족하므로"라고 단정했다. Java가 붙인 안내 줄은 반대로 해석하거나, 그 줄이 없는 정책에서도 문구를 베껴 썼다.
3. **판단 재료를 빼서 해결** ([실험 7](docs/experiments.md)): LLM 입력에서 나이·소득·지역 줄을 빼고 그 값은 정책 카드로 옮겼다. 나이·소득 판단 문장이 0건이 됐다.
4. **질문 속 조건도 지움** ([실험 9](docs/experiments.md)): 질문에서 조건 표현을 지우고 넘기자 사용자 자격 판단 문장이 1건에서 0건이 됐다.

필터 원칙은 **"사용자가 말한 조건만 걸고, 확실히 안 맞을 때만 뺀다"** 입니다.
- 질문에 없는 조건은 검증 단계에서 버립니다. gemma3가 지어낸 조건 15개가 필터에 0개 들어갔습니다 ([실험 4](docs/experiments.md)).
- 정책에 조건 정보가 없으면 정책을 남깁니다. 놓친 조건은 결과를 넓힐 뿐 틀리게 만들지 않습니다.

## 실험 요약

| # | 바꾼 것 | 결과 | 결정 |
|---|---|---|---|
| 1 | RAG 프롬프트 강화 (qwen3:1.7b) | 6/12 그대로 | 되돌림 |
| 2 | 답변 모델 qwen3:1.7b → gemma3:4b | 6/12 → 9/12, 3.7초 → 17.4초 | 채택 |
| 3 | 조건 추출 모델 비교 | qwen3 183 vs gemma3 198/225 | gemma3 |
| 4 | 규칙 추출 vs gemma3 | 추가 10문항 50/50 vs 129/150, 0.01초 vs 6.3초 | 규칙 |
| 5 | 근거 건수·형식 A/B/C | 69.1 / 62.7 / 41.2초 | C (3건, 핵심 필드) |
| 6 | 안내 줄을 LLM 입력에 넣음 | 안내를 반대로 해석하거나 베낌, 소득 단정 | 판단은 코드로 |
| 7 | LLM은 소개만, 자격 정보는 카드로 | 27.4초, 나이·소득 판단 0건 | 채택 |
| 8 | 질문 대신 추출 topic만 넘김 | 5문항 중 3문항에서 topic 빔, 38.9초 | 기각 |
| 9 | 조건 표현을 지운 질문 넘김 | 판단 1 → 0건, 24.3 → 31.5초 | 채택 |
| 10 | SSE 스트리밍 + 웹 화면 | 카드 0.3초, 첫 글자 9.8초 | 채택 |
| 11 | 규칙 추출기 외부 평가 | 43/50 | 규칙 보완 |
| 12 | 주제 판단을 주제어 사전 방식으로, 막연한 질문은 분야 버튼, 분야 선택 시 지역 우선 정렬 | 봉인 평가 주제 있음 13/17, 막연함 13/13 | 채택 |

실험 1·2는 가상 문서(하늘시)로 했고, 3부터는 실제 정책 데이터입니다. 자세한 내용은 [docs/experiments.md](docs/experiments.md).

## 트러블슈팅

| 문제 | 한 줄 요약 |
|---|---|
| thinking 모델 | thinking을 끄고 더 작은 모델로 바꿔 220.1초 → 6.6초 (생성 1,424토큰의 대부분이 thinking이었고(4,500자), 실제 답은 한 문장) |
| 포트 충돌 | Windows PostgreSQL 16이 5432를 먼저 차지 → WSL PostgreSQL 18을 5433으로 |
| peer 인증 함정 | 소켓 접속은 비밀번호를 보지 않아 확인한 것처럼 보임 → TCP(`-h`)로 확인 |
| API 상한 | 전체 조회가 최신 4000건에서 멈춤 → 4000건 기준 수집 |
| 코드정의서 불일치 | 분류 개편 미반영, 반각 `･`, 중복 값 → 실제 데이터 기준 정규화 |
| 같은 규칙이 두 군데 | 추출기와 검증기의 나이 패턴이 달라 앱에서만 실패 → 하나로 합침 |
| 오래된 jar로 측정 | `./gradlew test`는 jar를 안 만듦 → 측정 전 `build` |
| 막연한 질문에 행정 사업이 검색됨 | 주제 판단이 막연한 질문을 "주제 있음"으로 오판 → 정책 전반을 다루는 홍보·센터 운영 사업이 가장 가까움 → 주제어 사전으로 판단하고 분야 버튼으로 |

증상 → 원인 → 해결 → 배운 점은 [docs/troubleshooting.md](docs/troubleshooting.md).

## 평가와 한계

개발 환경: Windows + WSL2, GPU 없이 CPU만 사용.

- **조건 추출 성능**: 규칙을 만들 때 쓰지 않은 외부 질문 10개에서 **43/50 (86%)가 실제 성능**입니다. 이 질문으로 규칙을 고친 뒤의 50/50은 참고용입니다. 실험 4의 50/50도 같은 이유로 실제 성능으로 보지 않습니다 ([실험 11](docs/experiments.md), [평가 질문](docs/eval/user-questions.md)).
- **속도**: 첫 글자 평균 9.8초, 전체 평균 35.2초 (답변한 4문항, 실험 10). 생성 시간이 대부분입니다.
- **대화 기억 없음**: 질문마다 독립적으로 처리합니다.
- **주제 판단 성능**: 사전을 만든 뒤 받은 봉인 질문에서 **주제 있음 13/17, 막연함 13/13이 실제 성능**입니다. 이 질문으로 사전을 보완한 뒤의 17/17, 13/13은 참고용입니다 ([실험 12](docs/experiments.md), [평가 질문](docs/eval/topic-questions-sealed.md)). 주제를 놓치면 분야 버튼으로 한 번 더 묻도록 했습니다. 틀린 검색 결과를 보여 주는 대신 한 번 더 고르게 하는 쪽으로 실패하게 한 것입니다.
- **4B 모델의 지시 준수**: 금지한 `##` 제목이 다시 나와 Java가 후처리로 지웁니다. 질문 속 지역이 정책 설명에 섞인 적이 있습니다 (실험 7).
- **데이터**: 최신 4000건만 있습니다. 전국 제도가 여러 지자체 이름으로 따로 등록돼 있어, 등록 기관만으로는 거주 조건을 알 수 없습니다. 안양처럼 시군 전용 정책이 하나도 없는 지역도 있습니다(안양 0건). 이때는 "※ 안양시 전용 정책은 찾지 못해서 경기도·전국 정책을 보여드려요"라고 안내합니다.

## 응용 가능성

같은 구조를 사내 규정·매뉴얼 Q&A, 권한별 문서 검색, 계약서 조건 추출에 쓸 수 있습니다.
대응 관계는 이렇습니다: 마감 정책 제외 ↔ 폐기 문서 제외, 지역 필터 ↔ 권한 필터, 카드의 정확한 값 ↔ 조항 번호·시행일.
LLM이 로컬에서 돌기 때문에 내부 문서가 외부로 나가지 않습니다.
범위는 검색·질의응답 중심이며, 문서 생성은 다루지 않습니다.

## 실행 방법

### 사전 준비

- Java 21
- Ollama: `ollama pull gemma3:4b`, `ollama pull qwen3-embedding:0.6b` (`http://localhost:11434`)
- PostgreSQL 18 + pgvector, 포트 **5433**, DB `youth_policy`, 사용자 `youth`
- `.env.example`을 복사해 프로젝트 최상위에 `.env`를 만들고 `YOUTHCENTER_API_KEY`(온통청년 API 키)와 `DB_PASSWORD`를 채웁니다. `.env`는 git에 올리지 않습니다.
- WSL에서 PostgreSQL을 쓴다면, 유휴 상태에서 VM이 꺼져 DB 연결이 끊기지 않게 합니다.
  - Windows 11: `%UserProfile%\.wslconfig`에 아래를 넣고 `wsl --shutdown`으로 재시작합니다.

    ```ini
    [wsl2]
    vmIdleTimeout=-1
    ```
  - Windows 10 (개발 환경): 위 설정이 효과가 없었습니다. 앱을 쓰는 동안 별도 터미널에서 아래 명령을 띄워 둡니다.

    ```bash
    wsl -e bash -c "while true; do sleep 20; done"
    ```

### 수집 (최초 1회)

테이블은 Flyway가 만듭니다.

```bash
./gradlew build
java -jar build/libs/youth-policy-bot-0.0.1-SNAPSHOT.jar \
  --spring.profiles.active=collect --spring.main.web-application-type=none   # --limit=100 으로 일부만
```

### 실행

```bash
java -jar build/libs/youth-policy-bot-0.0.1-SNAPSHOT.jar
```

브라우저에서 **http://localhost:8080/** 에 접속합니다. 첫 질문은 모델을 불러오느라 더 오래 걸립니다.

| API | 설명 |
|---|---|
| `GET /api/policy/stream?message=…[&category=주거]` | 화면용 SSE: 이해한 조건 → 카드(또는 분야 선택지) → 답변 조각 → 완료 |
| `GET /api/policy/cards?message=…` | LLM 없이 이해한 조건과 정책 카드만 (JSON) |
| `GET /api/policy/extract?message=…` | 조건 추출과 검증 결과만 (JSON) |

## 문서

| 문서 | 내용 |
|---|---|
| [docs/experiments.md](docs/experiments.md) | 실험 1~11: 가설, 방법, 측정값, 결정 |
| [docs/troubleshooting.md](docs/troubleshooting.md) | 트러블슈팅 8건 |
| [docs/data-analysis.md](docs/data-analysis.md) | 온통청년 API 데이터 분석과 DB 설계 |
| [docs/codes.md](docs/codes.md) | API 코드 해석 규칙과 코드 목록 |
| [docs/youthcenter-api.md](docs/youthcenter-api.md) | 온통청년 API 명세 |
| [docs/eval/user-questions.md](docs/eval/user-questions.md) | 조건 추출 외부 평가 질문과 기대값 |
| [docs/progress.md](docs/progress.md) | 진행 상황, 현재 기본 설정, 주의할 점 |
| [docs/API코드정보.xlsx](docs/API코드정보.xlsx) | 원본 코드정의서 |

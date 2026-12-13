# 진행 상황 (2026-12-13)

## 4-B 완료: 자연어 질문 → 조건 추출 → SQL 필터 + 벡터 검색 → 답변

현재 기본 동작 (`application.yml`):

| 단계 | 기본값 | 근거 |
|---|---|---|
| 조건 추출 | 규칙 기반 (`youth.extractor: rule`) | 실험 4 |
| 검색 | 마감 제외, 지역·나이·결혼·직업·소득 필터 + 벡터 검색, 3건 | 4-B, 실험 5 |
| LLM 입력 | 정책명 + 지원내용 400자 (`context: core`) | 실험 5·7 |
| LLM 질문 | 조건 표현을 지운 질문 (`question: stripped`) | 실험 9 |
| LLM 역할 | 정책 소개만. 자격 판단 금지, 줄 앞 `#`은 Java가 지움 | 실험 6·7 |
| 자격 정보 | Java 정책 카드: 나이, 소득, 신청기간, 링크, 거주지-등록지역 안내, 소득 비교 불가 안내 | 실험 7 |

- API: `/api/policy`(텍스트), `/api/policy/debug`(시간·카드·LLM 질문), `/api/policy/cards`(LLM 없이 카드만), `/api/policy/extract`, `/api/policy/search`
- 실험 기록: `docs/experiments.md` 실험 1~10

## 남은 문제

- 주제 없는 질문("받을 수 있는 거 있어?")은 검색 결과가 제각각이다 (검색 쪽 문제)
- 답변 평균 약 30초 (CPU, 생성이 대부분)
- 같은 이름의 전국 제도가 여러 지자체 이름으로 따로 등록돼 있다 (등록 기관만으로 거주 조건을 알 수 없음)

## 5단계 (진행 중): 웹 채팅 화면 + SSE 스트리밍

- 화면: `http://localhost:8080/` (`static/index.html`), 스트림: `GET /api/policy/stream?message=…[&category=주거]`
- 카드 0.3초 안, 첫 글자 평균 9.8초 (실험 10). 주제 없는 질문은 분야 버튼
- 연결이 끊기면 Ollama 생성도 1초 안에 멈춤 (실험 10)
- 남은 일: 브라우저에서 사용자 확인

## 주의할 점

- **`./gradlew test`는 jar를 다시 만들지 않는다.** 앱으로 확인하려면 `./gradlew build` 후 재시작.
- **WSL은 유휴 상태면 VM을 끈다.** 재부팅 후 DB 연결이 되다가 끊긴다. 테스트·실험 중에는 `wsl -e bash -c "while true; do sleep 20; done"`을 띄워 둔다.
- 답변 속도를 비교할 때는 안마다 gemma3를 내렸다 올린다 (`keep_alive: 0`). Ollama가 같은 프롬프트 앞부분을 캐시한다.
- Git Bash에서 띄운 앱은 셸 작업을 멈춰도 java가 남을 수 있다. 끝나면 8080 포트를 확인한다.
- Windows 명령행 인자로 넘긴 `･`(U+FF65)는 `?`로 깨진다. SQL 정규식에서는 `\uff65`로 쓴다.
- `.env`는 읽지 않는다.

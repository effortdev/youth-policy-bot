# 진행 상황 (2026-12-13)

## 완료

- 4-B 커밋 `344a2cf`: 자연어 조건 추출 → Java 검증 → SQL 필터 + 벡터 검색 → gemma3 답변.
- 미혼이면 신혼부부·예비부부 정책 제외 (나열형 이름 "신혼부부 및 청년 …"은 유지). 앱에서 확인함.
- 규칙 기반 추출 `RuleExtractor` (`--youth.extractor=rule`), 추가 10문항, "제주" 해석 수정.
- 답변 방식 설정 (`--youth.answer.top-k`, `--youth.answer.context=full|core`, `--youth.answer.num-ctx`)과 `/api/policy/debug` 측정.
- **실험 4·5 측정 완료** → 결과는 `docs/experiments.md`.
  - 실험 4: 규칙 50/50 (추가 10문항), gemma3 129/150. 규칙 0.01초, gemma3 6.3초.
  - 실험 5: A 69.1초, B 62.7초, C 41.2초. num_ctx 잘림 없음 (A 최대 2599토큰).

## 사용자가 정할 것

1. 기본 추출 방식: 규칙 / gemma3 / 규칙 + 빈 필드만 LLM
2. 기본 답변 방식: C안(3건 핵심 필드)으로 바꿀지. 바꾸기 전에 답변 품질 확인 필요
3. num-predict 300: A·B안에서 답변이 문장 중간에 잘림

## 다음 후보

- 결정 반영 (`application.yml` 기본값)
- 5단계: 스트리밍 (남은 시간의 대부분이 생성 25초)

## 주의할 점

- **`./gradlew test`는 jar를 다시 만들지 않는다.** 앱으로 확인하려면 `./gradlew build` 후 재시작.
- **WSL은 유휴 상태면 VM을 끈다.** 재부팅 후 DB 연결이 처음엔 되다가 끊긴다. 실험·테스트 중에는 `wsl -e bash -c "while true; do sleep 20; done"`을 띄워 둔다 (`wsl -e sleep 86400`은 곧 종료됨).
- Ollama는 같은 프롬프트 앞부분을 캐시한다. 답변 속도를 비교할 때는 안마다 모델을 내렸다 올린다 (`keep_alive: 0`).
- Git Bash에서 띄운 앱은 셸 작업을 멈춰도 java가 남을 수 있다. 끝나면 8080 포트를 확인한다.
- Windows 명령행 인자로 넘긴 `･`(U+FF65)는 `?`로 깨진다. SQL 정규식에서는 `･`로 쓴다.
- `.env`는 읽지 않는다.

# youth-policy-bot

한국 청년정책 안내 RAG 챗봇을 단계별로 만들어 가는 학습용 프로젝트입니다.
Spring AI로 로컬 Ollama 모델에 질문하고, 정책 문서를 검색해 답변 근거로 사용합니다.

> 현재 RAG 문서(`src/main/resources/docs/하늘시_청년지원사업_안내_가상.md`)는 원리 학습용 **가상 문서**입니다.
> 하늘시와 문서 속 사업은 실제로 존재하지 않습니다.

## 기술 스택

- Java 21, Spring Boot 4.1.3, Gradle (Groovy)
- Spring AI 2.0.3
  - `spring-ai-starter-model-ollama` — 채팅·임베딩 모델
  - `spring-ai-markdown-document-reader` — 마크다운 문서 읽기
  - `spring-ai-vector-store-advisor` — `QuestionAnswerAdvisor`, `SimpleVectorStore`
- Ollama (로컬, CPU 환경에서 개발)
  - 채팅: `gemma3:4b`
  - 임베딩: `qwen3-embedding:0.6b`

## 실행 방법

### 1. Ollama 준비

```bash
ollama pull gemma3:4b
ollama pull qwen3-embedding:0.6b
```

Ollama가 `http://localhost:11434`에서 실행 중이어야 합니다.
앱 시작 시 문서를 임베딩하므로 Ollama가 꺼져 있으면 앱과 테스트가 시작되지 않습니다.

### 2. 빌드 및 실행

```bash
./gradlew build      # Windows: gradlew.bat build
./gradlew bootRun    # Windows: gradlew.bat bootRun
```

시작 로그에서 청크 분할 결과를 확인할 수 있습니다.

```
MarkdownDocumentReader: 하늘시_청년지원사업_안내_가상.md -> 읽은 청크 6개, 저장할 청크 5개
SimpleVectorStore 임베딩 완료: 5개
```

## API

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/api/chat?message=...` | RAG 없이 모델에 바로 질문 (비교용) |
| GET | `/api/rag?message=...` | 문서 검색(topK 3) 결과를 근거로 답변 |
| GET | `/api/search?message=...` | LLM 호출 없이 검색된 청크와 유사도 점수만 반환 |

```bash
curl -G "http://localhost:8080/api/rag" --data-urlencode "message=하늘시 청년 월세 지원은 한 달에 얼마야?"
```

`/api/search` 응답 예시:

```json
[{"title":"1. 하늘 청년 월세 지원","score":0.765,"text":"## 1. 하늘 청년 월세 지원\n..."}]
```

> Windows Git Bash의 curl은 한글을 CP949로 보내 HTTP 400이 날 수 있습니다.
> 브라우저 주소창을 사용하거나 UTF-8로 인코딩한 URL을 사용하세요.

## 프로젝트 구조

```
src/main/java/com/effortdev/youthpolicybot/
├── ChatController.java      # API 3개, 서비스에 위임
├── ChatService.java         # RAG 없는 일반 채팅
├── RagService.java          # QuestionAnswerAdvisor 기반 RAG, 벡터 검색
└── VectorStoreConfig.java   # 시작 시 문서를 ## 섹션 단위로 나눠 임베딩 → SimpleVectorStore
src/main/resources/
├── application.yml          # Ollama 주소, 채팅·임베딩 모델 설정
└── docs/                    # RAG 원본 문서 (가상)
docs/experiments.md          # 프롬프트·모델 비교 실험 기록
```

## 진행 단계

- [x] 1단계: Spring AI + Ollama 채팅 API
- [x] 2단계: SimpleVectorStore 기반 RAG 및 검색 API
- [ ] 4단계: 나이 등 조건 판단을 SQL 필터로 처리 (예정)
- [ ] 5단계: 스트리밍 응답으로 지연 보완 (예정)

모델 선택 근거와 실험 결과는 [docs/experiments.md](docs/experiments.md)를 참고하세요.
요약: 같은 4개 질문 × 3회 테스트에서 `qwen3:1.7b`는 6/12(평균 3.7초), `gemma3:4b`는 9/12(평균 17.4초)로
정확도를 우선해 `gemma3:4b`를 선택했습니다.

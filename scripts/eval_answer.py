"""답변 속도 측정 (실험 5). 실행 중인 앱의 /api/policy/debug를 호출한다.

사용: python scripts/eval_answer.py <결과.json> [base_url=http://localhost:8080]
안(A/B/C, num_ctx)은 앱 실행 인자로 바꾼다: --youth.answer.top-k, --youth.answer.context, --youth.answer.num-ctx
"""
import json
import sys
import time
import urllib.parse
import urllib.request

# 실험 3의 Q1, Q3, Q9, Q10, Q13
QUESTIONS = [
    "29살이고 안양 사는데 월세 지원 있어?",
    "경기도 안양에 사는 미취업자인데 받을 수 있는 수당 있어?",
    "부산 사는 신혼부부인데 지원 있어?",
    "미혼이고 연봉 3천만 원인데 받을 수 있는 정책 있어?",
    "청년 교통비 지원 알려줘",
]
METRICS = ["extractMs", "searchMs", "promptTokens", "promptEvalMs", "completionTokens", "evalMs", "loadMs", "totalMs"]


def call(base, message):
    url = base + "/api/policy/debug?message=" + urllib.parse.quote(message)
    with urllib.request.urlopen(url, timeout=900) as r:
        return json.load(r)


def main():
    out_path = sys.argv[1]
    base = sys.argv[2] if len(sys.argv) > 2 else "http://localhost:8080"
    call(base, "청년 지원 알려줘")  # 워밍업: 모델 로딩을 측정에서 뺀다

    rows = []
    for i, q in enumerate(QUESTIONS, 1):
        t = time.time()
        res = call(base, q)
        res["question"] = q
        res["wallSec"] = round(time.time() - t, 1)
        rows.append(res)
        print(f"Q{i} {res['wallSec']}s prompt={res['promptTokens']}tok/{res['promptEvalMs']}ms "
              f"gen={res['completionTokens']}tok/{res['evalMs']}ms", flush=True)

    answered = [r for r in rows if r["promptTokens"] is not None]
    summary = {"variant": rows[0]["variant"], "wallSecAvg": round(sum(r["wallSec"] for r in rows) / len(rows), 1)}
    for m in METRICS:
        values = [r[m] for r in answered]
        summary[m + "Avg"] = round(sum(values) / len(values)) if values else None
    summary["promptTokensMax"] = max((r["promptTokens"] for r in answered), default=None)
    json.dump({"summary": summary, "rows": rows}, open(out_path, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    print(json.dumps(summary, ensure_ascii=False))


if __name__ == "__main__":
    main()

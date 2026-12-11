"""조건 추출 평가 (실험 3). 실행 중인 앱의 /api/policy/extract를 호출한다.

사용: python scripts/eval_extract.py <결과.json> [반복 횟수=3] [base|holdout=base] [base_url=http://localhost:8080]
채점은 Java 검증 후 값(filter) 기준. "지어낸 조건"은 질문에 없는 필드를 채운 경우(나이 포함).
"""
import json
import sys
import time
import urllib.parse
import urllib.request

FIELDS = ["age", "region", "married", "job", "income"]

# (질문, 질문에 나온 필드, 기대값) — 기대값에 없는 필드는 None. region은 regionLabel로 비교.
CASES = [
    ("29살이고 안양 사는데 월세 지원 있어?", {"age", "region"}, {"age": 29, "region": "경기도 안양시"}),
    ("안양시 거주 청년인데 취업 지원 알려줘", {"region"}, {"region": "경기도 안양시"}),
    ("경기도 안양에 사는 미취업자인데 받을 수 있는 수당 있어?", {"region", "job"},
     {"region": "경기도 안양시", "job": "0013003"}),
    ("평촌 사는 25살 직장인이야. 주거 지원 뭐 있어?", {"age", "region", "job"},
     {"age": 25, "region": "경기도 안양시 동안구", "job": "0013001"}),
    ("분당에서 자취하는 27살인데 월세 지원 돼?", {"age", "region"}, {"age": 27, "region": "경기도 성남시 분당구"}),
    ("광주 사는 청년인데 창업 지원 있어?", {"region"}, {}),  # 광주: 애매 → 버림. 창업은 분야(topic)
    ("경기 광주 사는 30살이야. 받을 수 있는 거 있어?", {"age", "region"}, {"age": 30, "region": "경기도 광주시"}),
    ("중구 사는데 지원금 있어?", {"region"}, {}),  # 여러 시도의 중구 → 버림
    ("부산 사는 신혼부부인데 지원 있어?", {"region", "married"}, {"region": "부산광역시", "married": True}),
    ("미혼이고 연봉 3천만 원인데 받을 수 있는 정책 있어?", {"married", "income"}, {"married": False, "income": 3000}),
    ("월급 250 받는 직장인인데 자산형성 지원 있어?", {"income", "job"}, {"income": 3000, "job": "0013001"}),
    ("36살인데 대구에서 받을 수 있는 거 있어?", {"age", "region"}, {"age": 36, "region": "대구광역시"}),
    ("청년 교통비 지원 알려줘", set(), {}),
    ("스물다섯 살 대학생인데 장학금 있어?", {"age", "job"}, {"age": 25}),  # 대학생: 취업 상태 아님 → 버림
    ("강원도 춘천에서 농사짓는 청년이야", {"region", "job"}, {"region": "강원특별자치도 춘천시", "job": "0013008"}),
]

# 실험 4: 규칙을 만들기 전에 확정한 추가 문항 (규칙이 위 15문항에만 맞춰지는지 확인용)
HOLDOUT = [
    ("만 31세 수원 거주자인데 전세 대출 있나요?", {"age", "region"}, {"age": 31, "region": "경기도 수원시"}),
    ("서른두 살 프리랜서인데 지원금 받을 수 있어?", {"age", "job"}, {"age": 32, "job": "0013004"}),
    ("제주에서 일하는 회사원이에요. 주거 지원 궁금해요", {"region", "job"},
     {"region": "제주특별자치도", "job": "0013001"}),
    ("결혼 3년차고 인천 살아요", {"married", "region"}, {"married": True, "region": "인천광역시"}),
    ("연소득 4,200만원 미혼 직장인입니다", {"income", "married", "job"},
     {"income": 4200, "married": False, "job": "0013001"}),
    ("대전 서구 사는 구직자예요", {"region", "job"}, {"region": "대전광역시 서구", "job": "0013003"}),
    ("알바하면서 취업 준비 중인 24살이야", {"age", "job"}, {"age": 24, "job": "0013003"}),
    ("해운대구 사는데 청년 월세 지원 돼?", {"region"}, {"region": "부산광역시 해운대구"}),
    ("자영업 하는 34세 기혼자인데 대출 지원 있어?", {"age", "job", "married"},
     {"age": 34, "job": "0013002", "married": True}),
    ("청년 마음건강 지원 사업 알려줘", set(), {}),
]

FILTER_KEY = {"age": "age", "region": "regionLabel", "married": "married", "job": "jobCode", "income": "income"}


def call(base, message):
    url = base + "/api/policy/extract?message=" + urllib.parse.quote(message)
    with urllib.request.urlopen(url, timeout=600) as r:
        return json.load(r)


def main():
    out_path = sys.argv[1]
    repeats = int(sys.argv[2]) if len(sys.argv) > 2 else 3
    cases = HOLDOUT if len(sys.argv) > 3 and sys.argv[3] == "holdout" else CASES
    base = sys.argv[4] if len(sys.argv) > 4 else "http://localhost:8080"
    call(base, "워밍업")  # 모델 로딩 시간을 측정에서 뺀다

    rows = []
    for run in range(1, repeats + 1):
        for i, (q, mentioned, expected) in enumerate(cases, 1):
            t = time.time()
            try:
                res = call(base, q)
                error = None
            except Exception as e:  # 구조화 출력 파싱 실패 등
                res, error = None, str(e)
            sec = round(time.time() - t, 2)
            row = {"run": run, "q": i, "question": q, "sec": sec, "error": error}
            if res:
                raw, flt = res["conditions"], res["filter"]
                row["model"] = res["model"]
                row["understood"] = res["understood"]
                row["correct"] = [f for f in FIELDS if flt[FILTER_KEY[f]] == expected.get(f)]
                row["raw_invented"] = [f for f in FIELDS if f not in mentioned and raw[f] not in (None, "")]
                row["kept_invented"] = [f for f in FIELDS if f not in mentioned and flt[FILTER_KEY[f]] not in (None, [])]
                row["missed"] = [f for f in FIELDS if f in mentioned and raw[f] in (None, "")]
                row["raw"] = raw
            rows.append(row)
            print(f"run{run} Q{i:02d} {sec:5.1f}s {row.get('understood', error)}", flush=True)

    ok = [r for r in rows if r["error"] is None]
    n = len(rows)
    summary = {
        "model": ok[0]["model"] if ok else None,
        "calls": n,
        "errors": n - len(ok),
        "field_accuracy": f"{sum(len(r['correct']) for r in ok)}/{n * len(FIELDS)}",
        "exact_questions": f"{sum(len(r['correct']) == len(FIELDS) for r in ok)}/{n}",
        "raw_invented": sum(len(r["raw_invented"]) for r in ok),
        "kept_invented": sum(len(r["kept_invented"]) for r in ok),
        "missed": sum(len(r["missed"]) for r in ok),
        "avg_sec": round(sum(r["sec"] for r in rows) / n, 2),
        "max_sec": max(r["sec"] for r in rows),
    }
    json.dump({"summary": summary, "rows": rows}, open(out_path, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    print(json.dumps(summary, ensure_ascii=False))


if __name__ == "__main__":
    main()

"""스트리밍 체감 시간 측정 (실험 10). 실행 중인 앱의 /api/policy/stream(SSE)을 받으며 클라이언트에서 잰다.

사용: python scripts/eval_stream.py <결과.json> [base_url=http://localhost:8080]
잰 것: 카드(또는 분야 선택지) 도착, 첫 글자, 완료 시각 (요청 보낸 때부터). 서버가 done에 보낸 값도 함께 저장한다.
"""
import json
import sys
import time
import urllib.parse
import urllib.request

from eval_answer import QUESTIONS

# 회귀 세트: 분야 버튼(choices)이 나와야 하는 막연한 질문. 뒤의 두 개는 12/14 사용자 보고
NO_TOPIC = ["받을 수 있는 거 있어?", "26살 서울 사는데 받을 수 있는 거 있어?",
            "안양에서 지원하는 정책들 알려줘", "정책 어떤게있지"]


def stream(base, message):
    url = base + "/api/policy/stream?message=" + urllib.parse.quote(message)
    start = time.time()
    row = {"question": message, "answer": "", "cardsSec": None, "firstTokenSec": None, "events": []}
    event = None
    with urllib.request.urlopen(url, timeout=900) as r:
        for raw in r:
            line = raw.decode("utf-8").rstrip("\n")
            if line.startswith("event:"):
                event = line[6:]
            elif line.startswith("data:"):
                data = json.loads(line[5:])
                sec = round(time.time() - start, 1)
                if event not in row["events"]:
                    row["events"].append(event)
                if event in ("cards", "choices") and row["cardsSec"] is None:
                    row["cardsSec"] = sec
                    row[event] = data
                elif event == "token":
                    row["firstTokenSec"] = row["firstTokenSec"] or sec
                    row["answer"] += data["t"]
                elif event == "understood":
                    row["understood"] = data["text"]
                elif event in ("done", "failure"):
                    row[event] = data
                    row["totalSec"] = sec
    return row


def main():
    out_path = sys.argv[1]
    base = sys.argv[2] if len(sys.argv) > 2 else "http://localhost:8080"
    stream(base, "청년 월세 지원 알려줘")  # 워밍업: 모델 로딩을 측정에서 뺀다

    rows = []
    for i, q in enumerate(QUESTIONS + NO_TOPIC, 1):
        row = stream(base, q)
        rows.append(row)
        print(f"Q{i} cards={row['cardsSec']}s first={row['firstTokenSec']}s total={row.get('totalSec')}s "
              f"events={row['events']}", flush=True)

    answered = [r for r in rows if r["firstTokenSec"] is not None]
    avg = lambda key: round(sum(r[key] for r in answered) / len(answered), 1) if answered else None
    summary = {"answered": len(answered), "choicesOnly": sum("choices" in r["events"] for r in rows),
               "cardsSecMax": max(r["cardsSec"] for r in rows), "firstTokenSecAvg": avg("firstTokenSec"),
               "totalSecAvg": avg("totalSec")}
    json.dump({"summary": summary, "rows": rows}, open(out_path, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    print(json.dumps(summary, ensure_ascii=False))


if __name__ == "__main__":
    main()

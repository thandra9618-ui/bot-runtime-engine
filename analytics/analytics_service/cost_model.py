"""Cost per 1M bot turns: Lambda vs ECS Fargate, plus the DynamoDB/SQS/API layer that both share.

Per-turn resource use comes from the runtime's design (see docs/performance-and-cost.md):
  DynamoDB : 1 strongly consistent GetItem (item < 4 KB -> 1 RRU) + 1 PutItem (item < 1 KB -> 1 WRU)
  SQS      : 1 SendMessageBatch per turn + consumer side ~0.2 requests per event
             (ReceiveMessage + DeleteMessageBatch, 10 messages each) x ~1.5 events per turn
  Compute  : Lambda bills wall-clock, INCLUDING time spent waiting on DynamoDB/SQS.
"""
from __future__ import annotations

import json
import pathlib

PRICING = json.loads((pathlib.Path(__file__).resolve().parents[2] / "infra" / "pricing.json").read_text())


def shared_per_million(p=PRICING, events_per_turn: float = 1.5) -> dict:
    ddb = p["dynamodb_per_million_rru"] * 1 + p["dynamodb_per_million_wru"] * 1
    sqs = p["sqs_per_million_requests"] * (1 + 0.2 * events_per_turn)
    api = p["api_gateway_http_per_million"]
    return {"dynamodb": round(ddb, 3), "sqs": round(sqs, 3), "api_gateway": round(api, 3), "total": round(ddb + sqs + api, 3)}


def lambda_per_million(memory_mb: int, billed_ms: float, p=PRICING, arm: bool = False) -> float:
    gb_s = memory_mb / 1024 * billed_ms / 1000 * 1_000_000
    rate = p["lambda_gb_second_arm"] if arm else p["lambda_gb_second"]
    return round(gb_s * rate + p["lambda_per_million_requests"], 3)


def fargate_monthly(vcpu: float, gb: float, tasks: int, p=PRICING) -> float:
    return round((vcpu * p["fargate_vcpu_hour"] + gb * p["fargate_gb_hour"]) * 730 * tasks, 2)


def scenario_table(turns_per_month: list[int], billed_ms: float = 25.0) -> list[dict]:
    """Monthly compute cost at different volumes; Fargate = 2 tasks minimum for availability."""
    rows = []
    for t in turns_per_month:
        m = t / 1_000_000
        avg_rps = t / (730 * 3600)
        peak_rps = avg_rps * 4  # contact-centre traffic peaks in business hours
        # One 0.5 vCPU task comfortably serves ~150 rps of 25 ms I/O-bound turns on virtual threads
        tasks = max(2, -(-int(peak_rps) // 150))
        rows.append(
            {
                "turns_per_month": t,
                "peak_rps": round(peak_rps, 1),
                "lambda_512mb_x86": round(lambda_per_million(512, billed_ms) * m, 2),
                "lambda_512mb_arm": round(lambda_per_million(512, billed_ms, arm=True) * m, 2),
                "fargate_0.5vcpu_1gb": fargate_monthly(0.5, 1, tasks),
                "fargate_tasks": tasks,
                "shared_ddb_sqs_api": round(shared_per_million()["total"] * m, 2),
            }
        )
    return rows


def breakeven_turns(billed_ms: float = 25.0, memory_mb: int = 512, arm: bool = True) -> int:
    """Monthly volume above which two always-on Fargate tasks are cheaper than Lambda compute."""
    per_turn = lambda_per_million(memory_mb, billed_ms, arm=arm) / 1_000_000
    return int(fargate_monthly(0.5, 1, 2) / per_turn)


if __name__ == "__main__":
    print(json.dumps({"shared_per_million_turns": shared_per_million(),
                      "scenarios": scenario_table([1_000_000, 10_000_000, 50_000_000, 200_000_000]),
                      "breakeven_turns_per_month_arm": breakeven_turns()}, indent=2))

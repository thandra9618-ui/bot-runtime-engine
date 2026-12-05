"""Contact-centre bot KPIs computed from conversation events."""
from __future__ import annotations

from collections import Counter, defaultdict

FLOW_INTENTS = {"check_order_status", "change_address", "cancel_order", "book_callback"}


def summary(rows: list[dict]) -> dict:
    sessions: dict[str, dict] = defaultdict(lambda: {"turns": 0, "handover": False, "completed": 0})
    intents: Counter = Counter()
    reasons: Counter = Counter()
    fallback_reasons: Counter = Counter()
    flow_starts = flow_ok = flow_failed = fallbacks = 0
    confidences: list[float] = []

    for r in rows:
        s = sessions[r["session_id"]]
        s["turns"] = max(s["turns"], r["turn"])
        t = r["type"]
        if t == "INTENT_RECOGNISED":
            intents[r["intent"]] += 1
            confidences.append(r["confidence"])
            if r["intent"] in FLOW_INTENTS:
                flow_starts += 1
        elif t == "FALLBACK":
            fallbacks += 1
            fallback_reasons[r["attributes"].get("reason", "unknown")] += 1
        elif t == "FLOW_COMPLETED":
            s["completed"] += 1
            if r["attributes"].get("success") == "true":
                flow_ok += 1
            else:
                flow_failed += 1
        elif t == "HANDOVER_REQUESTED":
            s["handover"] = True
            reasons[r["attributes"].get("reason", "unknown")] += 1

    engaged = {k: v for k, v in sessions.items() if v["turns"] > 0}  # at least one user turn
    n = len(engaged)
    user_turns = sum(v["turns"] for v in engaged.values())
    handovers = sum(1 for v in engaged.values() if v["handover"])
    return {
        "sessions": len(sessions),
        "engaged_sessions": n,
        "user_turns": user_turns,
        # Containment: engaged conversations the bot finished without a human
        "containment_rate": _rate(n - handovers, n),
        "handover_rate": _rate(handovers, n),
        "fallback_rate_per_turn": _rate(fallbacks, user_turns),
        "flow_completion_rate": _rate(flow_ok + flow_failed, flow_starts),
        "backend_success_rate": _rate(flow_ok, flow_ok + flow_failed),
        "avg_turns_per_session": round(user_turns / n, 2) if n else 0.0,
        "mean_intent_confidence": round(sum(confidences) / len(confidences), 3) if confidences else 0.0,
        "intents": dict(intents.most_common()),
        "handover_reasons": dict(reasons.most_common()),
        "fallback_reasons": dict(fallback_reasons.most_common()),
    }


def _rate(num: int, den: int) -> float:
    return round(num / den, 4) if den else 0.0

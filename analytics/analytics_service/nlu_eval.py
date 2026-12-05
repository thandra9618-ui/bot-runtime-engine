"""Intent-classification report from the Java NluEvalCli predictions (TSV).

Separates two kinds of error, because they cost very different amounts in a contact centre:
  * safe miss    - true intent, predicted fallback: the bot asks again / offers help.
  * wrong intent - confidently starts the WRONG task (e.g. cancels instead of tracking).
"""
from __future__ import annotations

import csv
import json
import sys
from collections import Counter, defaultdict


def load(path: str) -> list[dict]:
    with open(path, newline="", encoding="utf-8") as f:
        return list(csv.DictReader(f, delimiter="\t"))


def report(rows: list[dict]) -> dict:
    n = len(rows)
    correct = sum(r["expected"] == r["predicted"] for r in rows)
    labels = sorted({r["expected"] for r in rows} | {r["predicted"] for r in rows})
    tp, fp, fn = Counter(), Counter(), Counter()
    confusion: dict[str, Counter] = defaultdict(Counter)
    for r in rows:
        e, p = r["expected"], r["predicted"]
        confusion[e][p] += 1
        if e == p:
            tp[e] += 1
        else:
            fp[p] += 1
            fn[e] += 1
    per = {}
    for lab in labels:
        prec = tp[lab] / (tp[lab] + fp[lab]) if tp[lab] + fp[lab] else 0.0
        rec = tp[lab] / (tp[lab] + fn[lab]) if tp[lab] + fn[lab] else 0.0
        f1 = 2 * prec * rec / (prec + rec) if prec + rec else 0.0
        per[lab] = {"precision": round(prec, 3), "recall": round(rec, 3), "f1": round(f1, 3), "support": tp[lab] + fn[lab]}
    real = [lab for lab in labels if per[lab]["support"] > 0]
    errors = [r for r in rows if r["expected"] != r["predicted"]]
    return {
        "n": n,
        "accuracy": round(correct / n, 4),
        "macro_f1": round(sum(per[lab]["f1"] for lab in real) / len(real), 4),
        "safe_misses": sum(r["predicted"] == "fallback" for r in errors),
        "wrong_intent": sum(r["predicted"] != "fallback" for r in errors),
        "per_intent": per,
        "errors": [{"utterance": r["utterance"], "expected": r["expected"], "predicted": r["predicted"],
                    "confidence": float(r["confidence"])} for r in errors],
        "confusion": {k: dict(v) for k, v in confusion.items()},
    }


if __name__ == "__main__":  # usage: python -m analytics_service.nlu_eval predictions.tsv [out.json]
    rep = report(load(sys.argv[1]))
    text = json.dumps(rep, indent=2)
    if len(sys.argv) > 2:
        open(sys.argv[2], "w").write(text)
    print({k: rep[k] for k in ("n", "accuracy", "macro_f1", "safe_misses", "wrong_intent")})

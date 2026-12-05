import json
import pathlib

import pytest

from analytics_service import cost_model, nlu_eval
from analytics_service.app import create_app
from analytics_service.metrics import summary
from analytics_service.sqs_consumer import poll_once
from analytics_service.store import EventStore, ValidationError

ROOT = pathlib.Path(__file__).resolve().parents[2]


def ev(type_, session="s1", turn=1, intent=None, conf=0.9, **attrs):
    return {"type": type_, "sessionId": session, "botId": "customer-service-v1", "turn": turn, "intent": intent,
            "confidence": conf, "attributes": attrs, "timestamp": "2026-12-05T10:00:00Z"}


@pytest.fixture
def client():
    app = create_app(EventStore())
    app.testing = True
    return app.test_client()


# ---------------- store ----------------
def test_ingest_is_idempotent_for_redelivered_events():
    s = EventStore()
    batch = [ev("INTENT_RECOGNISED", intent="greeting"), ev("SLOT_FILLED", intent="change_address", slot="order_id"),
             ev("SLOT_FILLED", intent="change_address", slot="eircode")]
    assert s.ingest(batch) == (3, 0)
    assert s.ingest(batch) == (0, 3)  # SQS at-least-once redelivery
    assert len(s.rows()) == 3


@pytest.mark.parametrize("bad", [{"type": "X"}, {**ev("FALLBACK"), "turn": -1}, {**ev("FALLBACK"), "confidence": 1.5},
                                 {**ev("FALLBACK"), "attributes": [1]}, "not-an-object"])
def test_invalid_events_rejected_and_batch_is_atomic(bad):
    s = EventStore()
    with pytest.raises(ValidationError):
        s.ingest([ev("SESSION_STARTED", turn=0), bad])
    assert s.rows() == []  # nothing written when any event in the batch is invalid


# ---------------- metrics ----------------
def test_kpis_from_a_known_set_of_conversations():
    rows_in = [
        # s1: tracked an order successfully, contained
        ev("SESSION_STARTED", "s1", 0), ev("INTENT_RECOGNISED", "s1", 1, "check_order_status", 0.8),
        ev("FLOW_COMPLETED", "s1", 2, "check_order_status", 1.0, success="true"),
        # s2: two fallbacks then handover
        ev("SESSION_STARTED", "s2", 0), ev("FALLBACK", "s2", 1, "fallback", 0.0, reason="no_intent"),
        ev("FALLBACK", "s2", 2, "fallback", 0.0, reason="no_intent"), ev("HANDOVER_REQUESTED", "s2", 2, reason="repeated_fallback"),
        # s3: started but never typed -> not engaged
        ev("SESSION_STARTED", "s3", 0),
        # s4: cancel attempted, backend refused (dispatched)
        ev("SESSION_STARTED", "s4", 0), ev("INTENT_RECOGNISED", "s4", 1, "cancel_order", 0.9),
        ev("FLOW_COMPLETED", "s4", 2, "cancel_order", 1.0, success="false"),
    ]
    s = EventStore()
    s.ingest(rows_in)
    k = summary(s.rows())
    assert k["sessions"] == 4 and k["engaged_sessions"] == 3
    assert k["containment_rate"] == pytest.approx(2 / 3, abs=1e-4)
    assert k["handover_rate"] == pytest.approx(1 / 3, abs=1e-4)
    assert k["user_turns"] == 6
    assert k["fallback_rate_per_turn"] == pytest.approx(2 / 6, abs=1e-4)
    assert k["flow_completion_rate"] == 1.0
    assert k["backend_success_rate"] == 0.5
    assert k["handover_reasons"] == {"repeated_fallback": 1}


def test_empty_store_gives_zeroes_not_errors():
    k = summary([])
    assert k["containment_rate"] == 0.0 and k["sessions"] == 0


# ---------------- API ----------------
def test_api_ingest_and_summary(client):
    r = client.post("/events", json=[ev("SESSION_STARTED", turn=0), ev("INTENT_RECOGNISED", intent="greeting")])
    assert r.status_code == 202 and r.get_json() == {"inserted": 2, "duplicates": 0}
    assert client.post("/events", json=ev("INTENT_RECOGNISED", intent="greeting")).get_json()["duplicates"] == 1
    k = client.get("/metrics/summary").get_json()
    assert k["intents"] == {"greeting": 1}
    assert client.get("/metrics/summary?bot_id=other").get_json()["sessions"] == 0


def test_api_rejects_bad_input(client):
    assert client.post("/events", data="nope", content_type="application/json").status_code == 400
    assert client.post("/events", json={"type": "X"}).status_code == 400
    assert client.post("/events", json=[ev("FALLBACK")] * 501).status_code == 400


def test_swagger_and_health(client):
    spec = client.get("/swagger.json").get_json()
    assert "/events" in spec["paths"] and "/metrics/summary" in spec["paths"]
    assert client.get("/health").get_json() == {"status": "ok"}


# ---------------- SQS consumer ----------------
class FakeSqs:
    def __init__(self, bodies):
        self.messages = [{"MessageId": str(i), "ReceiptHandle": f"rh{i}", "Body": b} for i, b in enumerate(bodies)]
        self.deleted = []

    def receive_message(self, **kw):
        assert kw["WaitTimeSeconds"] == 20 and kw["MaxNumberOfMessages"] == 10  # long polling, full batches
        return {"Messages": self.messages}

    def delete_message_batch(self, QueueUrl, Entries):
        self.deleted.extend(e["Id"] for e in Entries)


def test_consumer_deletes_only_ingested_messages():
    sqs = FakeSqs([json.dumps(ev("SESSION_STARTED", turn=0)), "{not json", json.dumps({"type": "X"}),
                   json.dumps(ev("INTENT_RECOGNISED", intent="thanks"))])
    store = EventStore()
    assert poll_once(sqs, "q", store) == {"received": 4, "ingested": 2, "rejected": 2}
    assert sqs.deleted == ["0", "3"]  # poison messages stay for redrive to the DLQ
    assert len(store.rows()) == 2


# ---------------- NLU eval + cost model ----------------
def test_nlu_report_separates_safe_misses_from_wrong_intents():
    rows = [{"utterance": "a", "expected": "x", "predicted": "x", "confidence": "0.9"},
            {"utterance": "b", "expected": "x", "predicted": "fallback", "confidence": "0.2"},
            {"utterance": "c", "expected": "y", "predicted": "x", "confidence": "0.6"},
            {"utterance": "d", "expected": "y", "predicted": "y", "confidence": "0.8"}]
    r = nlu_eval.report(rows)
    assert r["accuracy"] == 0.5 and r["safe_misses"] == 1 and r["wrong_intent"] == 1
    assert r["per_intent"]["x"]["precision"] == 0.5


def test_holdout_report_matches_committed_predictions():
    r = nlu_eval.report(nlu_eval.load(ROOT / "eval" / "predictions_holdout_v2.tsv"))
    assert r["n"] == 38 and r["wrong_intent"] == 0 and r["accuracy"] >= 0.9


def test_cost_model_arithmetic():
    # 512 MB for 25 ms = 0.0125 GB-s per turn -> 12,500 GB-s per 1M turns
    assert cost_model.lambda_per_million(512, 25) == pytest.approx(12_500 * 0.0000166667 + 0.20, abs=1e-3)
    assert cost_model.fargate_monthly(0.5, 1, 2) == pytest.approx((0.5 * 0.04048 + 0.004445) * 730 * 2, abs=0.01)
    shared = cost_model.shared_per_million()
    assert shared["total"] == pytest.approx(shared["dynamodb"] + shared["sqs"] + shared["api_gateway"], abs=1e-3)
    assert cost_model.breakeven_turns() > 10_000_000

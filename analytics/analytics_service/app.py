"""Flask-RESTX API: ingest conversation events, serve bot KPIs. Swagger UI at /docs."""
from __future__ import annotations

import os

from flask import Flask, request
from flask_restx import Api, Namespace, Resource, fields

from .metrics import summary
from .store import EventStore, ValidationError


def create_app(store: EventStore | None = None) -> Flask:
    app = Flask(__name__)
    app.config["RESTX_MASK_SWAGGER"] = False
    store = store or EventStore(os.environ.get("ANALYTICS_DB", ":memory:"))
    app.extensions["event_store"] = store

    api = Api(app, version="1.0", title="Bot Analytics API", description="Conversation KPIs for the bot runtime", doc="/docs")

    events_ns = Namespace("events", description="Conversation event ingestion")
    metrics_ns = Namespace("metrics", description="Bot KPIs")
    health_ns = Namespace("health", description="Liveness")

    event_model = events_ns.model(
        "ConversationEvent",
        {
            "type": fields.String(required=True, example="INTENT_RECOGNISED"),
            "sessionId": fields.String(required=True),
            "botId": fields.String(required=True, example="customer-service-v1"),
            "turn": fields.Integer(required=True, min=0),
            "intent": fields.String(example="check_order_status"),
            "confidence": fields.Float(min=0, max=1),
            "attributes": fields.Raw(example={"reason": "no_intent"}),
            "timestamp": fields.String(required=True, example="2026-12-05T10:00:00Z"),
        },
    )
    ingest_result = events_ns.model("IngestResult", {"inserted": fields.Integer, "duplicates": fields.Integer})

    @events_ns.route("")
    class Events(Resource):
        @events_ns.expect([event_model], validate=False)
        @events_ns.marshal_with(ingest_result, code=202)
        @events_ns.response(400, "Invalid event")
        def post(self):
            """Ingest one event or a list (idempotent: redelivered events are ignored)."""
            body = request.get_json(silent=True)
            if body is None:
                events_ns.abort(400, "body must be JSON")
            batch = body if isinstance(body, list) else [body]
            if len(batch) > 500:
                events_ns.abort(400, "at most 500 events per request")
            try:
                inserted, dupes = store.ingest(batch)
            except ValidationError as e:
                events_ns.abort(400, str(e))
            return {"inserted": inserted, "duplicates": dupes}, 202

    @metrics_ns.route("/summary")
    class Summary(Resource):
        @metrics_ns.doc(params={"bot_id": "Filter to one bot"})
        def get(self):
            """Containment, handover, fallback and completion rates plus intent mix."""
            return summary(store.rows(request.args.get("bot_id")))

    @health_ns.route("")
    class Health(Resource):
        def get(self):
            return {"status": "ok"}

    api.add_namespace(events_ns, path="/events")
    api.add_namespace(metrics_ns, path="/metrics")
    api.add_namespace(health_ns, path="/health")
    return app


if __name__ == "__main__":  # pragma: no cover
    create_app().run(host="0.0.0.0", port=int(os.environ.get("PORT", "5001")))

"""Long-polling SQS consumer: receive -> ingest -> delete. Poison messages go to the DLQ via redrive."""
from __future__ import annotations

import json
import logging
import os

from .store import EventStore, ValidationError

log = logging.getLogger(__name__)


def poll_once(sqs, queue_url: str, store: EventStore) -> dict:
    """One receive cycle. Only successfully ingested messages are deleted; a malformed one stays
    on the queue and, after maxReceiveCount attempts, SQS moves it to the dead-letter queue."""
    resp = sqs.receive_message(QueueUrl=queue_url, MaxNumberOfMessages=10, WaitTimeSeconds=20)
    msgs = resp.get("Messages", [])
    done, bad = [], 0
    for m in msgs:
        try:
            store.ingest([json.loads(m["Body"])])
            done.append({"Id": m["MessageId"], "ReceiptHandle": m["ReceiptHandle"]})
        except (ValidationError, json.JSONDecodeError, KeyError) as e:
            bad += 1
            log.warning("leaving message %s for DLQ: %s", m.get("MessageId"), e)
    if done:
        sqs.delete_message_batch(QueueUrl=queue_url, Entries=done)
    return {"received": len(msgs), "ingested": len(done), "rejected": bad}


def run_forever(store: EventStore) -> None:  # pragma: no cover
    import boto3

    sqs = boto3.client("sqs", endpoint_url=os.environ.get("AWS_ENDPOINT") or None)
    url = os.environ["EVENTS_QUEUE_URL"]
    while True:
        poll_once(sqs, url, store)

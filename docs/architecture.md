# Architecture

## Request path (one customer turn)

```
Chat UI / channel ──HTTP──► ConversationController (Spring MVC, virtual threads)
                                  │  validates body (messageId, text ≤ 1000)
                                  ▼
                          ConversationService ─────────────────────────────┐
                           1. find(sessionId)        ── DynamoDB GetItem   │ strongly consistent
                           2. messageId == lastMessageId ? return cached reply (idempotent retry)
                           3. engine.handle(copy, text)  ── pure Java, ~6 µs p50
                           4. save(copy, expectedVersion) ── DynamoDB PutItem, condition #v = :expected
                                 └─ ConditionalCheckFailed → reload + replay (max 3)
                           5. publish(events)          ── SQS SendMessageBatch (≤10 per call)
                                  │
                                  ▼
                      SQS bot-events ──► analytics-consumer (long poll 20 s) ──► SQLite ──► Flask-RESTX /metrics
                           └─ 5 failed receives → bot-events-dlq (CloudWatch alarm)
```

## Layers (hexagonal)

| Layer | Package | Depends on | Tested where |
|---|---|---|---|
| Domain: NLU, dialogue state machine, slots, handover policy | `domain.*` | JDK only | Unit tests, no framework |
| Ports: `SessionStore`, `EventPublisher`, `ActionExecutor`, `NluEngine` | `domain.port`, `domain.nlu` | JDK only | n/a (interfaces) |
| Use cases: idempotency, optimistic-lock retry, publish-after-commit | `application` | domain | Unit tests incl. concurrency |
| Adapters: REST, DynamoDB, SQS, HTTP events | `adapter.*` | Spring, AWS SDK v2 | Mockito + MockMvc + full `@SpringBootTest` |

The domain has zero framework imports. The same engine runs behind Spring, in the CLI tools (`NluEvalCli`, `TrafficSimulator`, `LatencyBench`) and in tests, and a different NLU (ML model, LLM classifier) only has to implement `NluEngine`.

## Dialogue state machine

```
                  flow intent (+ entities prefill slots)
 AWAITING_INTENT ───────────────────────────────► FILLING_SLOTS ──all slots──► CONFIRMING ──yes──► action ─┐
       ▲   │ fallback x2                           │  slot retries x2         │  no/cancel               │
       │   ▼                                       ▼                          ▼                           │
       │  HANDED_OVER ◄── "agent" / frustration (any state) ◄─────────────────┘                           │
       └──────────────────────────────────────────── reset ◄──────────────────────────────────────────────┘
```

* **Digressions**: a different flow intent while filling slots or confirming switches flows.
* **Handover payload**: reason, active intent, collected slots and the last 12 transcript lines go in the `HANDOVER_REQUESTED` event, so the agent never asks the customer to repeat themselves.
* **Failed backend actions** are reported honestly to the customer and flagged `success=false` in the event.

## Key design decisions

| Decision | Why | Trade-off |
|---|---|---|
| Stateless service, state in DynamoDB | Any instance serves any turn; scale out/in freely | One read + one write per turn (~2 ms in-region) |
| Partition key = `sessionId` only | Every access is a point lookup: no hot keys, no GSI cost | No "list sessions by customer" without a GSI |
| Optimistic locking on `version` | Two tabs / retries can't silently overwrite each other | Rare conflict → replay (bounded) |
| Client `messageId` idempotency | Network retries can't cancel an order twice | Session stores one extra string |
| Publish events after commit | Never emit events for a turn that didn't happen | Event loss possible if process dies between steps → outbox next |
| Rule-based NLU behind a port | Deterministic, explainable, microseconds, free | Lower recall than ML; measured and gated in CI |
| Virtual threads | Blocking AWS SDK calls without thread-pool tuning | Requires Java 21 |

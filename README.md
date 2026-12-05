# Bot Runtime Engine

A conversational-AI **runtime for customer-service bots**, written in **Java 21 / Spring Boot** on **AWS** (DynamoDB, SQS), with a **Python Flask-RESTX analytics microservice** and a small JavaScript chat UI.

Each customer message is one *turn*:

**NLU** (intent + entity detection) → **dialogue state machine** (slot filling, confirmation, digressions) → **backend action** → **human handover** when the bot should stop trying.

State lives in DynamoDB with optimistic locking and idempotent retries, so the service is stateless and scales horizontally. Every turn emits events to SQS, and the analytics service turns them into contact-centre KPIs: containment, handover, fallback and completion rates.

```
POST /api/v1/conversations                 → 201 {"sessionId": "…", "reply": "Hi! I can track an order, …"}
POST /api/v1/conversations/{id}/messages   {"messageId": "uuid", "text": "change my delivery address for order 123456"}
                                           → {"reply": "What's the Eircode of the new delivery address?", "state": "FILLING_SLOTS", …}
GET  /api/v1/conversations/{id}            → state, slots, transcript (agent-desktop view)
```

---

## Results

| | |
|---|---|
| **Runtime CPU per turn** (NLU + dialogue + store, 180k turns) | **p50 6.3 µs · p99 ~30 µs**, down from p50 118 µs / p99 4.4 ms after a profiling fix |
| **NLU, held-out set** (38 unseen utterances, never tuned on) | **92.1% accuracy · macro-F1 0.949 · 0 wrong-intent errors** (every miss falls back safely) |
| **NLU, dev set** (used for error analysis) | 78.8% → 92.3% after fixing a stemmer bug and adding vocabulary |
| **Concurrency** | 6 threads on one session: no lost updates; retried `messageId` never re-executes an action |
| **Cost per 1M turns** (shared DynamoDB + SQS + API layer) | **$2.27**. Lambda arm64 compute adds ~$0.37; API Gateway is the biggest line, not compute |
| **Simulated traffic** (2,000 seeded conversations through the real engine) | containment 80.2% · handover 19.8% · fallback 5.8% of turns · 3.7 turns/session |

The simulated KPIs depend on the persona mix in `TrafficSimulator`. They show the event pipeline works end to end, not real-world bot performance.

Details: [performance & cost](docs/performance-and-cost.md) · [architecture](docs/architecture.md) · [AI-assisted development](docs/ai-sdlc.md)

---

## What the bot does

An Irish online retailer's assistant with four tasks plus small talk:

| Flow | Slots (entity) | Confirmation | Backend action |
|---|---|---|---|
| Track order | order number (`ORD-123456` / 6 digits) | no | `order.lookup` |
| Change delivery address | order number, **Eircode** (validated routing key, `D6W` handled) | yes | `order.change_address` |
| Cancel order | order number | yes | `order.cancel` |
| Book callback | Irish phone number, time window | yes | `crm.book_callback` |

```
you: I need to change my delivery address
bot: Which order is this for? Please give me the 6-digit order number.
you: 123456
bot: What's the Eircode of the new delivery address?
you: actually can you just call me back          ← digression: switches flow
bot: What number should we call you on?
you: 087 123 4567
bot: When suits you: this morning, this afternoon, or tomorrow?
you: tomorrow morning
bot: Book a callback to 0871234567 for tomorrow morning?
you: yes
bot: Booked: we'll call 0871234567 tomorrow morning. Is there anything else I can help with?
```

**Handover to a human** happens on an explicit request ("speak to an agent"), on frustration markers ("this is useless"), after two consecutive fallbacks, or after two unusable slot answers. The `HANDOVER_REQUESTED` event carries the reason, active task, collected slots and recent transcript, so the agent picks up without asking the customer to repeat anything.

---

## Engineering highlights

* **Hexagonal design.** The domain (`NLU`, `DialogueEngine`, `HandoverPolicy`) has zero framework imports. Spring, DynamoDB and SQS are adapters behind ports (`SessionStore`, `EventPublisher`, `ActionExecutor`, `NluEngine`). Swapping in an ML or LLM classifier means implementing one interface.
* **Stateless and safe under retries and races.**
  * Conditional `PutItem` on `version` gives optimistic locking. On conflict the service reloads and replays the turn, at most 3 times.
  * A client `messageId` makes retries idempotent: a retried "yes" never cancels an order twice.
  * Events are published only after the state write commits.
* **DynamoDB design.**
  * Partition key `sessionId` only, so every access is a point lookup with no hot partitions.
  * Reads are strongly consistent, so the next turn sees the last write.
  * Items stay under 1 KB, so each turn costs one WRU; the transcript is capped for this reason.
  * A TTL on `expiresAt` cleans up abandoned sessions for free.
* **SQS.**
  * Events are batched up to 10 per request.
  * The consumer uses 20 s long polling.
  * The consumer deletes only messages it successfully ingested; poison messages go to a DLQ with a CloudWatch alarm.
  * Ingestion is idempotent, because SQS delivers at least once.
* **REST API.**
  * Versioned paths.
  * Bean Validation on request bodies.
  * RFC 9457 problem responses: 400, 404 and 409.
  * `201 + Location` when a conversation is created.
  * Actuator liveness and readiness probes.
  * Java 21 virtual threads for blocking AWS calls.
* **Measured, gated NLU.** The dev and held-out sets are kept separate. CI fails the build on any wrong-intent error or held-out accuracy below 90%.
* **Security basics.**
  * Least-privilege IAM: the runtime can only `GetItem`/`PutItem` on one table and `SendMessage` to one queue.
  * SSE on the table and queues; non-root containers.
  * The chat UI renders untrusted text with `textContent`, never `innerHTML`.

---

## Run it

**Local (no AWS):** in-memory store, events logged.
```bash
cd runtime && mvn spring-boot:run          # http://localhost:8080 → chat UI with live state panel
```

**Full stack on LocalStack:** DynamoDB + SQS + analytics API + SQS consumer.
```bash
docker compose up --build                  # chat UI :8080 · analytics Swagger UI :5001/docs
```

**Tests and tools**
```bash
mvn -f runtime/pom.xml verify              # JUnit 5 + Mockito + MockMvc + @SpringBootTest, JaCoCo report
pytest -q analytics/tests                  # analytics: store, KPIs, API, SQS consumer, NLU report, cost model
java -cp runtime/target/classes io.github.thandra.botruntime.tools.NluEvalCli eval/nlu_holdout.tsv out.tsv
java -cp runtime/target/classes io.github.thandra.botruntime.tools.LatencyBench 20000
java -cp runtime/target/classes io.github.thandra.botruntime.tools.TrafficSimulator events.jsonl 2000 42
python -m analytics_service.cost_model     # from analytics/
```

**Deploy the data plane**
```bash
aws cloudformation deploy --template-file infra/template.yaml --stack-name bot-runtime-dev \
  --parameter-overrides Stage=dev --capabilities CAPABILITY_IAM
```

CI/CD: [GitHub Actions](.github/workflows/ci.yml) runs Java, Python, the NLU quality gate, cfn-lint and the Docker builds. The [Jenkinsfile](Jenkinsfile) runs the same stages, plus a gated deploy to dev on `main`.

---

## Layout

```
runtime/                      Java 21 / Spring Boot 3.5 service (Maven)
  domain/nlu                  RuleBasedNlu, EntityExtractor (order id, Eircode, phone, email, time)
  domain/dialogue             DialogueEngine (state machine), HandoverPolicy, BotDefinitions
  domain/session, port        Session, ConversationEvent, SessionStore/EventPublisher/ActionExecutor ports
  application                 ConversationService (idempotency, optimistic-lock retry), in-memory adapters
  adapter/web|dynamodb|sqs    REST controller + problem details, DynamoDB store, SQS/HTTP publishers
  tools                       NluEvalCli, LatencyBench, TrafficSimulator
  resources/static/index.html JavaScript chat UI
analytics/                    Python Flask-RESTX KPIs service, SQS consumer, NLU report, cost model
eval/                         dev + held-out NLU sets, predictions, reports, simulated events, KPI and cost outputs
infra/                        CloudFormation (DynamoDB, SQS + DLQ, alarm, IAM), LocalStack init, pricing.json
docs/                         architecture, performance & cost, AI-SDLC
Jenkinsfile · docker-compose.yml · .github/workflows/ci.yml
```

## Next steps
* **Transactional outbox** (DynamoDB Streams → EventBridge Pipes → SQS), so no event is lost if the process dies between commit and publish.
* **ML intent classifier** behind `NluEngine` (e.g. a fine-tuned small model), compared against the rule-based baseline on the same held-out set and gated by the same CI check.
* **Spring Boot 4.x upgrade.** 3.5.16 is the final open-source 3.5 release.
* **Load test** (k6/Gatling) against LocalStack and a real dev stack, to replace the Fargate sizing assumption with measurements.

# Performance and cost

## Runtime latency (in-process, measured)

`LatencyBench` runs 20,000 nine-turn conversations (180,000 turns) through NLU + dialogue + in-memory store after JIT warm-up. Network and DynamoDB are excluded on purpose: this is the runtime's own CPU cost.

| | p50 | p95 | p99 |
|---|---|---|---|
| **Before** profiling fix | ~118 µs | ~1.3 ms | ~4.4 ms |
| **After** | **6.3 µs** | **16 µs** | **~30 µs** |

Three runs each; numbers stable within a few µs. **The fix**: the in-memory event publisher used `CopyOnWriteArrayList`, which copies the entire event history on every publish, so cost grew with every turn (quadratic overall). It also meant the local profile would slowly leak memory. It is now a synchronized `ArrayList` for tests/simulation, and the local profile logs events instead of keeping them.

**What this means:** the runtime's CPU time is negligible next to the two DynamoDB calls (~1–3 ms each in-region) and SQS publish. A turn's wall-clock is dominated by I/O.

## Cost per turn

Model: `analytics/analytics_service/cost_model.py`, rates in `infra/pricing.json` (reference list prices; recheck in the AWS Pricing Calculator).

Per turn: 1 strongly consistent GetItem (1 RRU) + 1 PutItem (1 WRU, item < 1 KB) + 1 SQS batch send + ~0.3 consumer requests + 1 API Gateway HTTP request.

| Per 1M turns | USD |
|---|---|
| DynamoDB | 0.75 |
| SQS | 0.52 |
| API Gateway (HTTP API) | 1.00 |
| Lambda compute, 512 MB, 25 ms billed, arm64 | ~0.37 |

| Turns / month | Lambda arm64 | Fargate (2+ × 0.5 vCPU/1 GB) | Shared DDB+SQS+API |
|---|---|---|---|
| 1M | $0.37 | $36 | $2.27 |
| 10M | $3.67 | $36 | $22.70 |
| 50M | $18.35 | $36 | $113.50 |
| 200M | $73.40 | $54 (3 tasks) | $454.00 |

Lambda/Fargate compute break-even ≈ **98M turns/month** under these assumptions.

## Where the money actually goes and what to tune

1. **Compute is the smallest line at every volume.** Memory tuning a Lambda saves cents; the levers are elsewhere.
2. **API Gateway is the largest single line.** At high volume, an ALB in front of Fargate, or a persistent WebSocket channel per conversation, removes the per-request API fee.
3. **DynamoDB**: keep the session item under 1 KB (one WRU). The transcript is capped at 12 lines for exactly this reason. Eventually consistent reads would halve RRU cost, but the next turn must see the previous write, so the runtime pays for strong consistency deliberately.
4. **SQS**: batching (≤10 events per request) and 20 s long polling keep request counts, and so cost, low.
5. **Lambda specifics if chosen**: Lambda bills wall-clock, *including* time waiting on DynamoDB, so I/O latency is cost. Use arm64 (~20% cheaper per GB-s), SnapStart to cut Java cold starts, and keep the AWS SDK clients static so connections are reused across invocations.

**Assumptions to challenge**: 25 ms billed per turn; peak = 4× average; one 0.5 vCPU task ≈ 150 rps of I/O-bound turns on virtual threads. Load-test before trusting the Fargate sizing.

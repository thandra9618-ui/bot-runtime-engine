# AI-assisted development (AI-SDLC) on this project

How AI coding assistants were used, and the guardrails that kept their output trustworthy.

## Where AI helped
| Stage | Use | Guardrail |
|---|---|---|
| Design | Talking through state-machine edge cases (digressions, confirm/deny, handover triggers) | Every edge case became a named unit test before the code changed |
| Implementation | Boilerplate: DTOs, DynamoDB attribute mapping, Jenkinsfile skeleton | Read line by line; mapping proven by a round-trip test |
| Testing | Suggesting adversarial inputs (invalid Eircodes, phone digits that look like order IDs) | Tests are written to fail first, then pass |
| Review | Second pair of eyes on concurrency and idempotency code | Claims verified by tests (6-thread lost-update test, conflict-retry test) |

## Defects caught by review and tests, not by the assistant
1. **Stemmer/keyword mismatch.** Utterance tokens were stemmed ("status" → "statu") but keyword lists weren't, so some keywords could never match. Found by the dev-set NLU evaluation; pinned by a regression test.
2. **Quadratic event publisher.** `CopyOnWriteArrayList` looked "thread-safe and fine" but copied the whole history on every publish. Found by profiling; p99 dropped from ~4.4 ms to ~30 µs.
3. **Wrong TTL constant in a test.** A hard-coded epoch value was off by a day; recomputed and corrected.

The lesson recorded for the team: AI output is a draft. Tests, measurements and a held-out evaluation set are what make it correct.

## Team practices adopted
* PR template asks whether AI was used and confirms a human read every generated line (`.github/pull_request_template.md`).
* No secrets, customer data or real transcripts go into AI tools. Test data here is synthetic.
* Quality gates don't trust anyone: CI fails on any wrong-intent NLU error or held-out accuracy below 90%.
* Evaluation sets are split: **dev** for error analysis and tuning, **hold-out** written before tuning and never tuned on.

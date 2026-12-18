# CatalystRadar

CatalystRadar is a standalone market-intelligence service that continuously analyzes company-related information, extracts structured catalyst events, maintains a historical catalyst state for each company, and exposes companies whose catalyst profile is strengthening through a versioned REST API.

The project is designed as an independent service and is not tied to any specific trading application.

## POC status

This repository contains a working, single-process POC rather than a finished
production market-data platform. It can persist provider documents, keep a
durable per-document processing record, extract evidence-backed events, group
duplicate reporting into canonical events, calculate/snapshot catalyst state,
and expose the resulting intelligence through the REST API.

The POC also includes bounded retries, an authenticated full-pipeline trigger,
daily score-decay snapshots, and cutoff-safe replay from durable source
documents. Its fixture-based end-to-end test exercises the main
document-to-discovery path without live Polygon, Finnhub, or OpenAI credentials.

Important limits are intentional:

* Run one application instance. Scheduler guards are in-process and do not
  coordinate multiple deployments.
* Keep real-provider smoke runs to a small active universe. The local profile
  seeds the S&P 500 plus Nasdaq-100, and ingestion queries every active ticker
  in batches; review that scope before enabling scheduled ingestion.
* Real ingestion requires provider credentials supplied at runtime; no sample
  secret in this repository is valid for production.
* Scores use provisional `score-v1` rules. Benchmarking reports data quality
  explicitly but does not calibrate the model.

## What CatalystRadar does

CatalystRadar answers questions such as:

* Which companies are accumulating positive or negative catalysts?
* Which companies are moving from a normal state into a `WATCH`, `BUILDING`, or `CATALYZED` state?
* What events caused the catalyst score to change?
* How quickly is the catalyst profile changing?
* Which signals are independent events and which are duplicate reporting of the same underlying event?
* What did the catalyst state look like at a specific point in history?

The service focuses on structured fundamental and event-driven intelligence rather than trading decisions.

CatalystRadar does **not** generate buy/sell recommendations, entries, stops, or position sizing.

---

## Current scope — v0.1

The first version focuses on:

* US equities
* API-only access
* scheduled news ingestion
* company reference data
* structured event extraction using an LLM
* event deduplication and clustering
* deterministic catalyst scoring
* historical catalyst snapshots
* catalyst state transitions
* discovery APIs
* historical replay and evaluation support

Out of scope for v0.1:

* a product UI (the optional operations backoffice served at `/ops` was
  explicitly requested and is the only exception)
* order execution
* portfolio management
* technical indicators
* real-time tick feeds
* social-media sentiment
* primary-source ingestion such as SEC filings and company IR feeds
* webhooks
* Kafka
* Redis
* Kubernetes
* dedicated vector databases

---

## Core architecture

```mermaid
flowchart LR
    A[News & Market Data Providers] --> B[Ingestion]
    B --> C[Source Documents]
    C --> D[LLM Event Extraction]
    D --> E[Normalized Events]
    E --> F[Event Deduplication / Clustering]
    F --> G[Catalyst Scoring Engine]
    G --> H[Company Catalyst State]
    H --> I[Historical Snapshots]
    H --> J[REST API]
```

The service is initially implemented as a modular monolith.

The internal architecture keeps provider integrations, extraction, scoring, persistence, and API layers separated so that they can evolve independently.

---

## Technology stack

### Application

* Kotlin
* JVM 21
* Spring Boot
* Gradle Kotlin DSL

### Persistence

* PostgreSQL
* pgvector
* Flyway

### External services

* Polygon
* Finnhub
* OpenAI API

Polygon and Finnhub are accessed through provider abstractions and must not leak into the core domain model.

### Testing

* JUnit
* Testcontainers
* WireMock
* Spring Boot Test

### Observability

* Spring Boot Actuator
* Micrometer
* OpenTelemetry-compatible instrumentation

---

## Run the POC

### Start the full local stack

Docker Desktop is the only runtime prerequisite. Start PostgreSQL, the Kotlin
API, and the packaged analysis dashboard with:

```bash
docker compose up --build
```

The API applies Flyway migrations during startup. Wait for the `app` service
to report healthy, then use:

```text
CatalystRadar API   http://localhost:8080
Operations console  http://localhost:8080/ops/index.html
Health              http://localhost:8080/actuator/health
PostgreSQL          localhost:5432
```

Run `docker compose down` to stop the stack while retaining database data.
Run `docker compose down -v` only when a fresh local database is intended.

### Configure it safely

Flyway applies V1 and the additive V2/V3 migrations automatically at application
startup. The local profile seeds the S&P 500 plus Nasdaq-100 reference data,
but schedulers remain disabled unless explicitly enabled. Ingestion queries
every active company ticker in batches, so keep the active universe small for a
real-provider smoke run.

Compose reads optional keys from a Git-ignored `.env` file or exported
environment variables. Never commit a real key, token, or database password.

| Purpose | Environment variable |
| --- | --- |
| PostgreSQL connection | `CATALYST_DB_URL`, `CATALYST_DB_USER`, `CATALYST_DB_PASSWORD` |
| Internal-operation key | `CATALYST_INTERNAL_ADMIN_KEY` |
| Public API-key enforcement | `CATALYST_API_AUTH_ENABLED` |
| News providers | `POLYGON_API_KEY`, `FINNHUB_API_KEY` |
| Extraction/embeddings | `OPENAI_API_KEY`, `CATALYST_OPENAI_EXTRACTION_MODEL` |
| LLM tracing (LangSmith/OTLP, opt-in) | `LANGSMITH_TRACING`, `LANGSMITH_API_KEY`, `LANGSMITH_PROJECT`, `LANGSMITH_OTEL_ENDPOINT`, `LANGSMITH_CAPTURE_CONTENT`, `LANGSMITH_SAMPLING_PROBABILITY` (default `1.0`) |
| Full-pipeline scheduler | `CATALYST_INGESTION_ENABLED`, `CATALYST_INGESTION_INTERVAL` |
| Processing safety | `CATALYST_PIPELINE_BATCH_SIZE`, `CATALYST_PIPELINE_MAX_ATTEMPTS`, `CATALYST_PIPELINE_RETRY_DELAY` |
| Daily decay snapshots | `CATALYST_SNAPSHOTS_ENABLED`, `CATALYST_SNAPSHOTS_INTERVAL` |
| Universe cap for promotion | `CATALYST_UNIVERSE_MAX_ACTIVE` |
| Ingestion scope (`market`, default, or `tickers`) | `CATALYST_INGESTION_SCAN_MODE` |
| Results per Polygon page (default 1000) | `CATALYST_INGESTION_PAGE_SIZE` |
| Provider requests per rolling minute (0 = unpaced) | `CATALYST_POLYGON_REQUESTS_PER_MINUTE` (default 5), `CATALYST_FINNHUB_REQUESTS_PER_MINUTE` (60), `CATALYST_OPENAI_REQUESTS_PER_MINUTE` (0) |
| Retries of a provider 429 | `CATALYST_POLYGON_MAX_RETRIES` (2), `CATALYST_FINNHUB_MAX_RETRIES` (2), `CATALYST_OPENAI_MAX_RETRIES` (0) |
| Automatic universe promotion | `CATALYST_UNIVERSE_AUTO_PROMOTION` |

The local profile uses the demo admin key `local-dev-secret`; never expose it
remotely. For other profiles, set `CATALYST_INTERNAL_ADMIN_KEY` yourself.
The app service receives `CATALYST_OPENAI_EXTRACTION_MODEL` from Compose; after
changing it in `.env`, recreate the service with `docker compose up -d --build app`.
Exported shell variables take precedence over `.env`; clear a stale override first
(`Remove-Item Env:CATALYST_OPENAI_EXTRACTION_MODEL` in PowerShell, or `unset
CATALYST_OPENAI_EXTRACTION_MODEL` in Bash).
Keep scheduled ingestion disabled until you intend to make provider calls.

### Operator dashboard (POC)

The explicitly requested optional operations backoffice is served by the API at
`http://localhost:8080/ops/index.html`, with no separate frontend build or CORS
configuration. It opens on **Radar** (company rankings and what changed), with
Events, Operations (Overview, Pipeline runs, Documents, Models & costs) and
Access available directly in navigation. On a fresh install Radar shows a
setup checklist: save the admin key, configure providers, run the pipeline,
then enable daily snapshots. Enable snapshots after the first pipeline run:
the scheduler runs at startup and saves a snapshot for every active company,
so enabling it first fills Radar with zero scores before any news exists.
**Process notebooks** explains the journey in six guided in-app pages, from
company references and news collection through extraction, grouping, scoring and
history. Each page has a labeled fictional example and links to stored records;
reading notebooks never executes pipeline work.
It reads stored data for queue/freshness, bounded investigation histories,
explicit source/attempt/run correlations and full recorded model cost aggregates.
GETs make no provider/LLM/replay/recalculation calls. Unknown costs and incomplete
or legacy history remain explicit.

Save tab-session credentials in Settings: the admin key enables administrative
reads and the existing **Run pipeline now** POST; a separately issued public API
key enables Intelligence when public authentication is required. The admin key
only goes to `/internal/*`, and the public key only to `/v1/*`. Clearing/changing
keys invalidates protected data. Manual pipeline execution may incur configured
provider/LLM costs. There is no per-document retry, scheduler editing or automatic
replay. Run only one application instance and do not expose the local profile
remotely.

See [the UI walkthrough](ui/README.md) and [operator/API reference](docs/operations-backoffice.md)
for all 15 reads, scopes/windows/cursors, access, cost coverage and ledger limits.
This extension does not change v0.1 scoring, taxonomy or public API behavior.

### Five-minute fixture demo

This is the fastest proof that the POC works and requires no provider account.
It starts its own PostgreSQL Testcontainer, uses WireMock news fixtures, and
stubs the extraction/embedding boundaries:

```powershell
.\gradlew.bat test --tests "com.catalystradar.e2e.CatalystPipelineE2ETest" --no-daemon
```

The scenario proves a document becomes an evidence-backed event, a canonical
cluster, a catalyst snapshot, and a discovery result. Run the complete suite
before changing the POC:

```powershell
.\gradlew.bat clean test --no-daemon
```

The suite covers the POC acceptance path without calling live providers:

| Scenario | Automated evidence |
| --- | --- |
| Full document-to-discovery flow | `CatalystPipelineE2ETest` with WireMock and stubbed LLM boundaries |
| Scheduled execution | `IngestionSchedulerTest` calls `PipelineService` |
| Retry and idempotency | `PipelineServiceTest` retries a transient extraction failure without re-ingesting or duplicating an event |
| Honest counters | `PipelineServiceTest` separates inserted from reused events and never counts a failed recalculation |
| Atomic document outcome | `PipelineAtomicityTest` rolls back event and cluster writes when the outcome cannot be finalized |
| Interrupted-run recovery | `PipelineServiceTest` reprocesses a document left `PROCESSING` without multiplying score impact |
| Unresolved company | `UnresolvedCompanyIngestionTest` keeps the article, queues nothing, and counts one bounded reason |
| Fixture scheduler isolation | `FixtureSchedulerIsolationTest` proves both schedulers stay off even when the shell enables them |
| Extraction trust boundary | `EventNormalizationServiceTest` rejects out-of-scope and future-dated candidates |
| Canonical clustering | `EventClusteringServiceTest` keeps distinct evidence separate and syndication together |
| Daily decay | `DailySnapshotServiceTest` writes a fresher, lower decayed score for an active company |
| Point-in-time replay | `ReplayServiceTest` excludes future documents/live clusters and accepts a newly relevant linked document |
| Key issuance safety | `InternalControllersTest` asserts `Cache-Control: no-store` on raw-key issuance |

### Run real ingestion and inspect results

With Polygon/Finnhub/OpenAI keys supplied at runtime, trigger the same complete
pipeline used by the ingestion scheduler:

```bash
curl -X POST http://localhost:8080/internal/ingestion/runs \
  -H "X-Admin-Key: $CATALYST_INTERNAL_ADMIN_KEY"
```

Then query the results:

```bash
curl http://localhost:8080/v1/companies/DELL/catalyst
curl "http://localhost:8080/v1/discovery/catalyzed?minScore=45&limit=20"
```

All `/internal/*` routes require `X-Admin-Key`. The operational endpoints are:

```text
POST /internal/ingestion/runs      run the full ingest-to-snapshot pipeline
                                   (send `Prefer: respond-async` for 202 + runId)
POST /internal/ingestion/ticker-runs
                                   fetch one tracked symbol's news over a window
                                   ({"ticker":"TSN","lookback":"P7D"}), then run
                                   the same extract-to-snapshot steps
POST /internal/workbench/scans     guided run: store market news only
GET  /internal/workbench/symbols   guided run: symbols in stored news
POST /internal/workbench/fetches   guided run: fetch chosen symbols' history
POST /internal/workbench/extractions
                                   guided run: extract chosen articles only
POST /internal/replays             recompute one company at a historical cutoff
POST /internal/api-clients         issue a public API key
```

A pipeline run reports what it actually did. `documentsProcessed` and
`eventsExtracted` keep their original meaning for existing consumers; the
split counters say where the numbers come from:

| Field | Meaning |
| --- | --- |
| `documentsConsidered` | documents drained from the durable queue this cycle (alias of `documentsProcessed`) |
| `documentsCompleted` | documents whose events, clusters, and completed status committed together |
| `documentsSkipped` | documents that were judged irrelevant or had no configured company |
| `eventsInserted` | new fingerprinted event rows written this cycle |
| `eventsReused` | events already stored under the same fingerprint, e.g. after a reprocess |
| `companiesRescored` | companies whose recalculation succeeded; a failure leaves it uncounted and the cycle `PARTIAL` |

`eventsExtracted` remains `eventsInserted + eventsReused`. An event is
identified by its stable facts, not by one model response: source document,
company, type, direction, event timestamp, attributes, and evidence text.
Re-running extraction with different confidence, magnitude, surprise,
materiality, horizon, directness, or offset hints reuses the stored event
instead of forking a second one.

Replay accepts only a ticker and a cutoff, never raw source content:

```bash
curl -X POST http://localhost:8080/internal/replays \
  -H "Content-Type: application/json" \
  -H "X-Admin-Key: $CATALYST_INTERNAL_ADMIN_KEY" \
  -d '{"ticker":"DELL","cutoff":"2026-09-16T10:00:00Z"}'
```

Create a public API key with an internal operation, copy `rawKey` immediately,
and store it in a secret manager. The response has `Cache-Control: no-store`;
only the key hash persists. Enable `CATALYST_API_AUTH_ENABLED=true` to enforce
the key on `/v1/*` requests, then send it as `Authorization: Bearer <rawKey>`.

### Scheduler and migration notes

`catalyst.ingestion.enabled` and `catalyst.snapshots.enabled` both default to
`false`. Automated fixture contexts go further and pin both to `false` with
test properties, so an inherited `CATALYST_INGESTION_ENABLED=true` in the
shell cannot start a real pipeline against real provider keys and race the
trigger a test owns. Scheduler behaviour is proven by tests that opt in
explicitly with their own minimal context and mocked pipeline. Enable the
flags only for one application process: the pipeline's and daily snapshot
task's overlap guards are intentionally in-memory for this POC. The daily
task performs local recalculation only; it makes no provider or LLM call.

One document commits as a unit: its events, their cluster assignments, and
its completed or skipped status land in a single short transaction.
Extraction, normalization, and every embedding call happen before it opens,
so a failure rolls the document back whole and records a retryable or
terminal status separately. A document left `PROCESSING` by a killed run is
still picked up, and reprocessing it reuses its stored events rather than
adding catalyst impact.

A fetched article whose tickers match no configured company is still stored
for audit but never queued for extraction, and no LLM call is made for it.
Each run counts that outcome once, logs only the count and the reason
`NO_CONFIGURED_COMPANY`, and increments
`catalyst_ingestion_documents_total{status="unresolved_company"}`. Repeated
ingestion of the same article does not inflate it.

Each 20-ticker chunk follows provider pages (`next_url` for Polygon) up to
`catalyst.ingestion.max-pages-per-chunk` (default 10, 1–100). If more pages
remain, or a provider repeats a cursor, the provider run ends `PARTIAL` with
`WINDOW_TRUNCATED`, `catalyst_ingestion_window_truncated_total{provider}` is
incremented, and a warning is logged. Truncation does not trigger the fallback
provider and does not mark the provider degraded; raise the page bound or
shorten the lookback instead. A truncated run does not count as a successful
ingestion for freshness.

V2 is additive and safely applies after V1. It backfills document/company
links derivable from existing events. A legacy source document with neither an
event nor a resolvable company link cannot be made replayable automatically;
start from a fresh POC database or re-ingest that material.

### Observability

`/actuator/health` is public for deployment checks and does not reveal health
details. `/actuator/prometheus` exposes the registry in Prometheus format and
requires `X-Admin-Key`. `catalyst.pipeline.concurrency` (default 1, max 16) bounds how
many documents are extracted in parallel. The Micrometer registry records bounded-cardinality pipeline,
document-processing, retry, daily-snapshot, replay, provider, and LLM metrics.
No metric tags include a ticker, company ID, document body, prompt, or secret.

`catalyst_pipeline_cycles_total{status}` includes `cancelled`.
`catalyst_document_processing_retries_scheduled_total` counts retries scheduled
for documents; the older `catalyst_document_processing_retry_attempts_total`
carries the same value and is deprecated because its name suggested executed
attempts. When a cycle fails outright, the internal run response reports the
counters last written to the run record rather than zeros.

`catalyst_ingestion_run_duration_seconds{provider,status}` records one sample
per provider run, including failed and cancelled runs (`status` is `success`,
`partial`, `failed` or `cancelled`).

Provider HTTP calls (Polygon, Finnhub, OpenAI) are measured as
`http_client_requests_seconds{client_name,method,uri,status,outcome,exception}`.
The `uri` tag is the request path or its template (for example
`/v2/aggs/ticker/{ticker}/range/1/day/{from}/{to}`), never a full URL, so API
keys sent as query parameters and per-ticker values stay out of tags. Every
provider client has explicit timeouts (`catalyst.<provider>.connect-timeout`,
`read-timeout`; OpenAI uses `extraction-read-timeout` and
`embedding-read-timeout`). A timeout or other I/O failure is classified as
`TEMPORARY_UNAVAILABLE` and retried with backoff, not recorded as invalid output.

LLM cost is also exported as `catalyst_llm_estimated_cost_usd_total{operation,model}`,
incremented only when the cost of a call is known. Model IDs are recorded as
their family: a dated snapshot such as `gpt-4o-mini-2024-07-18` is recorded,
priced and tagged as `gpt-4o-mini`. With `LANGSMITH_TRACING=true`, every LLM
call is exported as a span unless `LANGSMITH_SAMPLING_PROBABILITY` lowers the
rate. Only LLM spans are exported: HTTP server and provider HTTP spans stay
local, and application logs and metrics are never exported over OTLP.

Every response carries an `X-Request-Id` header. A caller-supplied
`X-Request-Id` is kept when it is 1–64 characters of `A-Z a-z 0-9 . _ -`;
otherwise the server generates one. Error bodies return the same value as
`requestId`, and log lines include it in brackets after the level. An
unexpected failure returns `500 INTERNAL_ERROR` without internal detail and is
logged once at ERROR with its stack trace under that request ID. Only
caller-input validation returns `400 INVALID_REQUEST`; unknown routes return
`404 NOT_FOUND` and unsupported methods `405 METHOD_NOT_ALLOWED`.
Connect the registry to the deployment's chosen monitoring backend rather than
logging raw provider payloads.

---

### Batch mode (cron / CI hosts)

Without an always-on process, run one cycle and exit:

```bash
CATALYST_BATCH=true SPRING_MAIN_WEB_APPLICATION_TYPE=none java -jar build/libs/catalyst-radar-0.0.1-SNAPSHOT.jar
```

It runs one full pipeline cycle (ingestion, extraction, scoring) and then the daily snapshot pass, and exits
with 0 (PARTIAL included) or 1 (a step failed or threw). Snapshots run even after a failed cycle, so the daily
history stays continuous. Keep `catalyst.ingestion.enabled` and `catalyst.snapshots.enabled` off in this mode.
Reads (`/v1/companies/{ticker}/timeline`) then come from a normal start against the same database.

## Domain model

The central distinction in CatalystRadar is:

```text
SourceDocument != Event
```

A news article is a source document.

A source document may describe multiple events.

Multiple documents may describe the same underlying event.

Example:

```text
Reuters article
Bloomberg article
Yahoo syndication

        ↓

GUIDANCE_RAISE
BACKLOG_GROWTH
```

Catalyst scoring is based on canonical events, not article count.

This prevents duplicated reporting from artificially increasing a company's score.

---

## Event taxonomy

v0.1 uses a controlled event taxonomy.

Top-level event families:

```text
EARNINGS
GUIDANCE
COMMERCIAL
PRODUCT_TECH
CORPORATE_ACTION
CAPITAL_ALLOCATION
ANALYST
REGULATORY
LEGAL
MANAGEMENT_OWNERSHIP
INDUSTRY_EXTERNAL
```

Examples of event types include:

```text
EARNINGS_BEAT
EARNINGS_MISS

REVENUE_BEAT
REVENUE_MISS

GUIDANCE_RAISE
GUIDANCE_CUT

BACKLOG_GROWTH
BACKLOG_DECLINE

BOOKINGS_ACCELERATION
BOOKINGS_DECELERATION

CONTRACT_WIN
CONTRACT_LOSS

LARGE_ORDER
ORDER_CANCELLATION

CUSTOMER_WIN
CUSTOMER_LOSS

DEMAND_ACCELERATION
DEMAND_DECELERATION

TAKEOVER_TARGET
ACQUISITION_ANNOUNCED

BUYBACK_ANNOUNCED

ANALYST_UPGRADE
ANALYST_DOWNGRADE

APPROVAL_GRANTED
APPROVAL_DENIED

LEGAL_WIN
LEGAL_LOSS

CEO_DEPARTURE
INSIDER_BUY

INDEX_INCLUSION
INDEX_EXCLUSION

PEER_POSITIVE_READTHROUGH
PEER_NEGATIVE_READTHROUGH

CUSTOMER_CONFIRMATION
CUSTOMER_WEAKNESS
```

---

## Event attributes

An event contains structured information beyond its type.

Conceptually:

```kotlin
data class CatalystEvent(
    val companyId: UUID,
    val type: EventType,
    val direction: Direction,

    val confidence: Double,
    val magnitude: Double?,
    val surprise: Double?,
    val materiality: Double?,

    val sourceQuality: SourceQuality,
    val expectedHorizon: EventHorizon,
    val directness: Directness,

    val scheduled: Boolean,

    val eventTimestamp: Instant,
    val discoveredAt: Instant,

    val extractorVersion: String
)
```

Important dimensions include:

* direction
* confidence
* magnitude
* surprise
* materiality
* source quality
* event horizon
* direct vs inferred event
* scheduled vs unscheduled event

---

## Catalyst score

CatalystRadar uses deterministic scoring.

The LLM extracts structured information, but it does not decide the final score.

Conceptually:

```text
EventScore =
    BaseWeight
  × Confidence
  × SourceQuality
  × Materiality
  × Surprise
  × Directness
  × Novelty
  × TimeDecay
```

Company-level scores combine effective event scores and a convergence bonus for independent event families.

Example:

```text
GUIDANCE_RAISE
+
BACKLOG_GROWTH
+
CONTRACT_WIN
+
ESTIMATE_REVISION_UP
```

is considered stronger than four articles describing the same guidance increase.

All scoring logic must be versioned.

Example:

```text
score-v1
score-v2
```

Historical snapshots retain the scoring version used to calculate them.

---

## Catalyst states

The initial state machine is:

```mermaid
stateDiagram-v2
    NORMAL --> WATCH
    WATCH --> BUILDING
    BUILDING --> CATALYZED
    CATALYZED --> HIGH

    HIGH --> CATALYZED
    CATALYZED --> BUILDING
    BUILDING --> WATCH
    WATCH --> NORMAL
```

Initial score bands:

```text
NORMAL       0–25
WATCH       25–45
BUILDING    45–65
CATALYZED   65–80
HIGH         80–100
```

Thresholds are provisional and will be calibrated using historical evaluation.

---

## Catalyst velocity

The current score alone is not sufficient.

CatalystRadar also tracks score change over time:

```text
velocity1d
velocity3d
velocity7d
```

Example:

```text
score today       = 63
score 7 days ago  = 31

velocity7d        = +32
```

A rapidly accelerating `BUILDING` company may be more relevant than a stale company with a higher absolute score.

---

## API

All public APIs are versioned.

Base path:

```text
/v1
```

Initial endpoints:

```http
GET /v1/companies/{ticker}

GET /v1/companies/{ticker}/events

GET /v1/companies/{ticker}/catalyst

GET /v1/companies/{ticker}/timeline

GET /v1/events

GET /v1/discovery/catalyzed

GET /v1/discovery/transitions

GET /actuator/health
```

Example discovery request:

```http
GET /v1/discovery/catalyzed
    ?state=BUILDING,CATALYZED
    &minScore=55
    &minVelocity7d=8
    &limit=50
```

Example response:

```json
{
  "asOf": "2026-09-17T00:00:00Z",
  "results": [
    {
      "ticker": "XYZ",
      "company": "Example Corp",
      "score": 71.4,
      "state": "CATALYZED",
      "velocity7d": 18.7,
      "velocity7dBaselineAvailable": true,
      "events7d": 6,
      "downsideScore": 4.2,
      "confidence": 0.88
    }
  ]
}
```

Discovery ranks active companies only. `events7d` (in discovery and in
`/catalyst`) is the number of distinct clusters, with unclustered events
counted individually, discovered in the 7 days ending at that company's
snapshot `asOf`. `velocity7dBaselineAvailable` is `false` when no snapshot
exists 7 days before `asOf`; `velocity7d` is then `0` because there is nothing
to compare against, not because the score was flat. `downsideScore` (0–100)
is the strength of negative catalysts alone: the headline `score` nets them
against positive ones and floors at 0, so a company dominated by bad news has
a low score and a high downside. Use `sort=DOWNSIDE` and `minDownside` to rank
or filter by it. Snapshots saved before V6 carry `downsideScore = 0`.
Both discovery reads accept a repeated `ticker` parameter (at most 50) to
narrow results to a chosen list, such as the companies followed in the UI.

`/v1/discovery/transitions` is the "what changed" feed: state transitions of
active companies, newest first, each with `fromState`, `toState`, `direction`
(`UPGRADE` or `DOWNGRADE`, from the state order), score and `transitionedAt`.
`since` defaults to 24 hours ago and may reach back at most 30 days; filter
with `direction` and repeated `state` (target state). Pages hold at most 100
rows (`limit`, default 50) and continue with `cursor` from `nextCursor`. A
transition is a band crossing: a large move inside one state does not appear
here. `/timeline` returns the
newest snapshots and transitions in the window (transitions in ascending
order); `snapshotsTruncated` and `transitionsTruncated` report that older
entries exist beyond `limit`.

---

## Provider abstraction

Third-party APIs must remain behind interfaces.

Example:

```kotlin
interface NewsProvider {
    suspend fun fetch(query: NewsQuery): List<RawArticle>
}
```

```kotlin
interface MarketDataProvider {
    suspend fun getCompany(ticker: String): CompanyReference?
}
```

```kotlin
interface EventExtractionProvider {
    suspend fun extract(
        document: SourceDocument
    ): ExtractedEvents
}
```

Initial implementations may include:

```text
PolygonNewsProvider
FinnhubNewsProvider
PolygonMarketDataProvider
OpenAiEventExtractionProvider
```

The domain layer must not contain Polygon-, Finnhub-, or OpenAI-specific models.

---

## Ingestion pipeline

```mermaid
sequenceDiagram
    participant S as Scheduler
    participant P as News Provider
    participant DB as PostgreSQL
    participant L as LLM Extractor
    participant C as Clustering
    participant E as Catalyst Engine

    S->>P: Fetch recent documents
    P-->>S: Documents

    S->>DB: Persist new source documents

    S->>L: Extract structured events
    L-->>S: Events

    S->>DB: Persist events

    S->>C: Find duplicate/related events
    C-->>S: Canonical clusters

    S->>E: Recalculate affected companies
    E->>DB: Store catalyst snapshot
```

The v0.1 ingestion process uses scheduled polling backed by a durable
PostgreSQL processing record for retries. A separate message broker is
deliberately not required for the POC.

In practice the "Persist events" and "Find duplicate/related events" steps are
one unit: clustering decides first (its embedding call runs before the
transaction) and the document's events, cluster assignments, and final
processing status then commit together, or not at all.

---

## Historical replay

Replayability is a core requirement. For the supported v0.1 artifact versions,
replay selects only company-linked source documents discovered by the requested
cutoff, re-extracts them, and rebuilds temporary canonical clusters without
reading live events or live cluster IDs.

That produces a non-persistent historical result with:

```text
validated replay candidates
temporary canonical clusters
company score and state
velocity calculated from cutoff-bounded snapshots
```

Unsupported version changes fail fast. A future taxonomy, extractor, or score
version requires an explicit versioned implementation and regression data;
replay does not silently mix artifact versions.

---

## Model and prompt versioning

Each LLM extraction stores information such as:

```text
provider
model
prompt_version
extractor_version
input_tokens
output_tokens
latency
estimated_cost
```

This allows:

* prompt regression testing
* cost monitoring
* historical replay
* extraction comparison
* debugging unexpected events

---

## Evaluation strategy

CatalystRadar is designed to be validated empirically.

The first benchmark focuses on liquid US stocks with large subsequent price movements.

Example positive cases:

```text
forward return >= +10%
over 1, 3, 5 or 10 sessions
```

Candidate restrictions may include:

```text
market cap > $2B
price > $5
minimum average daily liquidity
```

For each target event date `T0`, historical catalyst state is evaluated using only data available at:

```text
T-10
T-7
T-5
T-3
T-1
```

Matched control companies are required to measure false positives and avoid hindsight bias.

Key metrics include:

```text
precision
recall
false-positive rate
lead time
forward return
maximum favorable excursion
maximum adverse excursion
coverage
```

The central hypothesis is:

> Companies entering BUILDING or CATALYZED state should exhibit a meaningfully higher probability of subsequent large moves than matched control companies.

---

## Testing

The project should include:

### Unit tests

For:

* scoring
* time decay
* convergence bonus
* state transitions
* provider normalization
* event clustering rules

### Integration tests

Using Testcontainers for PostgreSQL.

### Provider tests

External providers should be tested through mocks or WireMock rather than live API calls during normal CI.

### Golden extraction dataset

A version-controlled set of representative documents should test LLM extraction behavior.

Example expected result:

```json
{
  "eventType": "GUIDANCE_RAISE",
  "direction": "POSITIVE",
  "company": "DELL"
}
```

Changes to prompts or extraction models should be measurable against this dataset.

---

## Principles

CatalystRadar follows a few core principles.

### Deterministic scoring

LLMs classify and extract.

Application code scores.

### Explainability

Every catalyst score must be traceable back to the events that created it.

### Point-in-time correctness

Historical state must only depend on information available at that point in time.

### Provider independence

External APIs are adapters, not domain dependencies.

### Replayability

Stored source data should allow the intelligence pipeline to be recomputed.

### Minimal infrastructure

Do not introduce distributed infrastructure before there is a demonstrated need for it.

---

## Roadmap

### v0.1

* US equities
* Polygon/Finnhub ingestion
* OpenAI event extraction
* taxonomy-v1
* event clustering
* score-v1
* catalyst snapshots
* REST API
* discovery API
* historical replay foundation

### v0.2

Potential additions:

* SEC filings
* investor-relations feeds
* direct company sources
* future catalyst calendar
* company relationship graph
* indirect read-through signals
* webhook notifications

### v0.3

Potential additions:

* calibrated CatalystGap
* price reaction modeling
* richer historical backtesting
* multiple news providers
* score calibration based on observed forward returns

---

## Project status and deliberate deferrals

The POC's vertical slice is implemented and verified through automated fixtures:

```text
provider fixture or live provider
    ↓
durable source document + company link + processing state
    ↓
validated evidence-backed event
    ↓
canonical event cluster
    ↓
score/state snapshot and discovery API
    ↓
cutoff-safe replay without persistent side effects
```

The optional [operations backoffice](docs/operations-backoffice.md) extends the original
API-only v0.1 scope. Deliberately deferred are multi-instance scheduling/leases
and trading
features, social/SEC/IR ingestion, webhooks, distributed infrastructure,
large-universe tuning, broad historical backfills, company aliases, and score
calibration. `score-v1` remains code-defined while benchmark reports are used
to make future calibration work visible rather than pretending missing market
data is a valid result.

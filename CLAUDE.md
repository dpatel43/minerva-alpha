# CLAUDE.md

Minerva Alpha backend: a Spring Boot 4.2 modular monolith (Java 25, Gradle Kotlin DSL) for AI-assisted stock monitoring, alerts and analysis with Free/Pro/Premium plans. Phases 1 (foundation), 2 (market data) and 3 (signal engine) are done, plus the alerts backend (Phase 5, milestone 3). The product design is `App Ideas For Earnings.pdf`. Its essentials are summarized below, so you don't need to read the PDF unless a detail is missing.

## Commands

```bash
./gradlew build                                   # compile + all tests (what Jenkins runs). Needs Docker (Testcontainers)
./gradlew :modules:authentication:test # one module
./gradlew :app:test --tests 'com.minerva.alpha.AuthFlowIT'
./gradlew :app:bootRun --args='--spring.profiles.active=dev'   # local run: existing MySQL + Kafka broker, Redis from docker-compose
```

- Gradle needs a JDK 17+ on `JAVA_HOME`, and downloads JDK 25 itself (foojay).
- `./gradlew build` takes a few minutes. While iterating, run a single module's tests.
- Tests: about 176 total.
  - Unit: `PlanTierTest`, `UsMarketCalendarTest`, `AlertSchedulerTest`, `IdentityTokenVerifierTest`, `PemRsaKeysTest`, `ProviderClientsTest`, `ProviderLimitsTest`, `KubeProfileTest`, `PlanResolverTest`, `BillingPropertiesTest`, ai `AnalysisPromptTest`, signals `IndicatorsTest`, `ScoringModelV1Test`, `KeywordSentimentScorerTest`.
  - Integration (`*IT` in `app`): extend `IntegrationTest`, which uses throwaway MySQL `mysql:26.10`, `redis:8` and `apache/kafka-native`.
  - `FakeIdentityProvider` (authentication test fixtures) mints Google and Apple ID tokens against a local JWKS.
  - `FakeMarketDataServer` (marketdata test fixtures) imitates Massive and Finnhub. Stub paths ending in `*` match by prefix. Tests set `scheduling.enabled=false` and call `MarketDataJobs` directly.
  - `FakeRevenueCatServer` (app tests) imitates RevenueCat's v1 customer API; `BillingIT` posts webhooks and calls `RevenueCatSync.reconcileLapsed()` directly.
  - `FakeAnthropicServer` (app tests) imitates Anthropic's Messages and Message Batches APIs (each answer is a valid analysis naming the request's ticker); `AiAnalysisIT` calls `AnalysisBatches.submitNightly()` / `collectFinished()` directly.
  - `FakeExpoPushServer` (app tests) imitates Expo's push API. `AlertsIT` calls `AlertEvaluator` and `PushSender` directly and clears the Redis quote cache per ticker.

## Modules (dependencies go app → api → modules → infrastructure → common)

| Module | Package | Contents |
|---|---|---|
| `common` | `com.minerva.alpha.common` | `PlanTier`, `UserPlanLookup`, `EntitlementLookup`, `MarketDataReader`, `LivePrices`, `ScoreLookup`, `UsMarketCalendar` (trading days, holidays, early closes), events (`UserRegisteredEvent`, `UserDeletedEvent`), exceptions (400/401/403/404/409/503) |
| `infrastructure:database` | – | Liquibase XML changelogs in `src/main/resources/db/changelog/`, MySQL driver |
| `infrastructure:redis` | `...infrastructure.redis` | `RateLimiter`: fixed window, Lua, fails open; `RedisKeys` (`minerva-alpha:` key prefix) |
| `infrastructure:kafka` | `...infrastructure.kafka` | Topic beans; `MarketEventKafkaBridge` sends every `MarketEvent` after commit |
| `modules:authentication` | `com.minerva.alpha.auth` | Google/Apple ID token verifiers, users and identities, access JWT, refresh tokens, `AuthService`, `AccountService` |
| `modules:subscription` | `com.minerva.alpha.subscription` | Plans, user subscriptions, `Entitlements`; implements `UserPlanLookup`, `EntitlementLookup`; `billing/`: RevenueCat webhook handling, customer sync, hourly reconcile |
| `modules:marketdata` | `com.minerva.alpha.marketdata` | `provider/` (interfaces + `massive/`, `finnhub/` adapters, `ProviderClient` throttle and retry), `store/` (JdbcClient), `ingest/` (`MarketDataJobs`, scheduler, Kafka listener), `query/`; implements `SymbolCatalog` |
| `modules:watchlist` | `com.minerva.alpha.watchlist` | `WatchlistService` (plan limit through `EntitlementLookup`, tracking through `SymbolCatalog`) |
| `modules:signals` | `com.minerva.alpha.signals` | `indicators/` (pure functions), `sentiment/`, `scoring/ScoringModelV1` (pure, versioned), `store/`, `service/` (`SignalService`, Kafka `SignalRecalculator`, 19:00 job), `backtest/`; reads market data only through `MarketDataReader` |
| `modules:ai` | `com.minerva.alpha.ai` | AI stock analysis: `StockAnalysisService` (daily allowance, on-demand), `AnalysisBatches` (nightly Message Batch), `AnalysisModel` (Anthropic Java SDK), `AnalysisPrompt`, `AnalysisInputs` (score breakdown, figures, headlines through `common`), `AnalysisStore` (JdbcClient) |
| `modules:alerts` | `com.minerva.alpha.alerts` | Alert rules (`AlertService`, plan limit and Pro-only score alerts), `AlertEvaluator` (live quotes, daily bars and score events through Kafka, evening score check), `AlertTrigger` (fires once, conditional update), inbox (`AlertInboxService`), push devices and `PushSender` (Expo outbox) |
| `api` | `com.minerva.alpha.api` | Controllers (`/api/v1/auth/*`, `/me`, `/symbols`, `/stocks/{ticker}/*`, `/watchlist`, `/alerts`, `/alerts/events`, `/devices`, `/stocks/{ticker}/analysis`), `SecurityConfiguration`, `@RequiresPlan`, `AuthRateLimitFilter`, `ApiExceptionHandler` (ProblemDetail) |
| `app` | `com.minerva.alpha` | `MinervaAlphaApplication`, `application*.yml`, integration tests |

- Modules talk only through `common`: Spring events and interfaces such as `UserPlanLookup`, `EntitlementLookup`, `SymbolCatalog` and `MarketDataReader`. Never through each other's classes. The API layer may combine modules.
- Kafka events: implement `common.event.market.MarketEvent` (topic from `MarketTopics`) and publish with `ApplicationEventPublisher`. Modules don't use `KafkaTemplate` directly.
- New modules go in `settings.gradle.kts` and apply the `minerva-alpha.spring-module` plugin.
- Dependency versions live in `gradle/libs.versions.toml`. Shared build logic lives in `build-logic/`.

## Decisions (made by the user; don't change without asking)

- **Database:** MySQL, not Postgres. Liquibase changelogs are **XML**, not YAML. Flyway isn't used.
- **Build:** Gradle, not Maven.
- **Login:** Google and Sign in with Apple only, no passwords.
  - Accounts are linked only when the email is verified.
  - The backend issues its own RS256 access JWT (15 min) and an opaque refresh token. Refresh tokens are stored hashed and rotate on every use. Reusing an old one revokes the whole family.
- **Local MySQL:** dev uses the user's existing `mysqldb` container (localhost:3306, database and user `minerva_alpha`). Credentials are in the git-ignored `.env`. Never print or read them, and don't add another MySQL container. Tests always use Testcontainers, never the shared server.
- **Redis keys:** Redis is shared with other apps in the cluster, so every key is built with `RedisKeys.key(...)` (prefix `minerva-alpha:`) and has an expiry (the shared Redis evicts only expiring keys). There the app signs in as ACL user `minerva-alpha` (`REDIS_USERNAME`/`REDIS_PASSWORD`), which can only touch `minerva-alpha:*` keys and can't run `@dangerous` commands (KEYS, FLUSHALL, CONFIG); a key without the prefix fails with NOPERM. Locally Redis has no users.
- **Kafka:** dev uses the existing shared `broker` container (`localhost:9092`, cp-kafka 7.0.1). Topics start with `minerva-alpha.` and consumer groups with `minerva-alpha-`: in the cluster the app signs in as Kafka user `minerva-alpha` (`kube` profile, SASL/SCRAM on `kafka:9095`), whose ACLs cover only those prefixes, and the broker refuses anything without an ACL: a topic or group named otherwise fails with TopicAuthorizationException or GroupAuthorizationException. Never add Kafka (or any other container) to `docker-compose.yml`: the machine is short on resources.
- **Market data:** free plans for now. Massive Basic allows 5 calls a minute and gives end-of-day data only; Finnhub free allows about 60 a minute. Only tracked symbols get data. The starter list (`starter-symbols`) is SPY plus the S&P 100 (102 tickers); each tracked stock costs 2 Finnhub calls a day for fundamentals (profile and metrics) and 1 per 30-minute news run, so check the Finnhub budget before growing it further.
- **Scores are deterministic:** fixed rules in `ScoringModelV1`; AI (Phase 4) only explains them. Changing thresholds means a new model version. Responses are informational ("setup" labels) with a disclaimer, never buy/sell advice.
- **Scheduling:** `SchedulingConfiguration` (app) turns on `@Scheduled` and ShedLock for all modules; each module's jobs have their own `*.scheduling.enabled` switch (off in tests).
- **CI:** Jenkins (`Jenkinsfile`) builds and pushes `dharmesh12/minerva-alpha` to Docker Hub, then starts `PMA/minerva-alpha-deployment`. There is no GitHub Actions workflow.
- **Deployment (POC):** Helm chart `helm/minerva-alpha-app` in `~/work/deploy-minervafinanceapps` (MicroK8s, release `minerva-alpha`, `https://api.alpha.minervaims.dev`), profile `kube`. It shares that cluster's `mysql`, `kafka` and `redis` with other apps. New env vars the app reads must also be added to the chart's `values.yaml` `env` (or a Secret).
- **CORS:** only for the mobile app's web build: in development and hosted for testers on Cloudflare.
  `minerva-alpha.cors.allowed-origins` (`CORS_ALLOWED_ORIGINS`, chart: `http://localhost:8081,https://alpha.minervaims.dev`)
  on `/api/**`, bearer tokens, no credentials. Empty
  means no browser access from other origins; the phone apps send no Origin and don't need it.
- **Payments:** paid plans are bought in the app stores (Apple in-app purchase, Google Play Billing) through RevenueCat, chosen by the user on 2026-12-09.
  - The app calls `Purchases.logIn(<our user id>)`, so RevenueCat's App User ID is our user UUID; anonymous ids are ignored.
  - `POST /api/v1/billing/revenuecat/webhook` (not in the API docs) checks the shared Authorization header (constant time; the bearer-token resolver skips this path so a "Bearer ..." value isn't read as a user token), then for every user id in the event reads the customer from RevenueCat's v1 API (`GET /v1/subscribers/{id}`, secret key) and sets the plan (`PlanResolver`: highest mapped entitlement still giving access, grace period included, sandbox only with `allow-sandbox`). The event's own contents aren't trusted (RevenueCat's advice), so duplicates and ordering don't matter. 503 when RevenueCat is down, so it retries.
  - Plan rows: one ACTIVE row per user; a change ends the old row (REPLACED, or EXPIRED back to Free) and inserts a new one, `external_ref = 'revenuecat'`. Rows with `external_ref = 'manual-grant'` (given by hand) are never changed by billing.
  - `currentPlan` treats a paid row past `current_period_end` + `period-end-tolerance` (1h) as Free; `RevenueCatReconciler` re-checks lapsed rows hourly. The access token's `plan` claim (used by `@RequiresPlan`) lags up to 15 min: the app should refresh its token after a purchase.
  - Settings `minerva-alpha.billing.*` (env `REVENUECAT_ENABLED`, `REVENUECAT_API_KEY`, `REVENUECAT_WEBHOOK_AUTHORIZATION`, `REVENUECAT_ALLOW_SANDBOX`); off by default, enabled-without-keys fails at startup. Metrics `billing_webhooks_total{result}`, `billing_syncs_total{outcome}`.
- **AI analysis** (Phase 4, chosen by the user on 2026-12-10): Claude **Haiku 5.5** explains a stock's latest score (`GET /api/v1/stocks/{ticker}/analysis`).
  - It never predicts prices or advises buying/selling; it uses only the data given (score parts and factor reasons, key figures, last close and 1-month/1-year change, the last 3 days' headlines, at most 15). Headlines are wrapped in `<headline>` tags with angle brackets removed and the system prompt says they're data, not instructions. Structured output (JSON schema) at effort `low`; `AnalysisContent.cleaned()` enforces at most 3 points of bounded length.
  - One analysis per stock and score date (`stock_analyses`), shared by every user. A nightly Message Batch (half price) at 20:00 New York time on weekdays covers every tracked stock whose latest score (at most 7 days old) has none; a job every 10 min saves finished batches (`ai_analysis_batches`, given up after 30 h). Anything missing is made on demand (a few seconds). A batch result for a score that has moved on to a newer date is dropped.
  - Allowance per user and New York day (`ai_analysis_views`, pruned after 30 days): Free `subscription_plans.max_daily_ai_analyses` (3) different stocks, opening one again is free; unlimited plans get a quiet cap (`unlimited-daily-cap`, 100). 409 when used up; a failed or refused analysis (503) doesn't count.
  - Settings `minerva-alpha.ai.*` (env `AI_ENABLED`, `ANTHROPIC_API_KEY`, `AI_MODEL`); off by default (503, no Anthropic calls), enabled without a key fails at startup. Use its own Console workspace with a spend limit; never the minervafinance key. SDK 3.x sends the key as `Authorization: Bearer`.
  - Metrics `ai_analyses_total{source,result}`, `ai_tokens_total{source,kind}`, `ai_analysis_requests_total{result}`, `ai_batches_total{result}`.
- **Sign-in for the POC:** Google only; Apple stays off (empty `APPLE_CLIENT_IDS`) until the App Store launch.
- **Alerts:**
  - Price above/below on every plan (Free: 5 active, `subscription_plans.max_active_alerts`). Score above/below and label change are Pro and Premium only (403 below); a downgraded user's score alerts stay but don't fire.
  - Price alerts are checked against live Finnhub quotes every 5 minutes in market hours (at most `live-max-symbols` symbols a run), and against each new daily bar's high/low. Bars from before the alert was armed don't count.
  - Metrics: `AlertMetrics` (Micrometer, bounded tags only): `alerts_fired_total{source}`, `alerts_live_runs_total{result}`, `alerts_live_symbols` / `_limit`, `alerts_push_events_total{status}`, `alerts_push_tokens_removed_total`, `alerts_push_oldest_pending_seconds` (one indexed lookup per scrape). Shown on the Grafana dashboard "Minerva Alpha" and used by alert rules, both in the deploy repo's `minerva-alpha-app` chart; rename a metric there too.
  - Market hours come from `UsMarketCalendar` (NYSE rules: 10 holidays with weekend observance, 13:00 early closes). Unscheduled closures go in `minerva-alpha.alerts.extra-closures` (list of dates).
  - Thresholds fire once and switch off (switching on again re-arms); label-change alerts repeat, deduplicated by date and label.
  - Delivery: every fired alert goes to the in-app inbox (`alert_events`) and to the user's phones through Expo's push service (outbox, sent every 20 s). iPhones get pushes only once the paid Apple Developer account is set up in the Expo project. Push receipts aren't checked yet.

## Gotchas already hit

- **IDs and timestamps:** UUIDs are `BINARY(16)`, timestamps are `DATETIME(6)` in UTC (`hibernate.jdbc.time_zone=UTC`).
- **Column types:** `ddl-auto=validate` is strict.
  - A `CHAR` column needs `@JdbcTypeCode(SqlTypes.CHAR)`, otherwise use `VARCHAR`.
  - `provider_subject` is `utf8mb4_bin`, so comparisons are case-sensitive.
- **Generated columns:** MySQL won't allow a STORED generated column on a column that has an `ON DELETE CASCADE` foreign key. Use VIRTUAL, like `user_subscriptions.active_user_id`, whose unique index means one ACTIVE subscription per user.
- **Liquibase table name:** on MySQL its table is uppercase `DATABASECHANGELOG`.
- **Never edit an applied changeset.** Add a new `changes/00N-*.xml` and include it from `db.changelog-master.xml`.
- **Old name in changesets:** the project was called StockPilot until 2026-12-04. Changesets `001`–`013` keep `author="stockpilot"`, because Liquibase identifies a changeset by id, author and file, and a changed author would re-run it. New changesets use `author="minerva-alpha"`.
- **Rollback-only transactions:** an inner `@Transactional` that throws marks the outer transaction rollback-only. Refresh rotation uses `noRollbackFor = AuthenticationFailedException`, so revoking a family is still committed.
- **Rate limit in tests:** the auth rate limiter counts every test request from 127.0.0.1. `application-test.yml` raises the limit, and `AuthRateLimitIT` lowers it again with `@TestPropertySource`.
- **No API docs on the public API.** The `kube` profile turns off springdoc (`/v3/api-docs`, Swagger UI), so the endpoint list isn't public (`KubeProfileTest` guards it). They're on locally (dev, tests); the mobile app's `npm run api:generate` reads `http://localhost:8080/v3/api-docs` from a local dev run.
- **Provider call limits** (`minerva-alpha.marketdata.<provider>.*`, all settable by env var, e.g. `MINERVA_ALPHA_MARKETDATA_FINNHUB_BACKGROUND_CALLS_PER_MINUTE`): `calls-per-minute`, `burst`, `background-calls-per-minute` (jobs' share; the rest is kept for users' quote requests), `interactive-max-wait`, `background-max-wait`; plus `live-prices-max-wait`. Enforced by `RedisProviderThrottle` with Redis `TokenBucket`s shared by all instances (smooth refill, no fixed-window double bursts). Each call says its `CallPriority`: only `FinnhubClient.quote(ticker)` (the app's quote endpoint) is `INTERACTIVE`. Invalid combinations fail at startup. `application-test.yml` lifts every limit; `ProviderThrottleIT` tests the buckets. Metrics `provider_throttle_waits_total` / `provider_throttle_refused_total{provider,priority}` feed the Grafana dashboard and the `MinervaAlphaQuotesThrottled` rule.
- **Market data SQL:** upserts use MySQL's row alias (`INSERT ... AS n ON DUPLICATE KEY UPDATE x = n.x`), because `VALUES()` there is deprecated. `JdbcTemplate.batchUpdate(sql, collection, ...)` is deprecated in Spring 7.1, so use `JdbcClient...batch()`. `JdbcClient.query(X.class).single()` rejects a NULL value such as `MAX()` over no rows.
- **MockMvc query strings:** put query values in `.param()`. Writing `%20` in the URL string gets encoded twice.
- **Spring Boot 4 naming:** it uses modular starters (`spring-boot-starter-webmvc`, `-webmvc-test`), Jackson 3 and Hibernate 7. The Testcontainers 2 class is `org.testcontainers.mysql.MySQLContainer`.

## Roadmap (from the PDF, 12 weeks)

1. Foundation: Spring Boot, database, authentication. **Done.**
2. Market data: Massive (prices) and Finnhub (quotes, fundamentals, news), watchlists, Kafka events. **Done.**
3. Signal engine: opportunity score out of 100 (technical 40, fundamental 30, momentum 15, news sentiment 15), score history, plan-gated API, backtest. **Done.**
4. AI analysis: the LLM *explains* the scores and summarizes news. It never predicts prices. Stock analysis backend **done** (Haiku 5.5, nightly batch + on demand); app screen and AI headline sentiment (`ScoringModelV2`) to do.
5. Mobile app: React Native dashboard, watchlist and alerts (push notifications). Alerts backend **done** (milestone 3); app screens in `minerva-alpha-mobile`.
6. Launch: testing, subscriptions through Apple and Google in-app purchases (backend side via RevenueCat done; app paywall and store setup to do), Apple token revocation on account deletion (TODO in `AccountService`), beta.

Planned modules: stockscanner, technicalanalysis, fundamentalanalysis, aisignals, portfolio, news, analytics, plus infrastructure notifications.

Plans:
- FREE: $0, 5 watchlist symbols, 3 AI analyses a day.
- PRO: $9.99 a month.
- PREMIUM: $19.99 a month.

The plans are seeded in `005-seed-plans.xml`.

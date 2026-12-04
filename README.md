# StockPilot AI — backend

AI-powered stock monitoring, alerts and analysis. Product design: `App Ideas For Earnings.pdf`.

A Spring Boot 4 modular monolith with MySQL (schema managed by Liquibase XML changelogs), Redis and Kafka.

- Phase 1 (foundation): sign-in with Google and Apple, subscription plans (Free / Pro / Premium).
- Phase 2 (market data): US symbols, daily prices (Massive), quotes, fundamentals and news (Finnhub), watchlists.
- Phase 3 (signal engine): a 0–100 opportunity score per stock from fixed rules, plus a backtest.

## Requirements

- A JDK (17 or newer) to run Gradle. Gradle downloads JDK 25 for compiling the code by itself.
- Docker, for Redis and for the integration tests.
- A Kafka broker on `localhost:9092`. Locally this is the existing shared `broker` container; StockPilot's topics all start with `stockpilot.` and are created at startup.
- A local MySQL server (on port 3306) with a `stockpilot` database and user:

  ```sql
  CREATE DATABASE stockpilot CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
  CREATE USER 'stockpilot'@'%' IDENTIFIED BY '<password>';
  GRANT ALL PRIVILEGES ON stockpilot.* TO 'stockpilot'@'%';
  ```

  Copy `.env.sample` to `.env` at the repo root and fill it in (`cp .env.sample .env && chmod 600 .env`). `.env` is git-ignored and read by the `dev` profile. `.env.sample` lists every setting the app reads from the environment. At minimum:

  ```properties
  DATABASE_URL=jdbc:mysql://localhost:3306/stockpilot
  DATABASE_USERNAME=stockpilot
  DATABASE_PASSWORD=<password>
  MASSIVE_API_KEY=<key from massive.com>
  FINNHUB_API_KEY=<key from finnhub.io>
  ```

  Without the API keys the app still starts, but no market data is loaded.

## Common commands

```bash
./gradlew build                                                    # compile + tests (own throwaway MySQL/Redis/Kafka containers, fake providers)
./gradlew :stockpilot-app:bootRun --args='--spring.profiles.active=dev'   # run locally (starts Redis from docker-compose.yml)
```

Then try http://localhost:8080/swagger-ui.html and http://localhost:8080/actuator/health.

## Modules

| Module | Purpose |
|---|---|
| `stockpilot-common` | Plan tiers, shared events and exceptions |
| `stockpilot-infrastructure:database` | Liquibase XML changelogs (`db/changelog/`) and the MySQL driver |
| `stockpilot-infrastructure:redis` | Redis-backed rate limiter |
| `stockpilot-infrastructure:kafka` | Topic setup; forwards market events to Kafka after the database commit |
| `stockpilot-modules:authentication` | Google/Apple token checks, users, access tokens and refresh tokens |
| `stockpilot-modules:subscription` | Plan catalog, user subscriptions, entitlements |
| `stockpilot-modules:marketdata` | Massive and Finnhub clients behind our own interfaces, scheduled ingestion, stored-data queries |
| `stockpilot-modules:watchlist` | Users' watchlists, limited by plan |
| `stockpilot-modules:signals` | Indicators, scoring model, score history, backtests |
| `stockpilot-api` | REST controllers, security, error handling, OpenAPI |
| `stockpilot-app` | Spring Boot application, config, integration tests |

Shared build settings live in `build-logic/`. Dependency versions are in `gradle/libs.versions.toml`.

## API (v1)

| Method | Path | Auth | |
|---|---|---|---|
| POST | `/api/v1/auth/google` | – | `{idToken}` → tokens |
| POST | `/api/v1/auth/apple` | – | `{idToken, nonce, fullName?}` → tokens |
| POST | `/api/v1/auth/refresh` | – | `{refreshToken}` → new tokens (old refresh token is revoked) |
| POST | `/api/v1/auth/logout` | – | `{refreshToken}` → 204 |
| GET | `/api/v1/me` | Bearer | profile, linked providers, plan entitlements |
| DELETE | `/api/v1/me` | Bearer | delete account → 204 |
| GET | `/api/v1/symbols?query=` | Bearer | search symbols by ticker or name prefix |
| GET | `/api/v1/stocks/{ticker}` | Bearer | profile, key metrics, latest close |
| GET | `/api/v1/stocks/{ticker}/quote` | Bearer | current quote (cached 60 s) |
| GET | `/api/v1/stocks/{ticker}/bars?from=&to=` | Bearer | daily bars (≤ 2 years) |
| GET | `/api/v1/stocks/{ticker}/news?limit=` | Bearer | recent news |
| GET | `/api/v1/watchlist` | Bearer | watchlist with latest close and day change |
| POST | `/api/v1/watchlist` | Bearer | `{ticker}` → 201 added / 200 already there / 409 plan limit |
| DELETE | `/api/v1/watchlist/{ticker}` | Bearer | remove → 204 |
| GET | `/api/v1/stocks/{ticker}/signal` | Bearer | latest score; detail depends on plan (see below) |
| GET | `/api/v1/stocks/{ticker}/signal/history?days=90` | Bearer, Pro+ | daily score history |
| GET | `/api/v1/signals/top?limit=20` | Bearer, Premium | scanner: highest-scoring tracked stocks |
| POST | `/api/v1/admin/backtests` | Bearer, ADMIN | `{from, to, holdDays?, costBps?, slippageBps?}` → 202 with run id |
| GET | `/api/v1/admin/backtests/{id}` | Bearer, ADMIN | run status and report |

Gate features by plan with `@RequiresPlan(PlanTier.PRO)` on a controller method.

## Configuration (environment variables)

| Variable | Meaning |
|---|---|
| `GOOGLE_CLIENT_IDS` | Comma-separated Google OAuth client IDs (web, iOS, Android) |
| `APPLE_CLIENT_IDS` | Comma-separated bundle IDs / Services IDs for Sign in with Apple |
| `JWT_PRIVATE_KEY_LOCATION` | PEM private key (PKCS#8 or PKCS#1) for signing access tokens, e.g. `file:/run/secrets/jwt-private.pem`. Required outside `dev`/`test`. |
| `JWT_PUBLIC_KEY_LOCATION` | Optional PEM public key; derived from the private key when not set |
| `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | MySQL (default URL: `jdbc:mysql://localhost:3306/stockpilot`) |
| `REDIS_HOST`, `REDIS_PORT` | Redis |
| `REDIS_USERNAME`, `REDIS_PASSWORD` | Redis ACL user, when the server has one (in the cluster: user `stockpilot`, limited to `stockpilot:*` keys) |
| `KAFKA_BOOTSTRAP_SERVERS` | Kafka (default `localhost:9092`) |
| `MASSIVE_API_KEY` | Massive (formerly Polygon.io): symbol list and daily prices. Free plan: 5 calls/min, end of day |
| `FINNHUB_API_KEY` | Finnhub: quotes, company profiles, key metrics, news |
| `FORWARD_HEADERS_STRATEGY` | Set to `native` behind a load balancer so rate limiting sees real client IPs |

To generate a signing key:

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt-private.pem
```

## Market data jobs

Times are US Eastern. Only *tracked* symbols get data: the starter list (`stockpilot.marketdata.starter-symbols`) plus every symbol on someone's watchlist.

| Job | When | What |
|---|---|---|
| Symbol list | 06:00 daily, and at first start | US symbol list from Massive (about 3 minutes on the free plan) |
| Daily bars | 18:30 weekdays | One Massive call per day for every stock; catches up missed days |
| History backfill | every 5 min | 2 years of daily bars for a few new tracked symbols per run (such as the starter list), then their profile, metrics and news |
| Fundamentals | 07:00 daily | Finnhub profile and key metrics |
| News | every 30 min, 9:00–17:30 weekdays | Finnhub company news (last 2 days) |

Adding an untracked symbol to a watchlist sends a `stockpilot.marketdata.symbol-tracked` event, and its data loads straight away. Calls to each provider are throttled through Redis to stay within the plan's limit.

## Opportunity score (signal engine)

A 0–100 score per tracked stock from fixed rules (`ScoringModelV1`, version `v1`); AI only explains it (Phase 4). Informational only, not investment advice: every response carries a disclaimer.

| Part | Points | Factors |
|---|---|---|
| Technical | 40 | Trend vs SMA 50/200, RSI 14, MACD 12/26/9, EMA 9/21, Bollinger 20/2, relative volume, 20-day VWAP, 60-day support/resistance |
| Fundamental | 30 | Revenue and EPS growth, P/E, price/sales, debt/equity, price/free cash flow, ROE, gross margin |
| Momentum | 15 | 1/3/6-month returns, 3-month return vs SPY, distance from the 52-week high |
| News sentiment | 15 | Basic keyword score of the last 7 days of news (replaced by AI in Phase 4) |

- Factors without data are skipped and their part is scaled up; a part needs half its factors. A stock needs 60 days of prices to be scored.
- Labels: 75+ strong bullish setup, 60–74 bullish, 40–59 neutral, 25–39 bearish, below 25 strong bearish.
- Scores are recalculated when new prices, fundamentals or news arrive (Kafka), and for every tracked stock at 19:00 ET on weekdays. One row per stock per day in `signal_scores`.
- A change of label, or of 5+ points, publishes `stockpilot.signals.scores` (for AI explanations and alerts later).
- Plans: Free sees the total, label and part scores; Pro adds technical and momentum details, volatility and history; Premium adds fundamental and news details and the scanner.

**Backtests** score only the technical and momentum parts (there's no point-in-time history of fundamentals or news), using only data up to each day. Returns are net of costs and slippage and compared with SPY, reported per score bucket for the first 70% of days (in-sample) and the last 30% (out-of-sample).

To make a user an admin (they get the role at their next sign-in or token refresh):

```sql
INSERT INTO user_roles (user_id, role) VALUES (UUID_TO_BIN('<user id from GET /api/v1/me>'), 'ADMIN');
```

## Jenkins

`Jenkinsfile` runs `./gradlew clean build` (all tests), builds the `Dockerfile` image, pushes `dharmesh12/stockpilot:<build number>` and `:latest` to Docker Hub with the `Jenkins_Dockerhub` credentials, and starts the `PMA/minerva-alpha-deployment` job with `IMAGE_TAG=<build number>`. The agent needs a JDK (17+) and Docker, because the integration tests start MySQL, Redis and Kafka containers. No API keys are needed: the tests use a fake Massive/Finnhub server.

## Deployment

Jenkins pushes the image, then starts the `PMA/minerva-alpha-deployment` job, which installs the Helm chart `helm/stockpilot-app` from the `deploy-minervafinanceapps` repo (see its README) on the MicroK8s cluster. The API is at `https://api.stockpilot.minervaims.dev`.

- Profile `kube` (`application-kube.yml`): JSON logs, forwarded headers from the ingress, `/actuator/prometheus` (refused by the ingress from outside).
- MySQL, Kafka and Redis are shared with other apps (database `stockpilot`, topics `stockpilot.*`, Redis keys `stockpilot:*`).
- The database password and signing key are generated by the chart; provider API keys go in the `stockpilot-providers` Secret.

## Before App Store launch (Phase 6)

- Account deletion must also revoke the user's Apple tokens through Apple's REST API. This needs the `.p8` key. See the TODO in `AccountService`.
- Subscriptions must be billed through Apple and Google in-app purchases (`user_subscriptions.external_ref`).

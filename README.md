# StockPilot AI — backend

AI-powered stock monitoring, alerts and analysis. Product design: `App Ideas For Earnings.pdf`.

A Spring Boot 4 modular monolith with MySQL (schema managed by Liquibase XML changelogs), Redis and Kafka.

- Phase 1 (foundation): sign-in with Google and Apple, subscription plans (Free / Pro / Premium).
- Phase 2 (market data): US symbols, daily prices (Massive), quotes, fundamentals and news (Finnhub), watchlists.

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

Gate features by plan with `@RequiresPlan(PlanTier.PRO)` on a controller method.

## Configuration (environment variables)

| Variable | Meaning |
|---|---|
| `GOOGLE_CLIENT_IDS` | Comma-separated Google OAuth client IDs (web, iOS, Android) |
| `APPLE_CLIENT_IDS` | Comma-separated bundle IDs / Services IDs for Sign in with Apple |
| `JWT_PRIVATE_KEY_LOCATION`, `JWT_PUBLIC_KEY_LOCATION` | PEM key pair for signing access tokens, e.g. `file:/run/secrets/jwt-private.pem`. Required outside `dev`/`test`. |
| `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | MySQL (default URL: `jdbc:mysql://localhost:3306/stockpilot`) |
| `REDIS_HOST`, `REDIS_PORT` | Redis |
| `KAFKA_BOOTSTRAP_SERVERS` | Kafka (default `localhost:9092`) |
| `MASSIVE_API_KEY` | Massive (formerly Polygon.io): symbol list and daily prices. Free plan: 5 calls/min, end of day |
| `FINNHUB_API_KEY` | Finnhub: quotes, company profiles, key metrics, news |
| `FORWARD_HEADERS_STRATEGY` | Set to `native` behind a load balancer so rate limiting sees real client IPs |

To generate a signing key pair:

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt-private.pem
openssl rsa -in jwt-private.pem -pubout -out jwt-public.pem
```

## Market data jobs

Times are US Eastern. Only *tracked* symbols get data: the starter list (`stockpilot.marketdata.starter-symbols`) plus every symbol on someone's watchlist.

| Job | When | What |
|---|---|---|
| Symbol list | 06:00 daily, and at first start | US symbol list from Massive (about 3 minutes on the free plan) |
| Daily bars | 18:30 weekdays | One Massive call per day for every stock; catches up missed days |
| History backfill | every 5 min | 2 years of daily bars for a few new tracked symbols per run |
| Fundamentals | 07:00 daily | Finnhub profile and key metrics |
| News | every 30 min, 9:00–17:30 weekdays | Finnhub company news (last 2 days) |

Adding an untracked symbol to a watchlist sends a `stockpilot.marketdata.symbol-tracked` event, and its data loads straight away. Calls to each provider are throttled through Redis to stay within the plan's limit.

## Jenkins

`Jenkinsfile` runs `./gradlew clean build` (all tests), builds the `Dockerfile` image and pushes `dharmesh12/stockpilot:<build number>` and `:latest` to Docker Hub with the `Jenkins_Dockerhub` credentials. The agent needs a JDK (17+) and Docker, because the integration tests start MySQL, Redis and Kafka containers. No API keys are needed: the tests use a fake Massive/Finnhub server.

## Before App Store launch (Phase 6)

- Account deletion must also revoke the user's Apple tokens through Apple's REST API. This needs the `.p8` key. See the TODO in `AccountService`.
- Subscriptions must be billed through Apple and Google in-app purchases (`user_subscriptions.external_ref`).

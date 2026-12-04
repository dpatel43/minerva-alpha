# StockPilot AI — backend

AI-powered stock monitoring, alerts and analysis. Product design: `App Ideas For Earnings.pdf`.

Phase 1 (foundation): a Spring Boot 4 modular monolith with MySQL (schema managed by Liquibase XML changelogs), Redis, sign-in with Google and Apple, and subscription plans (Free / Pro / Premium).

## Requirements

- A JDK (17 or newer) to run Gradle. Gradle downloads JDK 25 for compiling the code by itself.
- Docker, for Redis and for the integration tests.
- A local MySQL server (on port 3306) with a `stockpilot` database and user:

  ```sql
  CREATE DATABASE stockpilot CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
  CREATE USER 'stockpilot'@'%' IDENTIFIED BY '<password>';
  GRANT ALL PRIVILEGES ON stockpilot.* TO 'stockpilot'@'%';
  ```

  Put the credentials in a `.env` file at the repo root. It is git-ignored and read by the `dev` profile:

  ```properties
  DATABASE_URL=jdbc:mysql://localhost:3306/stockpilot
  DATABASE_USERNAME=stockpilot
  DATABASE_PASSWORD=<password>
  ```

## Common commands

```bash
./gradlew build                                                    # compile + tests (uses its own throwaway MySQL/Redis containers)
./gradlew :stockpilot-app:bootRun --args='--spring.profiles.active=dev'   # run locally (starts Redis from docker-compose.yml)
```

Then try http://localhost:8080/swagger-ui.html and http://localhost:8080/actuator/health.

## Modules

| Module | Purpose |
|---|---|
| `stockpilot-common` | Plan tiers, shared events and exceptions |
| `stockpilot-infrastructure:database` | Liquibase XML changelogs (`db/changelog/`) and the MySQL driver |
| `stockpilot-infrastructure:redis` | Redis-backed rate limiter |
| `stockpilot-modules:authentication` | Google/Apple token checks, users, access tokens and refresh tokens |
| `stockpilot-modules:subscription` | Plan catalog, user subscriptions, entitlements |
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

Gate features by plan with `@RequiresPlan(PlanTier.PRO)` on a controller method.

## Configuration (environment variables)

| Variable | Meaning |
|---|---|
| `GOOGLE_CLIENT_IDS` | Comma-separated Google OAuth client IDs (web, iOS, Android) |
| `APPLE_CLIENT_IDS` | Comma-separated bundle IDs / Services IDs for Sign in with Apple |
| `JWT_PRIVATE_KEY_LOCATION`, `JWT_PUBLIC_KEY_LOCATION` | PEM key pair for signing access tokens, e.g. `file:/run/secrets/jwt-private.pem`. Required outside `dev`/`test`. |
| `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | MySQL (default URL: `jdbc:mysql://localhost:3306/stockpilot`) |
| `REDIS_HOST`, `REDIS_PORT` | Redis |
| `FORWARD_HEADERS_STRATEGY` | Set to `native` behind a load balancer so rate limiting sees real client IPs |

To generate a signing key pair:

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt-private.pem
openssl rsa -in jwt-private.pem -pubout -out jwt-public.pem
```

## Jenkins

`Jenkinsfile` runs `./gradlew clean build` (all tests), builds the `Dockerfile` image and pushes `dharmesh12/stockpilot:<build number>` and `:latest` to Docker Hub with the `Jenkins_Dockerhub` credentials. The agent needs a JDK (17+) and Docker, because the integration tests start MySQL and Redis containers.

## Before App Store launch (Phase 6)

- Account deletion must also revoke the user's Apple tokens through Apple's REST API. This needs the `.p8` key. See the TODO in `AccountService`.
- Subscriptions must be billed through Apple and Google in-app purchases (`user_subscriptions.external_ref`).

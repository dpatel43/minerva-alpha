# CLAUDE.md

StockPilot AI backend: a Spring Boot 4.2 modular monolith (Java 25, Gradle Kotlin DSL) for AI-assisted stock monitoring, alerts and analysis with Free/Pro/Premium plans. Phase 1 (foundation) is done. The product design is `App Ideas For Earnings.pdf`. Its essentials are summarized below, so you don't need to read the PDF unless a detail is missing.

## Commands

```bash
./gradlew build                                   # compile + all tests (what Jenkins runs). Needs Docker (Testcontainers)
./gradlew :stockpilot-modules:authentication:test # one module
./gradlew :stockpilot-app:test --tests 'com.stockpilot.AuthFlowIT'
./gradlew :stockpilot-app:bootRun --args='--spring.profiles.active=dev'   # local run: existing MySQL + Redis from docker-compose
```

- Gradle needs a JDK 17+ on `JAVA_HOME`, and downloads JDK 25 itself (foojay).
- `./gradlew build` takes a few minutes. While iterating, run a single module's tests.
- Tests: about 47 total.
  - Unit: `PlanTierTest`, `IdentityTokenVerifierTest`.
  - Integration (`*IT` in `stockpilot-app`): extend `IntegrationTest`, which uses throwaway MySQL `mysql:26.10` and `redis:8`.
  - `FakeIdentityProvider` (authentication test fixtures) mints Google and Apple ID tokens against a local JWKS.

## Modules (dependencies go app → api → modules → infrastructure → common)

| Module | Package | Contents |
|---|---|---|
| `stockpilot-common` | `com.stockpilot.common` | `PlanTier`, `UserPlanLookup`, events (`UserRegisteredEvent`, `UserDeletedEvent`), exceptions (401/404/503) |
| `stockpilot-infrastructure:database` | – | Liquibase XML changelogs in `src/main/resources/db/changelog/`, MySQL driver |
| `stockpilot-infrastructure:redis` | `...infrastructure.redis` | `RateLimiter`: fixed window, Lua, fails open |
| `stockpilot-modules:authentication` | `com.stockpilot.auth` | Google/Apple ID token verifiers, users and identities, access JWT, refresh tokens, `AuthService`, `AccountService` |
| `stockpilot-modules:subscription` | `com.stockpilot.subscription` | Plans, user subscriptions, `Entitlements`; listens to user events |
| `stockpilot-api` | `com.stockpilot.api` | Controllers (`/api/v1/auth/*`, `/api/v1/me`), `SecurityConfiguration`, `@RequiresPlan`, `AuthRateLimitFilter`, `ApiExceptionHandler` (ProblemDetail) |
| `stockpilot-app` | `com.stockpilot` | `StockPilotApplication`, `application*.yml`, integration tests |

- Modules talk only through `common`: Spring events and interfaces such as `UserPlanLookup`. Never through each other's classes.
- New modules go in `settings.gradle.kts` and apply the `stockpilot.spring-module` plugin.
- Dependency versions live in `gradle/libs.versions.toml`. Shared build logic lives in `build-logic/`.

## Decisions (made by the user; don't change without asking)

- **Database:** MySQL, not Postgres. Liquibase changelogs are **XML**, not YAML. Flyway isn't used.
- **Build:** Gradle, not Maven.
- **Login:** Google and Sign in with Apple only, no passwords.
  - Accounts are linked only when the email is verified.
  - The backend issues its own RS256 access JWT (15 min) and an opaque refresh token. Refresh tokens are stored hashed and rotate on every use. Reusing an old one revokes the whole family.
- **Local MySQL:** dev uses the user's existing `mysqldb` container (localhost:3306, database and user `stockpilot`). Credentials are in the git-ignored `.env`. Never print or read them, and don't add another MySQL container. Tests always use Testcontainers, never the shared server.
- **CI:** Jenkins (`Jenkinsfile`) builds and pushes `dharmesh12/stockpilot` to Docker Hub. There is no GitHub Actions workflow.

## Gotchas already hit

- **IDs and timestamps:** UUIDs are `BINARY(16)`, timestamps are `DATETIME(6)` in UTC (`hibernate.jdbc.time_zone=UTC`).
- **Column types:** `ddl-auto=validate` is strict.
  - A `CHAR` column needs `@JdbcTypeCode(SqlTypes.CHAR)`, otherwise use `VARCHAR`.
  - `provider_subject` is `utf8mb4_bin`, so comparisons are case-sensitive.
- **Generated columns:** MySQL won't allow a STORED generated column on a column that has an `ON DELETE CASCADE` foreign key. Use VIRTUAL, like `user_subscriptions.active_user_id`, whose unique index means one ACTIVE subscription per user.
- **Liquibase table name:** on MySQL its table is uppercase `DATABASECHANGELOG`.
- **Never edit an applied changeset.** Add a new `changes/00N-*.xml` and include it from `db.changelog-master.xml`.
- **Rollback-only transactions:** an inner `@Transactional` that throws marks the outer transaction rollback-only. Refresh rotation uses `noRollbackFor = AuthenticationFailedException`, so revoking a family is still committed.
- **Rate limit in tests:** the auth rate limiter counts every test request from 127.0.0.1. `application-test.yml` raises the limit, and `AuthRateLimitIT` lowers it again with `@TestPropertySource`.
- **Spring Boot 4 naming:** it uses modular starters (`spring-boot-starter-webmvc`, `-webmvc-test`), Jackson 3 and Hibernate 7. The Testcontainers 2 class is `org.testcontainers.mysql.MySQLContainer`.

## Roadmap (from the PDF, 12 weeks)

1. Foundation: Spring Boot, database, authentication. **Done.**
2. Market data: Massive (historical and real-time prices) and Finnhub (fundamentals, financials, news). Kafka comes in here.
3. Signal engine: deterministic technical and fundamental scoring. The opportunity score out of 100 is technical 40, fundamental 30, momentum 15, news sentiment 15.
4. AI analysis: the LLM *explains* the scores and summarizes news. It never predicts prices.
5. Mobile app: React Native dashboard, watchlist and alerts (push notifications).
6. Launch: testing, subscriptions through Apple and Google in-app purchases (`user_subscriptions.external_ref`), Apple token revocation on account deletion (TODO in `AccountService`), beta.

Planned modules: marketdata, stockscanner, technicalanalysis, fundamentalanalysis, aisignals, alerts, portfolio, news, analytics, plus infrastructure kafka and notifications.

Plans:
- FREE: $0, 5 watchlist symbols, 3 AI analyses a day.
- PRO: $9.99 a month.
- PREMIUM: $19.99 a month.

The plans are seeded in `005-seed-plans.xml`.

# FixFlow

Project 2 for CEBP: a distributed industrial maintenance system. A technician uploads a photo of a faulty machine, an AI agent analyzes it against the machine's history, and the team follows the resulting maintenance report in a web UI.

## Repository layout

| Path | What it is | Port |
| --- | --- | --- |
| `contracts/` | Shared DTOs, the `report.created` event, `AiReportService` and its mock, the Flyway migrations (plain jar) | – |
| `s1-write/` | S1 write server: auth, report upload, machines; publishes to Kafka (Spring Boot) | 8081 |
| `s2-read/` | S2 read server: Kafka consumer, AI pipeline, every `GET` endpoint (Spring Boot) | 8082 |
| `ai-agent/` | Gemini-backed `AiReportService`, a library loaded by S2 (plain jar) | – |
| `mcp-server/` | Spring AI MCP server with read-only machine tools (Spring Boot) | 8090 |
| `client/` | React + TypeScript + Vite web app, and its Nginx image | 3000 |
| `docker/` | Files Docker Compose mounts: the Postgres init script | – |
| `deploy/` | The Caddyfile of the production setup (`docker-compose.prod.yml`) | 80, 443 |

The root `pom.xml` is the Maven parent: it pins Spring Boot 3.5 and Java 21, and manages the versions of the internal modules and the Spring AI BOM. Add dependencies in a module's own `pom.xml` without a `<version>`.

## Contracts

- [`contracts/openapi.yaml`](contracts/openapi.yaml) describes every S1 and S2 endpoint. The client's API types are generated from it (`npm run gen:api` in `client/`, checked in CI), and its MSW mocks are typed with them.
- What the client expects from S1 and S2 beyond the schemas:
  - The JWT's `sub` claim is the username and `exp` is its expiry. The client shows the username and drops an expired token on load.
  - The browser calls both servers directly from `http://localhost:3000`, so both answer CORS preflights for that origin, allowing `GET`, `POST`, `PUT` and `DELETE` and the `Authorization` and `Content-Type` headers.
  - A `401` on any call signs the user out and sends them to the login page, so only answer `401` for a missing, invalid or expired token. A logged-in user without the right role gets `403`.
- The Java side lives in `com.fixflow.contracts`:
  - `api`: request and response records
  - `event`: the `report.created` event and Kafka topic names
  - `webhook`: the `POST /internal/report-ready` payload
  - `ai`: `AiReportService`, `AiReportResult` and `AiReportException`
  - `model`: the shared enums
- Run S2 with `--spring.profiles.active=mock` to use `MockAiReportService` instead of Gemini. The description decides the severity:
  - fire, smoke, spark or burn → `CRITICAL`
  - leak, overheat, crack or broken → `HIGH`
  - noise, vibration, wear or loose → `MEDIUM`
  - anything else → `LOW`
  - `#fail` anywhere in the description makes the mock throw `AiReportException`, to test the `FAILED` path.
- `OpenApiContractTest` fails the build if the spec and the Java records drift apart. Change a contract only with agreement from both sides, and update both files in the same PR.

## Database

One shared PostgreSQL 16 database. The Flyway migrations live in [`contracts/src/main/resources/db/migration`](contracts/src/main/resources/db/migration), so every module has them on its classpath, but only S1 runs them, on startup.

| Table | Written by | Holds |
| --- | --- | --- |
| `users` | S1 | Logins: username, BCrypt hash, role |
| `machines` | S1 | Name, model, location, install date, days between preventive services |
| `images` | S1 | Where S1 saved each upload, its content type and size |
| `reports` | S1 | One row per upload: machine, user, image, description, status, `completed_at`, `error` |
| `ai_reports` | S2 | The AI result for a report; `report_id` is unique, so a redelivered event can't add a second one |
| `maintenance_events` | seed only | Past maintenance per machine, for `GET /machines/{id}/history` and the MCP tools |

- Columns that hold an enum are `VARCHAR` with a `CHECK` listing the Java enum's names, so `@Enumerated(EnumType.STRING)` maps them. `recommendations` is a `text[]`, which Hibernate maps to a `List<String>` and JDBC to a `String[]`.
- `V2__seed.sql` adds the demo data:
  - Logins `tech1` (TECHNICIAN) and `manager1` (MANAGER), both with the password `fixflow`.
  - 5 machines with fixed IDs, `00000000-0000-4000-8000-000000000101` to `…105`, and 3 to 6 history entries each.
  - The history is dated relative to the day the migration runs. Counting from the last preventive service, Hydraulic Press 02 is overdue, Conveyor Belt 03 and Air Compressor 04 are due within 10 days, and the other two are fine.
- Connection settings come from `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER` and `DB_PASSWORD`. They default to `localhost`, `5432`, `fixflow`, `fixflow` and `fixflow`.
- mcp-server connects as `DB_READONLY_USER`, a login that can only `SELECT`. The Compose database creates it on its first start (`docker/postgres/init`).
- Never edit a migration that is already on `main`. Add a new `V3__….sql` instead.
- `DatabaseMigrationsTest` runs the migrations against a real Postgres (Testcontainers). It checks the six tables, that each `CHECK` matches its Java enum, the seed data, and the constraints the services rely on.
- In S2 or mcp-server tests, add `flyway-core` and `flyway-database-postgresql` with `<scope>test</scope>`. A `@SpringBootTest` then builds the same schema in its Testcontainers database. Keep Flyway out of their runtime dependencies so only S1 migrates.

## Prerequisites

- JDK 21 or newer (the build targets Java 21)
- Node.js 22.22.2+ or 24.15+ (CI and the client image use 24)
- Docker, running: the backend tests start PostgreSQL with Testcontainers, and S1 needs a database to start
- No Maven install needed: use the wrapper (`./mvnw`, or `mvnw.cmd` on Windows)

## Build and run

Backend, from the repo root:

```bash
./mvnw verify                          # build every module and run the tests
./mvnw install -DskipTests             # once, and again after changing contracts/ or ai-agent/
./mvnw -pl s1-write spring-boot:run    # run one service (s1-write, s2-read or mcp-server)
```

S1 needs PostgreSQL to start: run `docker compose up -d postgres` first (see below). It also needs `JWT_SECRET` (32+ characters) and `WEBHOOK_SECRET`, with the same values as S2's: set them in the run configuration when you start S1 from the IDE.

In IntelliJ, open the root `pom.xml` as a project and run the `*Application` class of a service.

Client:

```bash
cd client
npm install
npm run dev        # http://localhost:3000, against S1 and S2
npm run dev:mock   # the same, with a mock API in the browser: no backend needed
npm test           # Vitest
```

See [`client/README.md`](client/README.md) for how the client is organized, and [Run it and demo it](#run-it-and-demo-it) for the demo.

## Docker Compose

`docker-compose.yml` starts the shared infrastructure and the client. Each backend package adds its own service to it.

```bash
cp .env.example .env                      # then fill in JWT_SECRET and WEBHOOK_SECRET
docker compose up -d                      # everything below
docker compose up -d postgres kafka-init  # only the database and Kafka, to run the services from the IDE
docker compose down                       # stop; the data stays in the volumes
docker compose down -v                    # stop and delete the database, Kafka data and uploaded images
```

| Service | Address | What it is |
| --- | --- | --- |
| `postgres` | `localhost:5432` | PostgreSQL 16; creates the read-only login on its first start |
| `kafka` | `localhost:9092` from the host, `kafka:29092` from containers | Kafka in KRaft mode, one node |
| `kafka-init` | – | Creates `report.created` and `report.created.DLT` (3 partitions each), then exits |
| `kafka-ui` | http://localhost:8080 | Topics, messages and consumer groups |
| `s1-write` | http://localhost:8081 | S1 write server (`s1-write/Dockerfile`); see [S1 write server](#s1-write-server) |
| `s2-read` | http://localhost:8082 | S2 read server (`s2-read/Dockerfile`); see [S2 read server](#s2-read-server) |
| `mcp-server` | http://localhost:8090 | MCP server (`mcp-server/Dockerfile`); see [MCP server and the AI agent](#mcp-server-and-the-ai-agent) |
| `client` | http://localhost:3000 | The React app served by Nginx (`client/Dockerfile`) |

- Kafka's auto-create is off, so the only topics are the ones `kafka-init` makes.
- The `images-data` volume holds the uploaded photos. S1 and S2 both mount it at `/data/images`, so run both containers as the same user (UID) to let S2 read what S1 writes. S1's image runs as UID/GID `10001` (`fixflow`).
- The client calls S1 and S2 directly from the browser. Their URLs are baked in when the image is built, from the `VITE_S1_URL` and `VITE_S2_URL` build args.
- The database init script only runs when the `postgres-data` volume is new. After changing it, run `docker compose down -v`.

To add your service, build from the repo root (the Maven build needs the parent `pom.xml` and `contracts/`) and wait for the infrastructure. For example:

```yaml
  s2-read:
    build:
      context: .
      dockerfile: s2-read/Dockerfile
    ports:
      - "8082:8082"
    environment:
      DB_HOST: postgres
      DB_NAME: ${DB_NAME}
      DB_USER: ${DB_USER}
      DB_PASSWORD: ${DB_PASSWORD}
      SPRING_KAFKA_BOOTSTRAP_SERVERS: kafka:29092
      JWT_SECRET: ${JWT_SECRET}
      WEBHOOK_SECRET: ${WEBHOOK_SECRET}
    volumes:
      - images-data:/data/images
    depends_on:
      postgres:
        condition: service_healthy
      kafka-init:
        condition: service_completed_successfully
```

mcp-server connects with `DB_READONLY_USER` and `DB_READONLY_PASSWORD` instead of `DB_USER`/`DB_PASSWORD`, and has no Kafka or images-volume dependency. `s2-read` reaches it at `FIXFLOW_MCP_URL` (Compose sets `http://mcp-server:8090`), only used when it runs with profile `gemini`.

## Run it and demo it

Two ways to run FixFlow for a demo. Rehearse with the first; present with the second once every service is in.

| | Client only, with the mock API | The whole system |
| --- | --- | --- |
| Needs | Node.js | Docker, a filled-in `.env`, and a Gemini API key for the real AI |
| The AI | The mock's keyword rules, done 4 s after the upload | Gemini through S2 (profile `gemini`), or the same keyword rules (profile `mock`) |
| Data | Seeded like `V2__seed.sql`, plus 5 reports. A reload resets it | Kept in Postgres. `docker compose down -v` resets it |

**Client only, with the mock API:**

```bash
cd client
npm install
npm run dev:mock    # http://localhost:3000
```

**The whole system:**

```bash
cp .env.example .env              # fill in JWT_SECRET, WEBHOOK_SECRET and GEMINI_API_KEY
docker compose up -d --build      # build and start everything in docker-compose.yml
docker compose ps                 # wait until every service is up; kafka-init exits once the topics exist
```

S1 (`s1-write`), S2 (`s2-read`) and the MCP server (`mcp-server`) are all in `docker-compose.yml`. A service can still run from the IDE instead (see [Build and run](#build-and-run)), against the Compose database and Kafka.

Before you start, check that both servers answer:

```bash
curl -s localhost:8081/actuator/health                            # S1: {"status":"UP"}
curl -s -o /dev/null -w '%{http_code}\n' localhost:8082/machines  # S2: 401, so it's up and wants a token
```

Then open http://localhost:3000, and Kafka UI at http://localhost:8080.

- S2 runs the AI with Gemini under `SPRING_PROFILES_ACTIVE=gemini`, and with the keyword rules under `mock`, which needs no API key.
- The client image calls `localhost:8081` and `localhost:8082`, baked in when it's built. To demo from another computer, rebuild it with `VITE_S1_URL` and `VITE_S2_URL` (the build args of `client` in `docker-compose.yml`) set to addresses that computer can reach. Then allow the client's new origin on both servers with `FIXFLOW_CORS_ALLOWED_ORIGINS`. To put it on a server with HTTPS, see [Deploy to a server](#deploy-to-a-server).

### Demo script

About 10 minutes. Steps 1 to 9 are the end-to-end flow: login → upload → report shown in the UI. *Whole system* marks steps that need it; the rest work in both setups.

| # | Do | What happens |
| --- | --- | --- |
| 1 | Open http://localhost:3000 and sign in as `tech1`, password `fixflow`. | The Reports list. With the mock API, tech1 already has 4 reports; on a new database, "No reports yet" invites the first one. |
| 2 | Open **Machines**. | When each machine is next due: Hydraulic Press 02 is overdue by 70 days (red), Conveyor Belt 03 and Air Compressor 04 are due within 10 days (gold). |
| 3 | Open **Hydraulic Press 02**. | Its history: the cylinder seal was replaced, and the last inspection found oil seeping again. |
| 4 | Click **Report a fault**. | The new report form, with Hydraulic Press 02 already picked. |
| 5 | Pick a GIF, or a photo over 10 MB. | Refused before anything is uploaded, with the reason under the field. |
| 6 | Pick a JPG or PNG, describe it as "Oil leak under the main cylinder again", and click **Send report**. | A preview of the photo, then the report page: *Pending*, with a loading bar. |
| 7 | *Whole system:* while it's pending, open Kafka UI → Topics → `report.created` → Messages. | The `report.created` event, keyed by the report's ID. Consumers shows the `s2-readers` group. |
| 8 | Wait on the report page. | It turns *Done* by itself, without a reload: the severity, the AI's report, the recommendations and the next service date. The mock takes 4 s and rates a leak High; Gemini usually answers within 30 s and decides for itself. |
| 9 | Open **Reports**. | The new report at the top of the list. |
| 10 | Sign out, and sign in as `manager1`, password `fixflow`. | A gold Manager tag and an Add user tab. Reports shows everyone's reports. |
| 11 | Filter by Status *Done* and Machine *Hydraulic Press 02*, reload the page, then click **Clear filters**. | The list narrows, the filters are in the address and survive the reload, and Clear brings everything back. |
| 12 | In **Machines**, click **Add machine**: Lathe 06, Haas ST-20, Hall C, installed today, service every 30 days. | Its page says "Added Lathe 06.": next service in 30 days, no history yet. |
| 13 | Click **Edit** → **Delete machine** → **Delete**. | Back on the list: "Deleted Lathe 06." |
| 14 | Open Hydraulic Press 02 → **Edit** → **Delete machine** → **Delete**. | Refused: it still has reports (S1 answers `409`), so it stays. |
| 15 | Open **Add user**: username `tech2`, a password of 6 characters or more, role Technician → **Add user**. Then sign out and sign in as `tech2`. | "Added tech2 as a technician." tech2 can sign in right away and starts at "No reports yet". |
| 16 | *Optional, the failure path:* send a report with `#fail` in the description. Mock AI only: the mock API, or S2 with profile `mock`. | The report turns *Failed* and says why. |
| 17 | *Optional, whole system:* open a pending report, stop S2, wait a few seconds, then start it again. | The page says it can't reach the server and keeps trying. Kafka keeps the event, so once S2 is back the report still turns *Done*. |

### When something goes wrong

- **"Can't reach the server" when signing in:** nothing answers on port 8081. Check `docker compose ps` and `docker compose logs s1-write`. A client image built with other URLs calls the wrong place: see above.
- **Signed out right after signing in, with "Your session has expired":** S2 refused S1's token, so S1 and S2 have different `JWT_SECRET`s.
- **A report stays Pending:**
  - If S2 isn't consuming `report.created`, Kafka UI shows a lag on the `s2-readers` consumer group. Events that failed 3 times are in `report.created.DLT`. Check S2's log.
  - If S2's log shows the AI's result but the report still says Pending, the webhook to S1 failed: S1 and S2 need the same `WEBHOOK_SECRET`.
- **A report turns Failed with a Gemini error:** `GEMINI_API_KEY` is missing, wrong or over its quota. Restart S2 with profile `mock` to carry on.
- **S2 won't start at all under profile `gemini`:** it connects to `mcp-server` once, at startup, not per report. Check `mcp-server` is up and reachable at `FIXFLOW_MCP_URL` before starting S2 with that profile.
- **The report has no photo:** S2 can't read `/data/images`. Both servers must mount the `images-data` volume and run as the same user (UID).
- **CORS errors in the browser console:** S1 and S2 must allow the client's origin, `http://localhost:3000` by default (`FIXFLOW_CORS_ALLOWED_ORIGINS`).

## Deploy to a server

`docker-compose.prod.yml` runs the whole stack on one Linux server, behind [Caddy](https://caddyserver.com) on one HTTPS host name. Caddy gets and renews the Let's Encrypt certificate by itself. It has to be one server, because S1 and S2 share the `images-data` volume.

| Path | Goes to |
| --- | --- |
| `/` | `client` |
| `/s1/…` | `s1-write`, without the `/s1` |
| `/s2/…` | `s2-read`, without the `/s2` |
| `/s1/internal/…` | Nobody (`404`): S2 calls S1's webhook over the Compose network |

- Only Caddy publishes ports (80 and 443). Postgres, Kafka and the MCP server stay on the Compose network, and Kafka UI, which has no login, only starts with `--profile tools`, on the server's loopback.
- The client is built with `VITE_S1_URL=https://PUBLIC_HOST/s1` and `VITE_S2_URL=https://PUBLIC_HOST/s2`, and S1 and S2 allow `https://PUBLIC_HOST` as the CORS origin.
- The memory limits fit an 8 GB machine; about 2 GB is in use when idle. The Maven and npm builds want 2 vCPUs and a little swap.

It needs a Linux server with Docker and the Compose plugin, ports 80 and 443 open, and a DNS name for its IP. Without a domain, `<ip>.nip.io` resolves to the IP, e.g. `203.0.113.7.nip.io` (some ISPs' DNS block the similar `sslip.io`).

```bash
git clone https://github.com/ionutbirescu/FixFlow.git && cd FixFlow
cp .env.example .env
# In .env, give every password and secret a strong random value (openssl rand -hex 32), and add:
#   PUBLIC_HOST=203.0.113.7.nip.io
#   SPRING_PROFILES_ACTIVE=gemini    # or mock, which needs no GEMINI_API_KEY
docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d --build --wait
curl -s https://203.0.113.7.nip.io/s2/actuator/health    # {"status":"UP"}
```

- **Update:** `git pull`, then the same `up -d --build`.
- **Kafka UI:** add `--profile tools` to the `up` command, run `ssh -L 8080:localhost:8080 <server>`, and open http://localhost:8080.
- **Change the demo passwords.** `V2__seed.sql` gives `tech1` and `manager1` the password `fixflow`, and this README makes it public. On a public server, give each a new one. S1 checks BCrypt `$2a$` hashes; use the `DB_USER` and `DB_NAME` from `.env`:

  ```bash
  pw=$(openssl rand -hex 12); echo "tech1: $pw"
  hash=$(printf '%s' "$pw" | docker run --rm -i httpd:2.4-alpine htpasswd -niBC 10 "" | tr -d ':\n' | sed 's/^\$2y/$2a/')
  docker compose exec -T postgres psql -U fixflow -d fixflow -c "UPDATE users SET password_hash = '$hash' WHERE username = 'tech1'"
  ```

## S1 write server

`s1-write/` (port 8081) handles login and every command that changes state. It is the only service that runs the Flyway migrations and writes `users`, `machines`, `images` and `reports`.

### Endpoints

| Endpoint | Who | Answers |
| --- | --- | --- |
| `POST /auth/login` | everyone | `200 { token, role }`; `400` missing field; `401` wrong username or password |
| `POST /auth/users` | MANAGER | `201 { id, username, role }`; `400`; `403`; `409` username taken |
| `POST /reports` (multipart `image`, `machineId`, `description`) | TECHNICIAN, MANAGER | `202 { reportId }`; `400`; `413` over 10 MB; `415` not JPG/PNG; `503` too many uploads |
| `POST /machines`, `PUT /machines/{id}` | MANAGER | `201` / `200` with the machine; `400`; `403`; `404` |
| `DELETE /machines/{id}` | MANAGER | `204`; `404`; `409` the machine still has reports |
| `POST /internal/report-ready` | S2, with `X-Webhook-Secret` | `204`, also for a retry; `400`; `401`; `404` |
| `GET /actuator/health` | everyone | `{"status":"UP"}`, for the Docker healthcheck |

- Every error is the `ErrorResponse` JSON. A `500` never shows internal details; they are in the log.
- `401` only for a missing, invalid or expired token; a wrong role gets `403`.

### How an upload works

1. The request thread checks the token, the fields, the size and the format. The format comes from the file's first bytes, not its name.
2. The upload pool saves the file as `/data/images/<imageId>.jpg|png`. The pool has 4 core threads, a queue of 50 and up to 8 threads; past that, uploads get `503`.
3. In one transaction it inserts the `images` row and the `PENDING` `reports` row. If that fails, the file is deleted again.
4. After the commit, `report.created` goes to Kafka with key `reportId` (`@TransactionalEventListener(AFTER_COMMIT)`), and the client gets `202`.
5. S2 calls `POST /internal/report-ready`, and the report becomes `DONE` or `FAILED` with `completed_at`. Only a `PENDING` report changes, so retries and racing calls are safe.

### The JWT

HS256, signed with `JWT_SECRET`, valid for 8 hours. Claims:
- `sub`: the username;
- `uid`: the user's UUID, which S2 uses to show technicians only their own reports;
- `role`: `TECHNICIAN` or `MANAGER`;
- `iat` and `exp`.

### Configuration

| Variable | Default | What |
| --- | --- | --- |
| `JWT_SECRET` | – (required) | HS256 key, 32+ characters, the same as S2's |
| `WEBHOOK_SECRET` | – (required) | Checked in S2's `X-Webhook-Secret` header |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` | `localhost`, `5432`, `fixflow`, `fixflow`, `fixflow` | The shared database |
| `SPRING_KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Compose sets `kafka:29092` |
| `IMAGES_DIR` | `/data/images` | Where uploads are saved. From the IDE, use a folder you can write to, e.g. `IMAGES_DIR=./data/images` |

### Run it

From the IDE, with the database and Kafka from Compose:

```bash
docker compose up -d postgres kafka-init
JWT_SECRET=change-me-to-at-least-32-characters-long WEBHOOK_SECRET=change-me IMAGES_DIR=./data/images \
  ./mvnw -pl s1-write spring-boot:run
```

Or everything in Docker: `docker compose up -d s1-write`. Try it:

```bash
TOKEN=$(curl -s localhost:8081/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"tech1","password":"fixflow"}' | sed 's/.*"token":"\([^"]*\)".*/\1/')
curl -s localhost:8081/reports -H "Authorization: Bearer $TOKEN" \
  -F image=@photo.jpg -F machineId=00000000-0000-4000-8000-000000000102 -F description='Oil leak'
```

Then open Kafka UI at http://localhost:8080: the `report.created` topic has the event, keyed by the `reportId`.

- Each log line carries the request's ID in brackets, `INFO [3f9c2a1b] …`. Send `X-Request-Id` to choose it.
- The tests (`./mvnw -pl s1-write -am verify`) start PostgreSQL and Kafka with Testcontainers, so Docker must be running.
- `UploadFlowEndToEndTest` runs the whole flow through the real server: login, upload, the row and the file, the Kafka message, then the webhook.

## S2 read server

`s2-read/` (port 8082) consumes `report.created` events from Kafka, runs the AI maintenance agent, persists results to `ai_reports`, notifies S1's webhook, and serves every query endpoint.

### Endpoints

| Endpoint | Who | Answers |
| --- | --- | --- |
| `GET /reports` (filters `status`, `machineId`, `from`, `to`, `page`, `size`) | TECHNICIAN (own), MANAGER (all) | `200` paged `ReportSummaryDto` newest first; `400` invalid filter or page/size |
| `GET /reports/{id}` | TECHNICIAN (own), MANAGER (all) | `200` `ReportDetailDto` with `aiReport`; `404` unknown report or another user's report |
| `GET /machines` | TECHNICIAN, MANAGER | `200` list of `MachineDto` sorted by name |
| `GET /machines/{id}/history` | TECHNICIAN, MANAGER | `200` `MaintenanceEventDto` list newest first; `404` unknown machine |
| `GET /images/{id}` | TECHNICIAN (own), MANAGER (all) | `200` raw `image/jpeg` or `image/png` bytes; `404` missing file or another user's image |
| `GET /actuator/health` | everyone | `{"status":"UP"}`, for the Docker healthcheck |

- Every error is the `ErrorResponse` JSON. A `500` never shows internal details; they are in the log.
- A technician requesting another user's report or image receives `404` so existence is not leaked.

### Async processing and robustness

1. `ReportCreatedListener` consumes `report.created` (consumer group `s2-readers`) with manual immediate acknowledgment (`MANUAL_IMMEDIATE`).
2. Transient failures retry 3 times with a 2-second fixed backoff (`KAFKA_RETRY_BACKOFF_MS`, `KAFKA_MAX_RETRIES`); exhausted or malformed messages route to `report.created.DLT`, where `DeadLetterListener` logs full diagnostic headers and acknowledges.
3. `ReportProcessingPipeline` checks `ai_reports` idempotency (and `reports.status`) before invoking `AiReportService` and catches `DuplicateKeyException` on the `uq_ai_reports_report` unique constraint, so redeliveries never duplicate AI work or rows.
4. `AiReportException` (such as `#fail` in the `mock` profile) skips `ai_reports` and calls `POST /internal/report-ready` with `status=FAILED` and the error message.
5. `S1WebhookClient` sends `X-Webhook-Secret` with connect/read timeouts (`5 s` / `10 s`) and retries 5xx or I/O errors up to 3 times with exponential backoff (starting at `500 ms`).

### Configuration

| Variable | Default | What |
| --- | --- | --- |
| `JWT_SECRET` | – (required) | HS256 key, 32+ characters, the same as S1's |
| `WEBHOOK_SECRET` | – | Sent in `X-Webhook-Secret` on `POST /internal/report-ready` |
| `S1_BASE_URL` | `http://localhost:8081` | Base URL of S1; Compose sets `http://s1-write:8081` |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` | `localhost`, `5432`, `fixflow`, `fixflow`, `fixflow` | The shared database |
| `SPRING_KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Also reads `KAFKA_BOOTSTRAP_SERVERS`; Compose sets `kafka:29092` |
| `SPRING_PROFILES_ACTIVE` | `mock` in Compose | `mock` (keyword rules) or `gemini` (real Gemini agent) |
| `GEMINI_API_KEY` | – | Required only when running with the `gemini` profile |
| `FIXFLOW_CORS_ALLOWED_ORIGINS` | `http://localhost:3000` | Comma-separated allowed browser origins |

### Run it

From the IDE or terminal, with PostgreSQL, Kafka and S1 running:

```bash
docker compose up -d postgres kafka-init
JWT_SECRET=change-me-to-at-least-32-characters-long WEBHOOK_SECRET=change-me \
  ./mvnw -pl s2-read spring-boot:run -Dspring-boot.run.profiles=mock
```

To use the real Gemini agent instead of the mock, pass `-Dspring-boot.run.profiles=gemini` and set `GEMINI_API_KEY`.

Or in Docker Compose:

```bash
docker compose up -d s2-read
```

- Run the full unit and Testcontainers integration suite (including `ReadServerEndToEndTest`, which starts PostgreSQL, Kafka and an embedded webhook server): `./mvnw -pl s2-read -am verify`.

## MCP server and the AI agent

Package C: `mcp-server/` (port 8090) exposes four read-only tools over MCP (SSE transport); `ai-agent/` is the `AiReportService` implementation S2 loads under profile `gemini`, which calls Gemini and those tools together to turn a photo and a description into a maintenance report.

### MCP server tools

| Tool | Answers |
| --- | --- |
| `get_machine(machineId)` | The machine's name, model, location, install date and service interval |
| `get_machine_history(machineId, limit)` | Its maintenance events, newest first, limit clamped to `[1, 100]` |
| `get_open_reports(machineId)` | Its `PENDING` reports, newest first |
| `get_maintenance_schedule(machineId)` | Next preventive service due date and days until due (negative when overdue), from the last `PREVENTIVE` event or, if there isn't one, the install date |

- `mcp-server` connects to Postgres as `DB_READONLY_USER`, a login that can only `SELECT`; it never runs migrations and has no Kafka or images-volume dependency.
- Tools are plain `@Tool`-annotated methods (`MachineTools`, `ReportTools`), registered through a `ToolCallbackProvider` bean — no annotation-scanning magic beyond that.

#### Configuration

| Variable | Default | What |
| --- | --- | --- |
| `DB_HOST`, `DB_PORT`, `DB_NAME` | `localhost`, `5432`, `fixflow` | The shared database |
| `DB_READONLY_USER`, `DB_READONLY_PASSWORD` | `fixflow_readonly`, `fixflow_readonly` | The read-only login, created by `docker/postgres/init` on the database's first start |

#### Run it

```bash
docker compose up -d postgres
./mvnw -pl mcp-server spring-boot:run
```

Or in Docker Compose: `docker compose up -d mcp-server`. It always starts, even under S2's `mock` profile, since it's cheap and has no dependency on Kafka or S1.

- `./mvnw -pl mcp-server -am test` runs the tool tests against a real, seeded Postgres (Testcontainers) and also checks the read-only login genuinely can't write.

### The AI agent (`ai-agent`)

`GeminiAiReportService` builds a Spring AI `ChatClient` over Gemini (`GoogleGenAiChatModel`, manual configuration — not the Boot starter, so it never activates outside profile `gemini`) and connects it to `mcp-server`'s four tools via `SyncMcpToolCallbackProvider`, so Gemini can call them while reasoning about a report.

1. The uploaded image is read straight off the shared volume (`fixflow.images.dir`, same `<imageId>.jpg|png` naming S1 writes), sent to Gemini as `Media` alongside the rendered [`prompts/report.st`](ai-agent/src/main/resources/prompts/report.st) template (the technician's description plus `BeanOutputConverter`'s JSON format instructions).
2. The response is parsed with the same `BeanOutputConverter`; a malformed response gets **one retry** (a fresh Gemini call) before giving up with `AiReportException`.
3. The parsed severity and next service date are then blended with `get_maintenance_schedule`'s real data: if the machine is overdue, `LOW`→`MEDIUM` and `MEDIUM`→`HIGH` (an overdue machine with any visible issue is more concerning than the same issue on a well-maintained one); the next service date is always the earlier of what Gemini suggests and what the machine's schedule says is due, so neither a stale guess nor an urgent finding can be pushed out by the other.

#### Configuration

| Variable | Default | What |
| --- | --- | --- |
| `GEMINI_API_KEY` | – (required under profile `gemini`) | Gemini Developer API key; the whole app fails fast at startup without it |
| `fixflow.gemini.model` | `gemini-2.0-flash` | Gemini model name |
| `FIXFLOW_MCP_URL` | `http://localhost:8090` | Where `mcp-server` is; connected once at startup (5 s connect/init timeouts), not per report |
| `fixflow.images.dir` | `/data/images` | Same shared volume S1 writes uploads to |

The Gemini call itself has a 30 s timeout (`HttpOptions`).

#### Testing

- `GeminiAiReportServiceTest` covers prompt rendering, malformed-JSON retry, the preventive-maintenance blending rules, and startup failures (blank API key, unreachable MCP server) — all against a stub `ChatModel`/fake schedule lookup, no network or credentials needed.
- `GeminiAiReportServiceLiveTest` is a real end-to-end check against the real Gemini API and a running `mcp-server`, using the 10 synthetic sample images in [`ai-agent/src/test/resources/sample-images`](ai-agent/src/test/resources/sample-images) (illustrative panels with a label and a simple mark, not real machine photos). It's skipped unless you opt in:

```bash
docker compose up -d postgres mcp-server   # mcp-server must be reachable
FIXFLOW_LIVE_GEMINI_TEST=true GEMINI_API_KEY=your-real-key \
  ./mvnw -pl ai-agent test -Dtest=GeminiAiReportServiceLiveTest
```

## Workflow

- One branch per task, opened as a PR against `main` with 1 reviewer.
- CI (`.github/workflows/ci.yml`) builds and tests the backend; lints, tests and builds the client and checks its API types match `openapi.yaml`; and checks the Compose file and the client image on every PR. Keep it green before merging.

## Development

BTCPay regtest (Lightning invoices, both containerized and host Galt): [btcpay.md](btcpay.md).

Both ways of running Galt need a JDK and the Clojure CLI.

### On the operating system (new checkouts, agents)

Needs git and docker or podman as well. Nothing else has to be set up on the machine.

1. `./scripts/dev.sh up` starts a Postgres container on host port 5433, creates the database and runs the migrations.
   - 5433 keeps a Postgres server already running on 5432 usable. Set `GALT_DEV_DB_PORT` to publish a different port; the script exports `DB_PORT`, so the app and migrations connect there too.
   - To point the app at another database, set `:db-host` / `:db-port` in the config EDN, or `DB_HOST` / `DB_PORT` in the environment or `.env`.
   - The first run imports the bundled geodata sample (`resources/geodata/`). `./scripts/dev.sh geodata` downloads the full dataset and starts over.
2. `./scripts/dev.sh run` starts the app at http://localhost:8081.
   - With `GALT_ENV` unset it runs the `:local` system: `config/default-config.edn`, files stored under `resources/uploads`.
3. `clojure -M:test` runs every test. GitHub Actions runs it, and `./scripts/dev.sh up` followed by a health check, on every pull request (`.github/workflows/test.yml`).

For a REPL run `./scripts/dev.sh up`, then `clojure -M:nrepl`, evaluate `(galt.main/start-system!)` and open http://localhost:8081. `(user/go!)` reloads changed code.

Login, the `scripts/lnurl-login.bb` workflow and admin access: see [login.md](login.md).

`./scripts/dev.sh down` stops Postgres and keeps the data. `./scripts/dev.sh reset` drops the data and starts again. `./scripts/dev.sh` lists the commands.

### In the clj-contain container (manual development)

`clj-contain up` starts the `galt-dev` container from the `:clj-contain` alias in `deps.edn`, with its own Postgres, the full `data/countries-states-cities-database/world.sql` and the `:dev` configuration (`config/dev-galt.edn`, files stored in the shared dev R2 bucket). The host publishes the app on port 13003.

## OpenTelemetry

Set `GALT_OTEL_ENABLED=true` with `GALT_OTEL_ENDPOINT` (the OpenObserve org base URL, e.g. `https://logs.lab.mad.is/api/default`) and `GALT_OTEL_AUTH` (the `Authorization` header value from OpenObserve, e.g. `Basic ...`) to export traces to the `galt_traces_<GALT_ENV>` stream and logs to `galt_logs_<GALT_ENV>` (for example `galt_traces_dev` / `galt_logs_dev`; `GALT_ENV` defaults to `local`). Leave `GALT_OTEL_ENABLED` unset locally to disable. Keep `GALT_OTEL_AUTH` in Coolify, not in config EDN or git.

Routes can opt out of OpenTelemetry with direct route data `:telemetry`:

- `:on` (default when absent) exports traces and logs.
- `:off` exports neither.
- `:traces` exports traces only and skips the request access log.
- `:logs` exports logs only and suppresses traces, so trace correlation is lost.

Method-level data overrides route-level data, e.g. `{:telemetry :on, :get {:handler h, :telemetry :off}}`. Invalid values fail when the router or handler is constructed. `/health` uses `:telemetry :off`.

Route modes control OpenTelemetry export: local/console logs still print, and disabled modes drop logs from the `:galt/otel` Telemere handler (no log records or log-derived span events). Work that stays synchronously on the request thread, including lower-stack logs and spans, inherits the route mode. Detached threads and async callbacks such as SSE need explicit OpenTelemetry/Telemere context propagation to inherit suppression; spans created with an explicit root parent (`:parent (context/root)`) also bypass trace suppression. Method-level `:telemetry` is matched against the incoming HTTP method, so a POST using `_method` uses the route-level mode for telemetry. A route with traces disabled stops trace continuation until a new root span is started.

## Tailwind (new design)

Tailwind CSS v4 compiles `resources/css/tailwind.css` to `resources/public/css/tailwind.css`. The generated file is not committed. Design reference: the root `DESIGN.md` and Google Stitch project `4874504084648683745`. Re-extract tokens with `bb scripts/design-sync.bb`; see `docs/design-sync.md`.

- Build once: `npm install && npm run css`
- Rebuild on change: `npm run css:watch`

## Release & deployment

A push to `production`, or a merge to `master` whose `Test` workflow passes, runs the deploy workflow: it builds the Docker image from that commit (`Dockerfile`: uberjar and the pinned `world.sql`), pushes it to GHCR and tells Coolify to deploy it. A failing test on `master` does not deploy. `docker-entrypoint.sh` waits for Postgres, runs the migrations and starts the server. Set `GALT_ENV` (`staging` or `prod`) and `GALT_CITIES_COUNTRIES_SQL_PATH` (the full `world.sql`); it refuses to start without them. `MIGRATUS_*` and `DB_HOST` point it at the database.

To run a release by hand: `clj -T:build uber`, then `java -jar target/galt-*-standalone.jar migrate` and `java -jar target/galt-*-standalone.jar` with the same variables set.

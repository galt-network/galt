# Project
Clojure project (GALT): Ring/Reitit + Datastar on PostgreSQL, wired with the Donut System.

Also follow `LLM_CODE_STYLE.md` at the repo root when present; it matches the global Clojure style rules.
Read `GLOSSARY.md` before naming domain things: Member ≠ User, and a Connect result is a Hit.

## From a clean checkout
Needs only a JDK, the Clojure CLI, git and docker or podman on the machine. No `.env` and no other setup.

- `./scripts/dev.sh up` starts a Postgres container and runs the migrations. The first run imports the bundled geodata sample; `./scripts/dev.sh geodata` switches to the full dataset, `./scripts/dev.sh geoip` downloads the GeoIP database.
- `./scripts/dev.sh run-repl` serves http://localhost:8081. With `GALT_ENV` unset it runs the `:local` system (`config/default-config.edn`, files stored on disk).
- `clojure -M:nrepl` starts a REPL, `clojure -M:test` runs every test.
- `./scripts/dev.sh down` stops Postgres and keeps the data, `./scripts/dev.sh reset` drops the data and starts again.

Agents work this way by default. Start clj-contain only when asked: it is the manual containerized workflow, which sets `GALT_ENV=dev` and stores files in the shared dev R2 bucket.

## Clojure workflow
The running system is the source of truth for structure: inspect it instead of trusting a written map.

- `clojure -M:nrepl` starts a REPL. `clojure_eval` connects through the project's `.nrepl-port`; if it reports no port, call `list_nrepl_ports` and pass `port`.
- A `clojure_eval` session starts bare in `user`: `require` what you use (`clojure.string`, galt namespaces) and call vars fully qualified.
- Start the system once per JVM with `(galt.main/start-system!)` — only when `@galt.main/running-system` is nil. It starts the system named by `GALT_ENV`, `:local` when unset.
- Dev loop: save the file, then `(user/go!)` (after `(load-file "dev/user.clj")` in a fresh session). clj-reload reloads the changed namespaces; `galt.main/before-ns-unload` stops the running system and `after-ns-reload` starts it again, so the live system matches the saved code without a JVM restart.
- Inspect before writing: `(clj-mcp.repl-tools/find-symbols "lnurl")`, then `doc-symbol`, `source-symbol`, `list-vars`, `list-ns`.
- Structure, read from the live system:
  - files: `glob src/galt/**/*.clj`; deps: `deps.edn`; migrations: `resources/migrations/`
  - namespaces: `(clj-reload.core/find-namespaces #"galt\.connect.*")`
  - wiring: `(update-vals (:donut.system/instances @galt.main/running-system) (comp sort keys))` → `:env`, `:storage`, `:gateways`, `:use-cases`, `:app`
  - a component's protocol: `(mapv #(.getName ^Class %) (.getInterfaces ^Class (class instance)))`
  - docs: `docs/architecture.md`, `docs/adr/`, `GLOSSARY.md`
- Tests: `(require 'galt.x.y-test) (clojure.test/run-tests 'galt.x.y-test)` in the REPL, or `clojure -M:test galt.x.y-test` in a clean JVM (`clojure -M:test` runs everything). No database needed.
- Edit with the built-in editor. `clojure_edit` / `clojure_edit_replace_sexp` are fallbacks when a string edit cannot match; run `paren_repair` on delimiter errors.
- Prototype in `clojure_eval`, check edge cases, then save.

## Conventions
- Use cases return `[:ok result nil]` or `[:error nil errors]`. Connect search is the exception: called from the handler, it returns `[:ok hits]` and is not a Donut `:use-cases` component.
- Clean Architecture per module: `domain/` is pure (protocols, entities with `clojure.spec`, use cases), `adapters/` holds records + HoneySQL and a `new-*-repository` constructor, `external/routes.clj` holds Reitit routes. Wire new components in `src/galt/core/system.clj`.
- Session keys: `:user-id`, `:member-id`, `:admin`. `db_session_store.clj` is unused: don't wire it without a `session_storage` migration.
- Datastar attributes use `:` delimiters (`data-bind:foo`, not `data-bind-foo`); SSE at `/datastar-sse`. Comments are shared by posts and events.
- Store asset keys, not URLs; compose URLs with `:asset-url`.
- `config/*.edn` and `.env` can hold live credentials: never print them.

## Addresses

How Galt is reached depends on where OpenCode runs:

- **Inside the `clj-contain` container**: the host publishes the app on port 13003, and the browser runs on the host, so the chrome-devtools MCP must use http://127.0.0.1:13003/. Command-line tools inside the container talk to the app directly at http://localhost:8081/.
- **Natively (plain checkout, agent sandbox)**: everything runs on one machine, so both the chrome-devtools MCP and command-line tools use http://localhost:8081/.

`scripts/chrome-devtools-mcp.sh` picks the transport: the SSH bridge when `/run/cdp-key` and `host.containers.internal` exist (the container case), otherwise a local `chrome-devtools-mcp` against the installed Chrome (`CHROME_BIN`, `CHROME_HEADED=1` to run headed).

1. When accessing Galt web page through chrome-devtools MCP use the base URL for the environment above
2. When accessing Galt web page through curl or other command line tools use http://localhost:8081/ as base URL

## Login and payment workflows for programmatic testing

Full flow, headless commands and admin details: `docs/login.md`.

1. If a logged-in session is needed, open `/login` (native: http://localhost:8081/login, container: http://localhost:13003/login). Lightning and Nostr are equal methods.
  - Lightning: `bb scripts/lnurl-login.bb <script-username> <LNURL-string>`. The LNURL string is in the text input after the QR loads; headless agents can use the `curl` + `Datastar-Request` recipe in `docs/login.md`.
  - Nostr: `bb scripts/nostr-login.bb <script-username>`.
  - After a Lightning callback the browser opens `/login/success` automatically; headless agents must GET it with the same cookie jar.
  - The available usernames are `alice` (admin), `bob` and `charlie` (normal), listed in `scripts/lnurl-login.edn`.
2. Admin is the boolean `users.admin` column, set at login when the user's Lightning key is in `:learn-admin-pubkeys` (`config/default-config.edn` for `:local`).
  - `bb scripts/lnurl-login.bb --pubkey alice` prints the pubkey; alice is already in the local config.
  - After changing the list, restart the system to reload the config, then log in again with that Lightning key.
  - For a local `:dev` run, `(user/start-system-with-admin-pub-key "<pubkey>")` appends a key without editing `config/dev-galt.edn`.
  - Verify: `/learn` shows the Admin nav item and `/learn/admin` returns 200; a normal user is redirected to `/login?return_to=%2Flearn%2Fadmin`.

## Tailwind (new design)

The Learn pages use Tailwind CSS v4 with the layout in `src/galt/core/views/new_layout.clj`. Reference tokens and the design guidelines are in the root `DESIGN.md`; the design source is Google Stitch project `4874504084648683745`. Re-extract tokens with `bb scripts/design-sync.bb`; see `docs/design-sync.md`.

- Tailwind classes go in `:class` as a vector of strings: `[:div {:class ["flex" "gap-2"]}]`.
- Write complete static class names only. Never build class names at runtime; the Tailwind scanner must see them.
- Move long or repeated class lists into named constants or small component functions.
- Prefer `@theme` tokens over arbitrary values.
- Keep the class order: layout, spacing, typography, colors, effects, states, responsive.
- Use semantic, accessible markup. Avoid `@apply`.
- Run `npm run css` after adding classes. The generated CSS is not committed.

## Agent skills

### Issue tracker

Issues live in this repo's GitHub Issues, driven by the `gh` CLI. See `docs/agents/issue-tracker.md`.

### Triage labels

Default names: `needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`. See `docs/agents/triage-labels.md`.

### Domain docs

Single-context: one `GLOSSARY.md` and `docs/adr/` at the repo root. See `docs/agents/domain.md`.

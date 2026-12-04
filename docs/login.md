# Login and admin access

How to log in programmatically, and how admin access works. Native development
(`:local`, http://localhost:8081) is the default for agents. Container notes are
at the end.

## How login works

GALT has no passwords. Login is LNURL-auth:

1. `GET /members/login` sets a session cookie.
2. The page fetches `GET /members/login?action=qr-code` as a Datastar SSE
   request, which starts an LNURL-auth challenge and patches the page with a
   `lightning:lnurl1...` string.
3. `scripts/lnurl-login.bb` decodes that string, derives the LUD-05 BIP32
   linking key for the callback host, signs the `k1` challenge and calls
   `/members/login/lnurl-auth?k1=...&sig=...&key=...&galt-session-id=...`.
4. The server verifies the signature, creates the `users` row on first login
   and writes the session. The `key` becomes `users.pub_key`.

The script prints the derived `linking pubkey`; that is the value to put in
`:learn-admin-pubkeys`.

### Script usage

```bash
bb scripts/lnurl-login.bb <user> <lnurl>
bb scripts/lnurl-login.bb --pubkey <user> [--domain HOST]
bb scripts/lnurl-login.bb --list
```

Users and seeds live in `scripts/lnurl-login.edn`. `--pubkey` prints the
linking pubkey for a user; the default domain is `localhost`, matching
`:galt-root-url` in `config/default-config.edn`.

The linking key depends on the domain. `--domain 127.0.0.1` derives a different
user than `--domain localhost`. If you change `GALT_ROOT_URL`, the pubkey
changes too.

## Programmatic login (no browser)

Run from the repo root while the app is on http://localhost:8081.

```bash
JAR=/tmp/galt-cookies.txt
rm -f "$JAR"

curl -s -c "$JAR" http://localhost:8081/members/login -o /dev/null

LNURL=$(curl -s -N -b "$JAR" -c "$JAR" -H 'Datastar-Request: true' \
  'http://localhost:8081/members/login?action=qr-code' --max-time 5 \
  | grep -o 'lightning:lnurl1[a-z0-9]*' | head -1 | cut -d: -f2)

bb scripts/lnurl-login.bb alice "$LNURL"
```

Then send the same cookie jar with requests:

```bash
curl -s -b "$JAR" http://localhost:8081/learn | grep -o 'href="/learn/admin"'
```

The `--max-time 5` only bounds the SSE read; the challenge stays valid for ten
minutes. On success the script prints `Logged in as alice.` and exits 0. If it
exits non-zero on an older checkout with `Failed to send element`, the session
was still written; verify with the `curl` above.

## Users

| script user | pubkey (domain `localhost`) | role |
|---|---|---|
| `alice` | `0200a3eb8f073bd7bfb3907292808c0c1369be802fee435d09e7954cbe6afda75c` | admin |
| `bob` | `020934351b50cbc249e9efc244e0ce180cddadd073019b430bdeb01ca7aeedc6c8` | normal |
| `charlie` | `03e142257a01934e249ff19c379715c7d93524bc2377499aa8a1fdc65fe9a194a9` | normal |

Alice is the admin because that pubkey is in `:learn-admin-pubkeys` in
`config/default-config.edn`. Bob and charlie are normal users, useful for
checking the non-admin path.

## How admin works

There is no admin column in the database. Admin is a session flag:

- `galt.members.domain.use-cases.complete-lnurl-login` writes `:admin true`
  into the session when the login pubkey is in `:learn-admin-pubkeys`.
- `galt.core.infrastructure.web.middleware/wrap-auth` maps `:admin` to the
  `:admin` role. The hierarchy is `[:admin :member :user nil]`.
- Admin routes declare `:min-role :admin`, for example `/learn/admin` in
  `galt.learn.external.routes`.

Consequences:

- Changing `:learn-admin-pubkeys` does not affect an existing session. Log out
  and log in again.
- Restarting the system does not clear sessions: `galt-session-atom` is a
  `defonce` atom. Restarting alone will not grant admin.
- The `:admin` flag is re-derived only at login.

## Adding an admin

1. Get the pubkey:

   ```bash
   bb scripts/lnurl-login.bb --pubkey alice
   ```

2. Add it to `:learn-admin-pubkeys` in the config the running system uses:
   - `:local` (agents, `GALT_ENV` unset): `config/default-config.edn`.
   - `:dev` / clj-contain: `config/dev-galt.edn`. It is a shared environment;
     do not commit a key derived from a seed that is public in this repo (the
     `scripts/lnurl-login.edn` users are).
   - For a local `:dev` run, use the REPL helper instead of editing the file:
     `(user/start-system-with-admin-pub-key "0200a3eb...")`.

3. Restart the system so it reads the new config, then log out and log in.

## Verifying normal vs admin

With the cookie jar from above:

```bash
# admin: nav link present, studio returns 200
curl -s -b "$JAR" http://localhost:8081/learn | grep -o 'href="/learn/admin"'
curl -s -o /dev/null -w '%{http_code}\n' -b "$JAR" http://localhost:8081/learn/admin

# normal user: no nav link, studio redirects to login
curl -s -b "$JAR" http://localhost:8081/learn | grep -c 'href="/learn/admin"'
curl -s -o /dev/null -w '%{http_code} %{redirect_url}\n' -b "$JAR" http://localhost:8081/learn/admin
```

Expected: admin gets the link and `200`; a normal user gets no link and a
`302` to `/members/login?message=You+need+to+be+at+least+admin...`.

In a browser, the admin sees an **Admin** item in the `/learn` header nav and
in the mobile tab bar.

## Troubleshooting

- **Admin item missing after adding the key**: the session predates the config
  change. Log out (`POST /members/logout`) and log in again.
- **Logged in but still normal**: check the pubkey the script printed against
  `:learn-admin-pubkeys`. A different `--domain` (for example `127.0.0.1`)
  produces a different user.
- **`unknown user`**: the name is not in `scripts/lnurl-login.edn`; see
  `--list`.
- **Callback 500 `Failed to send element`**: older code tried to push the login
  result to a closed SSE connection. The session was still written; verify with
  `curl` or use current code, which skips the push when no connection is open.

## Container (clj-contain)

Autonomous agents do not use this path at the moment. If you do: the host
publishes the app on port 13003, but `:galt-root-url` is still
`http://localhost:8081`, so the LNURL callback host is `localhost`. Run the
script where `http://localhost:8081` reaches the app (inside the container), and
use http://127.0.0.1:13003/members/login only when a browser is needed.

# Login and admin access

How to log in programmatically, and how admin access works. Native development
(`:local`, http://localhost:8081) is the default for agents. Container notes are
at the end.

## How login works

GALT has no passwords. A User signs in with a Lightning wallet (LNURL-auth) or a
Nostr key (NIP-07 extension or NIP-46 remote signer). Both methods are equal, and
a new User is created on the first successful login.

1. `GET /login` sets a session cookie and offers both methods.
2. `GET /login/lightning` (or `GET /login/nostr`) starts the chosen method:
   - Lightning fetches `GET /login/lightning/challenge` as a Datastar SSE
     request and shows a `lightning:lnurl1...` string.
   - Nostr fetches `GET /login/nostr/challenge` and signs a kind `22242` event
     whose content is the challenge.
3. The wallet calls
   `/login/lightning/callback?k1=...&sig=...&key=...`; the Nostr signer POSTs
   `{"event": ...}` to `/login/nostr/verify`. The server verifies the proof,
   creates the User and links the key as an Identity on first login.
4. The browser opens `GET /login/success`, which completes the login and rotates
   the session. Every User sees the success page; a new User's Continue goes to
   `/users/me/edit?return_to=<target>`, an existing User's goes to the target.

A User has at most one Lightning and one Nostr Identity and can link or unlink
them at `/users/me/identities`. The last Identity cannot be unlinked.

`scripts/lnurl-login.bb` and `scripts/nostr-login.bb` act as wallets/signers for
development. They never touch GALT internals, only the HTTP endpoints.

### Lightning script usage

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

### Nostr script usage

```bash
bb scripts/nostr-login.bb <user> [--base-url URL] [--return-to PATH]
bb scripts/nostr-login.bb --pubkey <user>
bb scripts/nostr-login.bb --list
```

Keys are NIP-06 keys derived from the same seeds as `scripts/lnurl-login.edn`,
so a script user keeps one Nostr identity across runs. The script reads the
challenge, signs the event and follows the redirect through `/login/success`.

## Programmatic login (no browser)

Run from the repo root while the app is on http://localhost:8081.

### Lightning

```bash
JAR=/tmp/galt-cookies.txt
rm -f "$JAR"

curl -s -c "$JAR" http://localhost:8081/login -o /dev/null

LNURL=$(curl -s -N -b "$JAR" -c "$JAR" -H 'Datastar-Request: true' \
  'http://localhost:8081/login/lightning/challenge' --max-time 5 \
  | grep -o 'lightning:lnurl1[a-z0-9]*' | head -1 | cut -d: -f2)

bb scripts/lnurl-login.bb alice "$LNURL"

# The callback only records the verified challenge. Complete the login with the
# same cookie jar:
curl -s -b "$JAR" -c "$JAR" -o /dev/null -w '%{http_code} %{redirect_url}\n' \
  http://localhost:8081/login/success
```

A new User gets `302 /users/me/edit?return_to=%2F`; an existing User gets `200`.
The cookie jar is now signed in.

### Nostr

```bash
bb scripts/nostr-login.bb alice
```

## Users

| script user | Lightning pubkey (domain `localhost`) | role |
|---|---|---|
| `alice` | `0200a3eb8f073bd7bfb3907292808c0c1369be802fee435d09e7954cbe6afda75c` | admin |
| `bob` | `020934351b50cbc249e9efc244e0ce180cddadd073019b430bdeb01ca7aeedc6c8` | normal |
| `charlie` | `03e142257a01934e249ff19c379715c7d93524bc2377499aa8a1fdc65fe9a194a9` | normal |

Alice is the admin because that Lightning pubkey is in `:learn-admin-pubkeys` in
`config/default-config.edn`. Bob and charlie are normal users, useful for
checking the non-admin path.

## How admin works

Admin is a boolean `users.admin` column, not a role hierarchy:

- A new User created by a Lightning login gets `admin true` when the verified
  key is in `:learn-admin-pubkeys`.
- An existing User gets `admin true` when they log in again with a Lightning key
  that is in the list.
- `galt.core.infrastructure.web.middleware/wrap-auth` reads the User and writes
  `:admin` into the request; routes declare `:min-role :admin`, for example
  `/learn/admin` in `galt.learn.external.routes`.

Changing `:learn-admin-pubkeys` requires a system restart to reload the config,
then a Lightning login with that key. A session alone does not grant admin.

## Adding an admin

1. Get the Lightning pubkey:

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

3. Restart the system so it reads the new config, then log in again with that
   Lightning key.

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
`302` to `/login?return_to=%2Flearn%2Fadmin`.

In a browser, the admin sees an **Admin** item in the `/learn` header nav and
in the mobile tab bar.

## Troubleshooting

- **Admin item missing after adding the key**: the config was not reloaded, or
  the User did not log in again with the listed Lightning key. Restart the
  system and log in.
- **Logged in but still normal**: check the pubkey the script printed against
  `:learn-admin-pubkeys`. A different `--domain` (for example `127.0.0.1`)
  produces a different User.
- **`unknown user`**: the name is not in `scripts/lnurl-login.edn`; see
  `--list`.
- **Callback returns OK but requests are unauthenticated**: the callback alone
  does not finish the login. Load `GET /login/success` with the same cookie
  jar, as in the programmatic recipe.
- **`Challenge expired` / `Challenge already used`**: challenges are single-use
  and valid for 60 seconds. Start a fresh login.

## Container (clj-contain)

Autonomous agents do not use this path at the moment. If you do: the host
publishes the app on port 13003, but `:galt-root-url` is still
`http://localhost:8081`, so the LNURL callback host is `localhost`. Run the
script where `http://localhost:8081` reaches the app (inside the container), and
use http://127.0.0.1:13003/login only when a browser is needed.

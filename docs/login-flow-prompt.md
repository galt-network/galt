# Technical Prompt: LNURL-auth + Nostr Login Implementation Context

Refactor and implement passwordless login for the GALT web application supporting two equal authentication methods: LNURL-auth (LUD-04) and Nostr (primarily NIP-07 and NIP-46). Both methods must be first-class alternatives; neither is principal. The system must collect the absolute minimum information (cryptographic public keys only by default). No KYC, no email, no phone, no mandatory profile data.

The design for these screens are in Google Stitch project 4874504084648683745 with the same names as described here preceeded with Auth, e.g. "Login Selector" is "Auth - Login Selector", "Lightning Login" is "Auth - Lightning Login", etc. Find them and use their design when you need the view designs.
The authentication related screens don't have the navigation bar layout thought out. The principal value of them is the login related content and UI elements for the login flow.

## Product Context
- Repository: https://github.com/galt-network/galt
- Stack: Clojure (Ring/Reitit), PostgreSQL, Datastar/Hiccup frontend
- Principles: optional anonymity, planned Nostr integration, Lightning used for group funding (non-custodial), group-based self-moderation

## Authentication Methods Overview

### LNURL-auth (LUD-04)
- Spec: https://github.com/lnurl/luds/blob/luds/04.md (and related LUD-05 / LUD-13 for key derivation)
- Server generates a one-time 32-byte challenge (`k1`), embeds it in an LNURL (bech32-encoded HTTPS URL with `tag=login` and optional `action`).
- User’s Lightning wallet derives a domain-specific linking key from its seed, signs the challenge with secp256k1, and GETs the callback URL with `sig` and `key`.
- Server verifies the signature, ensures the challenge is unused and unexpired, then establishes a session for that linking public key.
- Important constraints:
  - Challenges must be strictly single-use and short-lived.
  - Linking keys are domain-specific (privacy: different sites see different keys).
  - Domain used for derivation must stay stable (subdomain changes create new identities).
  - Support the common actions: login, register, link, auth.
  - Frontend needs a way to observe completion (polling, SSE, or WebSocket) because the wallet calls the server directly.

### Nostr Login
- Core identity: Nostr public key (hex / npub).
- Primary practical paths for web:
  - NIP-07: browser extension exposing `window.nostr` (`getPublicKey`, `signEvent`). Spec: https://github.com/nostr-protocol/nips/blob/master/07.md
  - NIP-46: remote signer / bunker (`bunker://` or `nostrconnect://`). Spec: https://github.com/nostr-protocol/nips/blob/master/46.md
  - Optional later: NIP-98 for ongoing HTTP request authentication (kind 27235 events in Authorization header). Spec: https://github.com/nostr-protocol/nips/blob/master/98.md
- Typical challenge-response: server issues a nonce/challenge; client (via extension or bunker) signs a Nostr event containing the challenge; server verifies Schnorr signature and freshness.
- Constraints:
  - Prefer extension and bunker flows; avoid requiring users to paste nsec.
  - Challenges must be single-use and time-bounded.
  - Support both desktop (extension) and mobile (bunker / QR) users.
  - Useful libraries / references: nostr-tools, various NIP-07/46 implementations, nostr-login widget examples.

## Screen Flow References
Use these screen names when implementing navigation and state:
- Login Selection Screen → branches to Lightning Login Screen or Nostr Login Screen
- Lightning Login Screen: displays QR / LNURL, shows status, handles expiration and retry
- Nostr Login Screen: extension detection, bunker connection (QR or URI), signing status
- Login Success / Redirect State
- Optional Profile Completion Screen (skippable, first login only)
- Linked Identities / Settings Screen (allows linking the second method to an existing account)

## Implementation Constraints & Ideas
- Identity model: a user is primarily identified by one or more public keys (LNURL linking key and/or Nostr pubkey). Creating an account on first successful authentication is acceptable and preferred for minimalism.
- Linking: once logged in, a user should be able to attach the other authentication method to the same account (reuse the Lightning Login Screen or Nostr Login Screen in “link” mode).
- Session: standard session cookie or signed token after successful verification is fine. The cryptographic proof is only needed at login time.
- Minimal data: store only what is required to recognize the returning user and optional voluntary profile fields. Do not invent mandatory personal data.
- Security: one-time challenges, short expiration, proper signature verification (secp256k1 for LNURL, Schnorr for Nostr), HTTPS only, rate limiting on challenge endpoints.
- Frontend: the Lightning flow is asynchronous (wallet talks to server); the Nostr flow is mostly client-driven signing then a verification POST. Both need clear pending / success / error states.
- Existing references worth reading before coding:
  - LNURL specs and passport-lnurl-auth style examples
  - Nostr NIPs 07, 46, 98
  - GALT PROJECT_SUMMARY.md and current architecture in the repository
  - Common patterns: challenge tables (ephemeral), identity linking, polling endpoints for LNURL

You can reuse existing LNURL-auth logic but resort to refactoring and creating new parts of the system if it makes the architecture simpler and more reliable. Don't worry about maintaining backwards compatibility because the project is in early development so we can change everything that's needed.
The current authentication system and user/member distinction, data stored in cookies and back-end authentication logic should all be considered as outdated and up for revision if it helps the this new approach.

Consider implementing the two login paths to the point where a returning user is recognized and a new user is created, then add linking and the optional profile step. Keep the implementation aligned with GALT’s existing Clojure/PostgreSQL patterns and the screens defined above.

# Users sign in with public keys only

**Status**: Accepted

## Context

GALT stores as little as possible about the people who use it: no email, phone, password or mandatory profile. Until now a `users` row held one LNURL-auth linking key and a separate `members` row held the profile, so "signed in" and "has a profile" were two different things. A session was created by a wallet callback that carried the browser's session key inside the QR code. Two login methods are needed as equals (Lightning through LNURL-auth, Nostr through NIP-07 and NIP-46), and one person must be able to use either for one account.

## Decision

A **User** is the account and comes into being at first login. GALT recognises a User only through **Identities**: public keys stored in `identities`, at most one Lightning (an LNURL-auth linking key) and one Nostr (a Nostr public key). There is no password, email, phone or other identifier, and no registration step separate from logging in. The profile (display name, avatar, description, location) is optional and lives on the user row. A signed-in User can attach the other method by **Linking** it and can **Unlink** an Identity as long as one remains. Admin is a boolean on the user row.

Every login rests on a single-use **Challenge** with a short lifetime. The QR code and the login URLs contain the Challenge alone, never a session identifier. The session cookie is replaced at login and carries only the User id.

Account recovery is planned as a set of one-time recovery codes, not as an email or phone identifier.

## Considered Options

**Email or password login, or email as recovery.** Familiar and recoverable, but it forces GALT to hold and verify personal data, against the principle of optional anonymity. Rejected.

**Keep separate `users` (credential) and `members` (profile) rows.** It made "who is signed in" depend on a second row and a second id. Rejected; "member" is reserved for a future concept, the paying user.

**One account per key, no linking.** Simplest, but a person with a Lightning wallet and a Nostr key would have two accounts and lose their progress between them. Rejected.

## Consequences

- Losing the key behind every Identity loses the account until recovery codes exist.
- Nostr profile data is not fetched from relays; the profile shown is what the User entered in GALT.
- The Lightning linking key is derived from the hostname GALT is served from (LUD-05), so moving to another domain gives every Lightning user a new Identity.
- Sessions are stored in the database, so a deploy does not log users out.

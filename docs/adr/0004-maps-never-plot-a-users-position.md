# Maps never plot a User's position

GALT promises that locations stay at city-level or pseudonymous precision, yet a User's stored position may be an exact point. Every map therefore draws Users only as unnamed per-city counts placed at the city's centre (per-country counts at the country's centre when only the country is known, nothing when neither is), while Groups and Events are drawn at their own location.

## Considered Options

- Plot each User's stored position: breaks the promise for every User whose position is exact.
- A per-User opt-out flag: defers the same mistake to a setting. A city count reveals less about a User than the public profile already does, so there is no flag.

## Consequences

- A map label names a city and nothing else: no count, no name, no status.

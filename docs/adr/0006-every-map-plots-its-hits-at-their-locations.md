# Every map plots its Hits at their own Locations

**Status**: Accepted

## Context

A Location can be a city, a country, or an exact point, and a User chooses how precise theirs is. The earlier decision (ADR 0004, now replaced) treated an exact User point as something no map may show, so every map drew Users only as unnamed per-city counts. Connect now lists a User's Location on the same row as the User and tells them in the profile form that the location is shown with their name on the Connect map. Hiding every User pin no longer matches the page or the promise made to the User.

## Decision

Every map plots a Group or Event at its own Location. Connect also plots each User at their Location when the current filters include that User. A Hit without a Location is not plotted. On Connect a marker is coloured by type, and a marker's inspect card shows the same location label, name, date and size as its row.

The landing page's preview map is the one exception: it keeps Users as unnamed per-city counts (per-country counts when only the country is known) and plots Events at theirs. It never names a User and does not otherwise change.

## Considered Options

**The old approach: maps never plot a User's position.** Keep drawing Users only as unnamed per-city counts everywhere, including Connect. Rejected for Connect because a visitor inspecting a User's row cannot find that User on the globe, and the profile form now tells the User the opposite.

**A per-User opt-out flag.** Defers the same decision to a setting and adds a second privacy model to explain and test. A User already chooses their Location's precision, and the profile form states where it appears, so no flag is needed.

**Plot Users only for signed-in visitors.** Hides public directory data from anonymous visitors for no privacy gain, because the same User and location label are already on the public row. Rejected.

## Consequences

- Connect shows a User's stored precision: a city centre, a country centre, or an exact point.
- The profile form says: "Your location is shown with your name on the Connect map."
- The landing preview map keeps its aggregate city and country counts and never names Users.
- Connect clusters nearby markers into numbered pins so dense areas stay readable; the live directory connection stays one per visible tab.

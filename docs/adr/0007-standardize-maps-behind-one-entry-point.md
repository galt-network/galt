# Standardize maps behind one entry point

**Status**: Accepted

## Context

GALT drew maps four different ways. The landing page and Connect each had a 3D globe (globe.gl) inside one 1,170-line script with module-level singletons, so the two globes shared state and neither could be reused. Six pages had a 2D map (Leaflet): three forms used a shared Location picker, while the Event and Group pages each hand-wrote their own read-only container, without an accessible name or a fallback. A third stack, Leaflet 2.0.0-alpha.1 under Scittle, served only a legacy tab and design previews, and a separate Globo integration served a world-map page. Library URLs and versions were repeated in several namespaces, and only globe.gl was pinned with Subresource Integrity. Nothing tore a map down when Datastar removed its element, and a page whose map library failed to load showed an empty box.

## Decision

`galt.core.views.maps` is the one entry point for every map. A page takes its head tags and its container from there and writes no map code of its own.

**2D.** `leaflet-head-tags` loads Leaflet 2 as an ES module through an inline import map, pinned and SRI-checked. `location-map` is the read-only container and the Location picker the editable one; both are driven by `location-map.js` (`window.GaltLocationMap`), which owns one Leaflet instance per element, destroys it when the element leaves the document and works in both themes over the same OpenStreetMap tiles.

**3D.** `globe-head-tags` loads the shared core `galt-globe.js` (`window.GaltGlobe`), which reads the globe.gl URL and hash from its own script tag, so they live only in `galt.core.views.maps`; `globe` is the container. `GaltGlobe.mount(element, opts)` owns what every globe needs: the WebGL check, loading globe.gl once per page, sizing, theme and reduced-motion changes, the fallback and teardown. A page script owns only its own layers, data and cards: `landing-maps.js` (the landing globe and its flat SVG map) and `connect-globe.js` (the Connect globe, its clustering and inspect card).

**Fallbacks.** Every container is server-rendered with text that says what it is: the Location's name and coordinates for a 2D map, a label for a globe. The runtime removes that text only once the map is drawn, so a blocked CDN, a failed integrity check or missing WebGL still leaves a readable page.

**Removed.** The Scittle stack, the Globo integration with `/world-map`, the `/design/*` previews, the `/users`, `/users/search` and `/groups` list pages and `/invitations/new-request` are gone; Connect is the directory.

## Considered Options

**One wrapper for both engines.** A single component that renders either a Leaflet map or a globe. Rejected: the two share nothing but a container element, so the wrapper would be a switch with two unrelated bodies.

**Keep one script for both globes.** Leaves the module singletons that made the landing and Connect globes share state. Rejected.

**Vendor the libraries.** Serve Leaflet and globe.gl from `/assets`. Rejected for now: a CDN with pinned versions and SRI gives the same integrity guarantee without committing a 1.9 MB bundle, and `galt.core.views.maps` is the one place to change if that is ever wanted.

**Migrate the Nearby tab to the new 2D runtime.** It showed the same Users as the "All" tab on a Leaflet 2.0.0-alpha.1 map. Rejected: Connect already plots every Hit.

## Consequences

- A new page with a map takes `leaflet-head-tags` or `globe-head-tags` and `location-map` or `globe` from `galt.core.views.maps`, and needs no map-library knowledge of its own.
- Every library URL, version and integrity hash lives in `galt.core.views.maps`; no script pins a version.
- Maps are safe to mount more than once and are destroyed when their element leaves the DOM.
- The landing page's flat SVG map stays a landing-only adapter, and there is no shared server-side map-point shape: the landing page's anonymous counts and Connect's Hits are different data.
- The 3D files stay classic scripts, so the core is testable in Node; only `location-map.js` is an ES module.
- Teardown relies on globe.gl's undocumented `_destructor`; a globe.gl upgrade must be checked for it, though the core still releases the WebGL context without it.

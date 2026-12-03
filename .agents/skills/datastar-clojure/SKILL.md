---
name: datastar-clojure
description: Build server-driven reactive web UIs in Clojure with Datastar (data-star). Covers Hiccup templates using data-* attributes, signals, actions, the datastar-clojure SDK (SSE generators, patch-elements!, patch-signals!), http-kit/ring/aleph adapters, and SSE vs plain HTTP responses. Use when a Clojure project uses Datastar, data-star, data-* attributes, Hiccup views, SSE streaming, or d*/patch-* calls.
license: MIT
metadata:
  datastar-js: "1.0.5"
  datastar-clojure: "1.0.0-RC13"
  clojure: "1.12.x"
---

# Datastar for Clojure

Datastar is a hypermedia framework. The server renders HTML and pushes it to the
browser; the browser holds local reactive state called **signals** and sends them
back with every request. There is no JSON API and no client-side router. Clojure
renders the HTML with Hiccup; the `datastar-clojure` SDK writes the SSE response.

## The model (read this first)

- **Signals** are browser state, referenced as `$name` in expressions. Declare
  them with `data-signals`, `data-bind`, `data-computed`, `data-ref`, etc.
  Signal names are camelCase.
- **Expressions** are JavaScript, evaluated by Datastar in the browser. `el` is
  the current element, `evt` is the event. They are **not Clojure**.
- **Actions** such as `@get('/url')` send a request and include signals
  automatically (GET/DELETE as a `datastar` query param, other methods as a JSON
  body).
- **The backend** answers with SSE events that patch elements and/or signals, or
  with a plain `text/html`, `application/json`, or `text/javascript` response.
- **Hiccup only renders server HTML strings.** The SDK has no Hiccup helper:
  render to a string, then pass it to `d*/patch-elements!`.

## Install

```clojure
;; deps.edn — pick ONE adapter
{:deps {dev.data-star.clojure/sdk      {:mvn/version "1.0.0-RC13"}
        dev.data-star.clojure/http-kit {:mvn/version "1.0.0-RC13"}
        com.cnuernber/charred           {:mvn/version "1.043"}
        ;; dev.data-star.clojure/ring  {:mvn/version "1.0.0-RC13"}
        ;; dev.data-star.clojure/aleph {:mvn/version "1.0.0-RC13"}
        }}
```

Load the browser bundle once per page (pin the version; `d*/CDN-url` currently
points at v1.0.4):

```clojure
[:script {:type "module"
          :src "https://cdn.jsdelivr.net/gh/starfederation/datastar@v1.0.5/bundles/datastar.js"}]
```

## Minimal SSE round trip

```clojure
(ns app.page
  (:require [hiccup2.core :as h]))

(defn render [hiccup] (str (h/html hiccup)))

(defn index []
  (render
   [:html
    [:head
     [:script {:type "module"
               :src "https://cdn.jsdelivr.net/gh/starfederation/datastar@v1.0.5/bundles/datastar.js"}]]
    [:body
     [:button {:data-on:click "@get('/hello')"} "Say hello"]
     [:p {:id "hello"}]]]))
```

```clojure
(ns app.handlers
  (:require [starfederation.datastar.clojure.api :as d*]
            [starfederation.datastar.clojure.adapter.http-kit :as hk]
            [app.page :as page]))

(defn hello [request]
  (hk/->sse-response request
    {hk/on-open
     (fn [sse]
       (d*/with-open-sse sse
         (d*/patch-elements!
          sse
          (page/render [:p {:id "hello"} "Hello, world!"]))))}))
```

The ring and aleph adapters expose the same `->sse-response` shape. `on-open` is
mandatory; it runs on the SSE generator after the stream starts.

## Choosing a response type

| Need | Reply with | SDK help |
|---|---|---|
| Several patches, a stream, long-lived connection | `text/event-stream` | `->sse-response` + `patch-*!` |
| Exactly one HTML fragment | `text/html` (+ optional `datastar-selector`, `datastar-mode`) | none; plain Ring map |
| Only update signals | `application/json` (+ optional `datastar-only-if-missing`) | none |
| Run JavaScript | `text/javascript` (+ optional `datastar-script-attributes`) | none |
| Nothing | `204` | none |

Do not reach for SSE when a single fragment suffices: a plain Ring response with
`Content-Type: text/html` and a `datastar-selector` header is simpler and needs
no stream lifecycle. The SDK only implements the SSE path.

## SDK cheat sheet

```clojure
(d*/patch-elements! sse html)              ; -> true, false if stream closed
(d*/patch-elements! sse html {d*/selector "#list" d*/patch-mode d*/pm-append})
(d*/patch-elements-seq! sse [html1 html2]) ; multiple elements lines
(d*/remove-element! sse "#row-3")
(d*/patch-signals! sse (charred/write-json-str {:count 2}))
(d*/execute-script! sse "console.log('hi')")
(d*/console-log! sse "msg")                ; dangerous with user input
(d*/redirect! sse "/next")                 ; dangerous with user input
```

Lifecycle: `with-open-sse` closes on exit; `lock-sse!` serialises concurrent
writes; `close-sse!` returns `true`/`false`.

Reading requests: `d*/get-signals` returns a `String` for GET/DELETE (from
`:query-params "datastar"`, so params middleware is required) and an
`InputStream` otherwise. Parse with `charred/read-json` or cheshire.

Options are keyword vars (use them, don't retype keywords): `d*/selector`,
`d*/patch-mode` (`d*/pm-outer` default, `pm-inner`, `pm-remove`, `pm-replace`,
`pm-prepend`, `pm-append`, `pm-before`, `pm-after`), `d*/element-ns`
(`d*/ns-html`, `ns-svg`, `ns-mathml`), `d*/use-view-transition`,
`d*/view-transition-selector`, `d*/only-if-missing`, `d*/auto-remove`,
`d*/attributes`, `d*/id`, `d*/retry-duration`.

Adapter options: `on-open` (required), `on-close`, `on-exception`,
`write-profile` (default `basic-profile`; also `buffered-writer-profile`,
`gzip-profile`, `gzip-buffered-writer-profile`).

## Hiccup rules

```clojure
[:button {:data-on:click "$count++"
          :data-show "$count > 0"}
 "Increment"]
```

- Use `:data-on:click`, never `:on-click` or React-style handlers.
- Attribute expressions are JavaScript: `"$count + 1"`, not `(inc $count)`.
- Signal-defining keys become camelCase: `:data-bind:user-name` -> `$userName`.
  Modifiers: `:data-on:click__debounce.300ms`, `:data-on:keydown__window`.
- Key-only attributes need `""`, not `true`: `{:data-bind:email ""}`. Hiccup
  renders `true` as `data-bind:email="data-bind:email"`.
- Structured signal payloads are JSON strings:
  `:data-signals (charred/write-json-str {:count 0 :user {:name ""}})`.
  Never use `pr-str`.
- Give every top-level element you patch a stable `:id`; morphing matches by id.
- Hiccup escapes text and attribute values. Keep it that way; only bypass with
  raw-string helpers for trusted content.
- `data-indicator` must be on the same element as the fetch it tracks and must
  be initialised before the action. Keep the attribute map small (an array-map)
  so Hiccup preserves insertion order, with `data-indicator` first.
- Do not mix Reagent/Rum/React-rendered DOM with Datastar-managed DOM. Prefer
  server-rendered `hiccup`/`hiccup2`/Chassis. If forced, isolate the Datastar
  subtree with `data-ignore`.

## Pitfalls

1. Using Clojure syntax inside `data-*` expressions.
2. Forgetting `wrap-params` (or equivalent) and getting `nil` from `get-signals`
   on GET/DELETE.
3. Patching elements without ids, so morphing replaces instead of updating.
4. Using `pr-str` for signal JSON.
5. Reading only `:body` for a GET action.
6. Starting a stream but never closing it (sync Ring closes for you; async and
   long-lived handlers do not).
7. Sending on a shared SSE generator without `lock-sse!`.
8. Interpolating user input into `console-log!`, `console-error!`, or
   `redirect!`.
9. Forgetting `Datastar-Request` semantics and treating every request as an
   action; use `d*/datastar-request?`.
10. Using `text/html` without `datastar-selector` and expecting a specific
    target; the default patch mode is `outer`.
11. Destructuring parsed signals with `{:keys [...]}`: charred returns string
    keys by default, so use `(get signals "email")`.

## Where to look next

- `references/clojure-sdk.md` — full API, options, adapters, profiles, testing.
- `references/attributes.md` — every free `data-*` attribute and modifier.
- `references/actions.md` — actions, options, retries, cancellation, events.
- `references/sse-protocol.md` — wire format, headers, signal transport.
- `references/hiccup.md` — Hiccup/Ring translation, JSON, escaping, libraries.
- `examples/` — runnable end-to-end patterns.
- `assets/starter/` — copy-paste project skeleton.

Datastar Pro attributes and actions are not covered; the repository README
lists them.

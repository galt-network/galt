# datastar-clojure SDK reference

Version `1.0.0-RC13`. The SDK is pre-1.0; verify signatures after upgrading.

## Coordinates

| Artifact | Purpose |
|---|---|
| `dev.data-star.clojure/sdk` | Core API, protocols, test helpers |
| `dev.data-star.clojure/http-kit` | http-kit adapter (`http-kit` and `http-kit2` namespaces) |
| `dev.data-star.clojure/ring` | Generic Ring adapter |
| `dev.data-star.clojure/aleph` | Aleph adapter |
| `dev.data-star.clojure/brotli` | Brotli write profile |
| `dev.data-star.clojure/malli-schemas` | Malli schemas for core API |
| `.../http-kit-malli-schemas`, `.../ring-malli-schemas`, `.../aleph-malli-schemas` | Adapter schemas |

The http-kit artifact depends on `http-kit/http-kit 2.9.0-beta4`. Older http-kit
releases break SSE; do not force a downgrade.

## Namespaces

```clojure
(require '[starfederation.datastar.clojure.api :as d*])
(require '[starfederation.datastar.clojure.adapter.http-kit :as hk])
;; or .adapter.ring :as ring, .adapter.aleph :as aleph
;; .adapter.http-kit2 :as hk2
;; .brotli :as brotli
;; .adapter.test :as test
```

`d*` is the only namespace most code needs. Adapter namespaces expose
`->sse-response` plus the `on-open`, `on-close`, `on-exception`,
`write-profile`, and profile constants.

## `->sse-response`

Common shape (all adapters):

```clojure
(adapter/->sse-response request
  {:status 200
   :headers {"X-My-Header" "value"}
   adapter/on-open       (fn [sse-gen] ...) ; mandatory
   adapter/on-close      (fn [sse-gen & args] ...)
   adapter/on-exception  (fn [sse-gen e ctx] ...)
   adapter/write-profile adapter/basic-profile})
```

- `on-open` is mandatory and runs synchronously once the stream is ready. It
  may block the server thread; offload slow work.
- `on-close` runs after the connection closes, synchronously. Extra arguments
  depend on the adapter (http-kit passes the status code).
- `on-exception` runs when sending an event throws. Returning truthy closes the
  generator. The default closes on `IOException`, rethrows otherwise.
- `:status` defaults to 200. `:headers` are merged over the SDK's SSE headers.
- The SDK sets `Cache-Control: no-cache` and `Content-Type: text/event-stream`,
  adds `Connection: keep-alive` for HTTP/1.0 and older, and adds
  `Content-Encoding` when the write profile compresses.

### Adapter differences

| Adapter | Behaviour |
|---|---|
| `adapter.http-kit` | Calls `http-kit/as-channel`. Status and headers are sent when the handler returns, so middleware that rewrites the response after the handler cannot affect it. `on-close` receives `(sse-gen status-code)`. |
| `adapter.http-kit2` | Returns a response map and does **not** start the stream. Add `hk2/wrap-start-responding` middleware or `hk2/start-responding-interceptor` first in the chain. This variant cooperates with response middleware. |
| `adapter.ring` | Returns a Ring map whose body implements `StreamableResponseBody`. In synchronous mode Ring closes the body when the handler returns; in async mode you must close it yourself. |
| `adapter.aleph` | `on-open` is called synchronously inside the handler. Blocking work must be offloaded (for example to a virtual thread). |

### Write profiles

| Profile | Buffering | Compression |
|---|---|---|
| `basic-profile` (default) | Temporary `StringBuilder` per event | none |
| `buffered-writer-profile` | Permanent `BufferedWriter` | none |
| `gzip-profile` | Temporary buffer | gzip |
| `gzip-buffered-writer-profile` | Permanent writer | gzip |

Compression sets `Content-Encoding: gzip`. Brotli:

```clojure
(require '[starfederation.datastar.clojure.brotli :as brotli])
(aleph/->sse-response request
  {aleph/on-open f
   aleph/write-profile (brotli/->brotli-profile)})
```

Custom profiles are maps of `wrap-output-stream`, `write!`, optional
`content-encoding`, and optional `custom-flush`. Most projects never need one.

## Patching elements

```clojure
(d*/patch-elements! sse-gen html-string)
(d*/patch-elements! sse-gen html-string
  {d*/selector "#items"
   d*/patch-mode d*/pm-append
   d*/use-view-transition true})

(d*/patch-elements-seq! sse-gen [html1 html2])
(d*/remove-element! sse-gen "#row-3")
```

`patch-elements!` returns `true`, or `false` if the stream is already closed.
Each argument must be an HTML **string**. Multi-line strings are split into one
`data: elements ...` line per source line, which is valid SSE.

Options: `d*/id`, `d*/retry-duration`, `d*/selector`, `d*/patch-mode`,
`d*/use-view-transition`, `d*/view-transition-selector`, `d*/element-ns`.

Patch modes: `d*/pm-outer` (default; morph), `pm-inner`, `pm-remove`,
`pm-replace`, `pm-prepend`, `pm-append`, `pm-before`, `pm-after`.

Namespaces: `d*/ns-html` (default), `d*/ns-svg`, `d*/ns-mathml`.

`remove-element!` is `patch-elements!` with an empty body, the selector, and
`pm-remove`.

## Patching signals

```clojure
(d*/patch-signals! sse-gen (charred/write-json-str {:count 2}))
(d*/patch-signals! sse-gen "{\"user\":{\"name\":\"Ada\"}}")
(d*/patch-signals! sse-gen "{\"obsolete\":null}")   ; removes the signal
(d*/patch-signals! sse-gen "{\"count\":0}" {d*/only-if-missing true})
```

Semantics are RFC 7386 JSON Merge Patch: objects merge recursively, `null`
removes a key. The value must be a valid JavaScript object or a JSON string.
Options: `d*/id`, `d*/retry-duration`, `d*/only-if-missing`.

## Scripts

```clojure
(d*/execute-script! sse-gen "console.log('hi')")
(d*/execute-script! sse-gen "initWidget()" {d*/auto-remove false})
(d*/console-log! sse-gen "message")
(d*/console-error! sse-gen "message")
(d*/redirect! sse-gen "/next")
```

`execute-script!` wraps the text in a `<script>` element and appends it to
`body`. `auto-remove` defaults to true. `d*/attributes` adds attributes to the
script tag.

`console-log!`, `console-error!`, and `redirect!` interpolate their argument
verbatim into a JavaScript string literal. Never pass unsanitised user input:
quotes, backslashes, newlines, and `</script>` can break out. Prefer
`execute-script!` with properly encoded data if you need dynamic values.

## Reading requests

```clojure
(defn handler [request]
  (when (d*/datastar-request? request)
    (let [signals (charred/read-json (d*/get-signals request))
          email   (get signals "email")]   ; charred keeps string keys
      ...)))
```

- `d*/get-signals` returns a `String` for GET and DELETE, read from
  `[:query-params "datastar"]`. Add `ring.middleware.params/wrap-params` (or
  your router's parameter middleware) or it will be `nil`.
- For POST/PUT/PATCH/QUERY it returns the request `:body` as an `InputStream`.
- `d*/datastar-request?` is true when the `datastar-request` header is `"true"`.
- The SDK does not parse JSON. Charred (`charred/read-json`), Cheshire, or
  `clojure.data.json` all work. Charred accepts both strings and streams.
- Charred keeps JSON keys as **strings** by default: use
  `(get signals "email")`, not `{:keys [email]}`.

Signals named with a leading underscore are not sent to the backend. This is
how the client keeps local-only state.

## Action string helpers

```clojure
(d*/sse-get "/search")                       ; "@get('/search')"
(d*/sse-post "/signup")                      ; "@post('/signup')"
(d*/sse-put "/item/1" "{contentType: 'form'}") ; "@put('/item/1', {contentType: 'form'})"
(d*/sse-patch "/item/1")
(d*/sse-delete "/item/1")
(d*/sse-query "/search")
```

These build strings only. They do not escape the URL or options; do not feed
them untrusted values.

## Lifecycle and concurrency

```clojure
;; Close exactly once, even on exception.
(with-open-sse sse-gen
  (d*/patch-elements! sse-gen html))

;; Serialise concurrent writers on a shared generator.
(d*/lock-sse! sse-gen
  (d*/patch-elements! sse-gen html)
  (d*/patch-signals! sse-gen signals))

(d*/close-sse! sse-gen) ; true if closed now, false if already closed
```

A generator is backed by a `ReentrantLock`. Multiple threads sending to the
same generator without `lock-sse!` can interleave events.

For one-shot handlers, `close-sse!` at the end of `on-open` (or wrap the body
in `with-open-sse`). For long-lived streams, keep the generator and close it
from `on-close`, a timeout, or a shutdown hook.

## Plain responses (no SDK)

The SDK only produces SSE. For the other Datastar response types, return a
normal Ring map:

```clojure
;; Patch one fragment; default mode is outer.
{:status 200
 :headers {"Content-Type" "text/html"
           "datastar-selector" "#status"}
 :body "<div id=\"status\">Done</div>"}

;; Patch signals.
{:status 200
 :headers {"Content-Type" "application/json"}
 :body "{\"count\":2}"}

;; Execute JavaScript; attributes header is a JSON string.
{:status 200
 :headers {"Content-Type" "text/javascript"
           "datastar-script-attributes" "{\"type\":\"module\"}"}
 :body "console.log('hi')"}

;; No content.
{:status 204}
```

Optional headers: `datastar-mode` (`outer`, `inner`, `remove`, `replace`,
`prepend`, `append`, `before`, `after`), `datastar-use-view-transition`,
`datastar-view-transition-selector`, `datastar-only-if-missing`.

## Testing

`starfederation.datastar.clojure.adapter.test` provides:

- `(test/->sse-gen)` — generator whose `send-event!` returns the event string
  instead of sending it.
- `(test/->sse-recorder)` — generator that records event strings in a volatile
  vector (field `:!rec`).
- `(test/->sse-response request {on-open ...})` — fake Ring response whose
  `:body` is the volatile holding the recorded event strings.

You can assert on the raw SSE text, for example that it contains
`event: datastar-patch-elements` and `data: selector #list`.

## Malli schemas

Add `dev.data-star.clojure/malli-schemas` (and the adapter-specific artifact).
The schema namespaces register `m/=>` signatures on the API vars, so requiring
them in development is enough to feed Malli instrumentation:

```clojure
(require 'starfederation.datastar.clojure.api-schemas
         'starfederation.datastar.clojure.adapter.http-kit-schemas)
;; then instrument the API namespaces with malli.instrument as usual
```

Schemas validate option maps and callback shapes. Keep instrumentation out of
production paths.

## Compatibility notes

- Clojure 1.12.x is the tested baseline.
- Datastar JS and the SDK are versioned independently. The SDK's `CDN-url`
  points at JS v1.0.4; pin the JS bundle explicitly if you need v1.0.5.
- http-kit 2.9.0-beta4 is required by the adapter; the 2.8.x line does not
  stream SSE correctly.
- The SDK targets the free Datastar bundle. Pro-only attributes and actions are
  client-side features and are not covered here.

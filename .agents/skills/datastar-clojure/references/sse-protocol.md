# SSE protocol and response formats

This is the wire format Datastar speaks. The Clojure SDK generates it for you;
this reference is for debugging and for hand-written responses.

## Request format

Every action sends the current signals, except keys beginning with `_`.

| Method | Where signals go |
|---|---|
| GET, DELETE | `datastar` query parameter, a JSON object |
| POST, PUT, PATCH, QUERY | JSON request body |

Requests initiated by an action carry the header:

```
Datastar-Request: true
```

The `datastar` query parameter must be URL-decoded and parsed as JSON. In Ring,
`:query-params` only exists after parameter middleware has run.

## Response headers

An SSE response starts with:

```
Cache-Control: no-cache
Content-Type: text/event-stream
Connection: keep-alive        (only for HTTP/1.0 and older)
```

`Connection` is not sent for HTTP/1.1 or newer. Compression profiles add
`Content-Encoding`.

## Event framing

An SSE event is a set of `field: value` lines terminated by a blank line:

```
event: datastar-patch-elements
data: elements <div id="status">Done</div>

```

The SDK also emits `id:` and `retry:` lines when those options are set. `retry`
defaults to 1000 ms on the client if absent.

## `datastar-patch-elements`

```
event: datastar-patch-elements
data: elements <div id="row-3">...</div>
data: selector #row-3
data: mode outer
data: namespace html
data: useViewTransition true
data: viewTransitionSelector #main

```

| Data line | Required | Meaning |
|---|---|---|
| `elements <html>` | yes | HTML to patch. Repeat the line for multiple fragments; one line per source line. |
| `selector <css>` | no | Target element. Defaults to the top-level element's `id`. |
| `mode <mode>` | no | `outer` (default), `inner`, `remove`, `replace`, `prepend`, `append`, `before`, `after` |
| `namespace <ns>` | no | `html` (default), `svg`, `mathml` |
| `useViewTransition <bool>` | no | `true` enables the View Transition API |
| `viewTransitionSelector <css>` | no | Selector for view transitions; defaults to the document |

`outer` morphs the new HTML into the existing element. Morphing matches
top-level elements by `id`; give every patched top-level element a stable id and
put ids on stateful descendants you want preserved. Use `replace` to skip
morphing and reset state.

To remove an element, send `mode remove` with a `selector` and no `elements`
content (the SDK's `remove-element!` does this).

## `datastar-patch-signals`

```
event: datastar-patch-signals
data: signals {"count":2,"user":{"name":"Ada"}}

```

| Data line | Required | Meaning |
|---|---|---|
| `signals <object>` | yes | JSON merge patch (RFC 7386). `null` removes a key. |
| `onlyIfMissing <bool>` | no | Only set signals that do not already exist |

The value must be a valid JavaScript object literal or JSON. `null` removes the
signal.

## Non-SSE responses

Datastar also accepts ordinary HTTP responses and decides what to do from the
content type. This is often simpler than opening a stream.

### `text/html`

Patches elements. Optional headers:

| Header | Values | Default |
|---|---|---|
| `datastar-selector` | CSS selector | top-level element id |
| `datastar-mode` | `outer`, `inner`, `remove`, `replace`, `prepend`, `append`, `before`, `after` | `outer` |
| `datastar-use-view-transition` | `true` / `false` | `false` |
| `datastar-view-transition-selector` | CSS selector | document |

```clojure
{:status 200
 :headers {"Content-Type" "text/html"
           "datastar-selector" "#status"}
 :body "<div id=\"status\">Saved</div>"}
```

### `application/json`

Patches signals. Optional header `datastar-only-if-missing: true`.

```clojure
{:status 200
 :headers {"Content-Type" "application/json"}
 :body "{\"saved\":true}"}
```

### `text/javascript`

Executes the body. Optional header `datastar-script-attributes`, a JSON-encoded
string of attributes for the injected script element.

```clojure
{:status 200
 :headers {"Content-Type" "text/javascript"
           "datastar-script-attributes" "{\"type\":\"module\"}"}
 :body "console.log('ready')"}
```

### `204 No Content`

No body and no client-side action.

## Choosing SSE vs a plain response

- One fragment, one signal update, or one script: return a plain response. No
  stream lifecycle, no generator, no cleanup.
- Several patches in sequence, progress updates, or a connection that stays open
  (chat, dashboards, notifications): use SSE and `->sse-response`.

The SDK only helps with the SSE case. Everything else is a normal Ring map.

## Debugging checklist

1. Is `Content-Type` exactly what you think? A JSON body labelled `text/html`
   will be patched, not parsed as signals.
2. Is there a blank line after each event? Without it the browser buffers.
3. Does the patched top-level element have an `id`? Without one, morphing cannot
   match it.
4. Is the stream closed? A handler that returns without closing leaves the
   connection open until the client disconnects.
5. Are you behind a proxy that buffers? Disable response buffering for
   `text/event-stream`.

# Actions and expressions

Datastar evaluates attribute values as **JavaScript** in the browser. There is
no Clojure evaluation on the client.

## Expression scope

| Name | Meaning |
|---|---|
| `$signal` | Read/write a signal |
| `el` | The element that owns the attribute |
| `evt` | The event, inside `data-on:*` handlers |
| `patch` | The patch object, inside `data-on-signal-patch` |

Multiple statements are separated by semicolons. A newline alone does **not**
end a statement:

```js
$count++; $message = 'clicked'
```

If an expression contains nested constructs that confuse the splitter, start it
with `return`:

```js
return $items.map(i => i.name).join(', ')
```

Normal JavaScript works: ternaries, `&&`, `||`, optional chaining, template
literals, array methods.

## Local actions

### `@peek(callable)`

Reads signals without subscribing the current expression to them.

```js
@peek(() => $count)
```

Use it inside `data-effect` or `data-computed` when you need a value but do not
want a dependency.

### `@setAll(value, options)`

Sets many signals at once.

```js
@setAll(false, {include: /^selected/})
@setAll('', {include: /^form/, exclude: /^form\.id$/})
```

`include` and `exclude` are regular expressions. `exclude` is optional.

### `@toggleAll(options)`

Toggles boolean signals that match the filters.

```js
@toggleAll({include: /^expanded/})
```

## Backend actions

```js
@get('/search')
@post('/signup')
@put('/items/1')
@patch('/items/1')
@delete('/items/1')
@query('/search')          // HTTP QUERY; signals travel in the body
```

All of them accept an options object as the second argument.

```js
@post('/signup', {contentType: 'form', headers: {'X-CSRF': '...'}})
```

### Options

| Option | Default | Meaning |
|---|---|---|
| `contentType` | `'json'` | `'json'` sends signals as JSON; `'form'` sends form data |
| `filterSignals` | include all, exclude `_`-prefixed | Which signals to send |
| `selector` | closest form | Form selector when using `contentType: 'form'` |
| `headers` | `{}` | Extra request headers |
| `openWhenHidden` | `false` for GET, `true` otherwise | Keep the request alive when the tab is hidden |
| `payload` | none | Extra data merged into the request body |
| `retry` | `'auto'` | Retry policy |
| `retryInterval` | `1000` | Initial delay in ms |
| `retryScaler` | `2` | Exponential backoff multiplier |
| `retryMaxWait` | `30000` | Maximum delay in ms |
| `retryMaxCount` | `10` | Maximum attempts |
| `requestCancellation` | `'auto'` | Cancellation policy |

The default `filterSignals` is `{include: /.*/, exclude: /(^|\.)_/}`: it drops
top-level and nested signals whose name starts with `_`.

### Retry policies

- `'auto'` — retry network errors only. This is the default.
- `'error'` — also retry 4xx and 5xx responses.
- `'always'` — retry every non-204 response except redirects.
- `'never'` — never retry.

### Request cancellation

- `'auto'` — cancel an in-flight request with the same method and URL when a
  new one starts.
- `'cleanup'` — cancel when the element is removed from the DOM.
- `'disabled'` — never cancel automatically.
- An `AbortController` instance — caller-controlled.

The key is the HTTP method plus URL, so two different URLs do not cancel each
other.

### Signals in requests

Every action sends the current signals, minus keys beginning with `_`.

- GET and DELETE put a JSON object in the `datastar` query parameter.
- POST, PUT, PATCH, and QUERY put a JSON body on the request.
- The request carries `Datastar-Request: true`.

For `contentType: 'form'`, Datastar sends the form's own fields and does **not**
send signals. File inputs travel inside the form; base64 file signals are a
JSON-mode feature.

## Response handling

Datastar chooses what to do from the response `Content-Type`.

| Response type | Behaviour | Optional headers |
|---|---|---|
| `text/event-stream` | Parse Datastar SSE events | — |
| `text/html` | Patch elements | `datastar-selector`, `datastar-mode`, `datastar-use-view-transition`, `datastar-view-transition-selector` |
| `application/json` | Patch signals | `datastar-only-if-missing` |
| `text/javascript` | Execute the body as a script | `datastar-script-attributes` |
| `204` | Do nothing | — |

`datastar-mode` defaults to `outer` (morph). Valid values: `outer`, `inner`,
`remove`, `replace`, `prepend`, `append`, `before`, `after`.

`datastar-script-attributes` is a JSON-encoded string, for example
`{"type":"module"}`.

## Fetch lifecycle events

Datastar dispatches a `datastar-fetch` event on `document` with
`detail.type` set to one of:

- `started`
- `finished`
- `error`
- `retrying`
- `retries-failed`

`detail` also contains `el` (the initiating element) and `argsRaw` (the action
arguments). Listen from markup with `__document`:

```clojure
[:div {:data-on:datastar-fetch__document
       "if (evt.detail.type === 'error') console.log('request failed')"}]
```

Use `data-indicator` for the common "is this fetch running?" case instead of
listening manually.

## Security

- Signals are client-controlled. Validate and authorise on the server exactly as
  you would for any HTTP request.
- Never interpolate user input into `console-log!`, `console-error!`, or
  `redirect!`; they build JavaScript string literals verbatim.
- `@get`/`@post` URLs and option strings built by `d*/sse-*` are not escaped.
  Do not build them from untrusted values.
- HTML patched into the DOM is trusted by definition. Escape user data before
  rendering it (Hiccup does this by default).

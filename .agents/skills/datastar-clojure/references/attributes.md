# Free Datastar attributes

All attributes below ship in the free `datastar.js` bundle. Attribute names are
HTML, so they are case-insensitive. Datastar converts hyphenated key suffixes to
camelCase for attributes that define signals (`data-signals`, `data-bind`,
`data-computed`, `data-ref`, `data-indicator`) and leaves other suffixes as
kebab-case unless a `__case` modifier says otherwise.

Attribute values are **JavaScript expressions**, evaluated in the browser. Quote
string literals inside the expression: `:data-signals:name="'Ada'"`, not
`:data-signals:name="Ada"` (that looks up a variable).

## State

### `data-signals`

Declares signals. Key syntax or an object.

```clojure
[:div {:data-signals "{count: 0, user: {name: ''}}"}]
[:div {:data-signals:count "0"}]                 ; $count
[:div {:data-signals:user-name "'Ada'"}]         ; $userName
[:div {:data-signals:user.name "'Ada'"}]         ; $user.name
```

- Values are expressions; `0` is a number, `'Ada'` is a string.
- `null` or `undefined` removes a signal.
- Signals whose names start with `_` are not sent to the backend.
- `__` is forbidden inside signal names.
- Later declarations override earlier ones during the same DOM walk.
- Modifiers: `__case.camel|kebab|snake|pascal`, `__ifmissing` (do not overwrite
  an existing value).

In Clojure, prefer JSON for structured state:

```clojure
:data-signals (charred/write-json-str {:count 0 :user {:name ""}})
```

### `data-bind`

Two-way binding to a signal. `data-bind:email` binds `$email`;
`data-bind="email"` is the value form.

```clojure
[:input {:type "email" :data-bind:email ""}]
[:input {:type "checkbox" :data-bind:accepted ""}]
[:textarea {:data-bind:bio ""}]
[:select {:data-bind:role ""} [:option {:value "admin"} "Admin"]]
```

Datastar preserves native form semantics: checkboxes bind booleans, number
inputs bind numbers, selects bind their value. File inputs bind an array of
`{name, contents, mime}` objects with base64 contents.

Modifiers:

- `__case.camel|kebab|snake|pascal` — signal name casing. Default is camelCase.
- `__prop.PROP` — bind a different DOM property.
- `__event.event1.event2` — listen to custom events instead of the native ones.

### `data-computed`

Read-only derived signal. Recomputes when its dependencies change; must not have
side effects.

```clojure
[:div {:data-computed:full-name "$firstName + ' ' + $lastName"}]
[:div {:data-computed "{double: () => $count * 2}"}]
```

Modifiers: `__case.camel|kebab|snake|pascal`.

### `data-ref`

Stores a DOM element reference in a signal.

```clojure
[:canvas {:data-ref:chartEl ""}]
[:button {:data-on:click "$chartEl.focus()"} "Focus"]
```

Modifiers: `__case.camel|kebab|snake|pascal`.

## Rendering

### `data-text`

Sets `textContent` from an expression. Safe for user data because it does not
parse HTML.

```clojure
[:p {:data-text "$message"}]
```

### `data-show`

Toggles `display: none` based on an expression. The element stays in the DOM.

```clojure
[:div {:data-show "$open"} "..."]
```

### `data-class`

Adds or removes classes based on expressions. Key or object form.

```clojure
[:div {:data-class:active "$selected"}]
[:div {:data-class "{'font-bold': $important, 'opacity-50': $disabled}"}]
```

Modifiers: `__case.camel|kebab|snake|pascal` (default kebab-case).

### `data-attr`

Sets or removes attributes from expressions. Key or object form.

```clojure
[:button {:data-attr:disabled "$loading"} "Save"]
[:a {:data-attr "{href: $url, title: $label}"} "Link"]
```

A falsy value removes the attribute.

### `data-style`

Sets inline styles from expressions. Falsy or empty values restore the original
inline style or remove the property.

```clojure
[:div {:data-style:color "$color"}]
[:div {:data-style "{backgroundColor: $bg, opacity: $dim ? 0.5 : 1}"}]
```

### `data-json-signals`

Renders the current signals as JSON. Useful for debugging and for handing state
to a script.

```clojure
[:pre {:data-json-signals ""}]
[:pre {:data-json-signals "{include: /^user/, exclude: /password/}"}]
[:pre {:data-json-signals__terse ""}]
```

`include` and `exclude` are regular expressions. `__terse` removes whitespace.

## Side effects

### `data-effect`

Runs on load and whenever any signal it references changes. Use it for side
effects, not for deriving values (use `data-computed`).

```clojure
[:div {:data-effect "document.title = $title"}]
```

### `data-init`

Runs when the element is loaded, patched into the DOM, or when one of its
attributes changes.

```clojure
[:div {:data-init "@get('/initial')"}]
[:div {:data-init__delay.500ms "initChart()"}]
```

Modifiers: `__delay.Nms` / `__delay.Ns`, `__viewtransition`.

### `data-indicator`

Creates a boolean signal that is true while a fetch started by this element is
in flight.

```clojure
[:button {:data-indicator:loading ""
          :data-on:click "@post('/save')"}
 "Save"]
[:span {:data-show "$loading"} "Saving..."]
```

Modifiers: `__case.camel|kebab|snake|pascal`.

The indicator must be on the same element as the action that starts the fetch,
and it must be applied before that action. Keep the attribute map small so
Hiccup preserves insertion order, with `data-indicator` first.

## Events

### `data-on`

Attaches an event listener. The event object is available as `evt`.

```clojure
[:button {:data-on:click "$count++"} "+"]
[:form {:data-on:submit "@post('/signup')"} ...]
[:input {:data-on:keydown "if (evt.key === 'Enter') @get('/search')"}]
```

Submitting a form through `data-on:submit` prevents the default navigation
automatically. Use `evt.preventDefault()` only for other events.

Modifiers:

- `__once`, `__passive`, `__capture`
- `__case.camel|kebab|snake|pascal` — needed for camelCase custom event names
- `__delay.Nms` / `__delay.Ns`
- `__debounce.Nms` / `__debounce.Ns`, optional `.leading` or `.notrailing`
- `__throttle.Nms` / `__throttle.Ns`, optional `.noleading` or `.trailing`
- `__viewtransition`
- `__window`, `__document` — listen on window/document
- `__outside` — fire for events outside the element
- `__prevent`, `__stop` — call `preventDefault()` / `stopPropagation()`

Combine them by chaining: `:data-on:input__debounce.300ms`.

### `data-on-intersect`

Fires when the element enters or leaves the viewport.

```clojure
[:div {:data-on-intersect "@get('/more')"} "..."]
[:div {:data-on-intersect__once "@get('/track')"} "..."]
```

Modifiers: `__once`, `__exit`, `__half`, `__full`, `__threshold.N` (0–1),
`__delay`, `__debounce`, `__throttle`, `__viewtransition`.

### `data-on-interval`

Runs on a timer. Default interval is 1 second.

```clojure
[:div {:data-on-interval "@get('/status')"}]
[:div {:data-on-interval__duration.5s "@get('/status')"}]
```

Modifiers: `__duration.Nms` / `__duration.Ns`, optional `.leading`,
`__viewtransition`.

### `data-on-signal-patch`

Runs when signals are patched. The patch object is available as `patch`.

```clojure
[:div {:data-on-signal-patch "console.log(patch)"}]
```

Modifiers: `__delay`, `__debounce`, `__throttle`.

### `data-on-signal-patch-filter`

Limits which patches trigger `data-on-signal-patch`.

```clojure
[:div {:data-on-signal-patch-filter "{include: /^user/}"}]
```

## Morphing

### `data-ignore`

Stops Datastar from processing the element and its descendants. `__self` ignores
only the element, leaving descendants processed.

```clojure
[:div {:data-ignore true} "...third-party widget..."]
[:div {:data-ignore__self true} "..."]
```

Use it to isolate a React/Alpine/third-party subtree from Datastar.

### `data-ignore-morph`

Preserves the element and its subtree during morphing. Datastar morphs around
it. Useful for charts, editors, and iframes.

```clojure
[:div {:data-ignore-morph true} [:canvas {:id "chart"}]]
```

### `data-preserve-attr`

Space-separated attributes to preserve when morphing (for example `open` on a
`<details>` element, or classes added by another script).

```clojure
[:details {:data-preserve-attr "open"} ...]
```

## Evaluation order

Datastar walks the DOM depth-first and applies attributes in source order. After
a patch it re-evaluates only attributes that changed. Two consequences:

- Declare dependencies before consumers: `data-indicator` before the fetch that
  uses it, `data-signals` before `data-computed`.
- Later signal declarations override earlier ones, so put broad defaults first
  and specific overrides later.

## Out of scope

Datastar Pro attributes are not documented here; the repository README lists
them.

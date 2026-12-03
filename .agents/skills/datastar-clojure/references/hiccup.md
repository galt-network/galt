# Hiccup integration

Hiccup is a server-side HTML renderer. Datastar needs an HTML **string** to
patch, so the bridge is always: render Hiccup to a string, pass it to
`d*/patch-elements!` or return it in a Ring response.

The SDK has no Hiccup dependency and no Hiccup helpers. Pick whichever renderer
your project already uses.

## Libraries

| Library | Render call | Result |
|---|---|---|
| `hiccup` 1.x (`hiccup/hiccup`) | `(hiccup.core/html hiccup)` | `String` |
| `hiccup2` (`hiccup/hiccup` 2.x) | `(str (hiccup2.core/html hiccup))` | Hiccup2 object, then `String` |
| Chassis (`dev.onionpancakes/chassis`) | `(chassis.core/html (chassis.compiler/compile hiccup))` | `String` |

```clojure
;; deps.edn
hiccup/hiccup                  {:mvn/version "2.0.0-RC3"} ; hiccup2.core
;; or
hiccup/hiccup                  {:mvn/version "1.0.5"}     ; hiccup.core
dev.onionpancakes/chassis      {:mvn/version "1.0.365"}   ; Chassis
```

```clojure
(ns app.page
  (:require [hiccup2.core :as h]))

(defn render [hiccup]
  (str (h/html hiccup)))
```

Chassis compiles the Hiccup form first, which is useful for hot paths:

```clojure
(ns app.page
  (:require [dev.onionpancakes.chassis.core :as h]
            [dev.onionpancakes.chassis.compiler :as hc]))

(defn render [hiccup]
  (h/html (hc/compile hiccup)))
```

## Attribute translation

Datastar attributes are ordinary HTML attributes. Keyword syntax maps directly:

| Clojure keyword | Rendered HTML |
|---|---|
| `:data-on:click` | `data-on:click` |
| `:data-on:click__debounce.300ms` | `data-on:click__debounce.300ms` |
| `:data-bind:email` | `data-bind:email` |
| `:data-signals:count` | `data-signals:count` |
| `:data-signals:user-name` | `data-signals:user-name` |
| `:data-class:active` | `data-class:active` |
| `:data-attr:disabled` | `data-attr:disabled` |
| `:data-show` | `data-show` |

Values are strings (or expressions rendered as strings):

```clojure
[:button {:data-on:click "$count++"
          :data-show "$count > 0"
          :data-class:active "$count > 3"}
 "Increment"]
```

Hiccup escapes quotes in attribute values, so `@get('/hello')` appears in the
HTML source as `@get(&#39;/hello&#39;)`. The browser decodes it before Datastar
reads the attribute, so this is correct and expected.

Key-only attributes (`data-bind:email`, `data-indicator:loading`) need an
explicit empty string: `{:data-bind:email ""}`. Hiccup renders `true` as
`data-bind:email="data-bind:email"`. Datastar ignores the value for key forms,
but `data-json-signals` parses it, so `""` is the safe form everywhere.

### Signal names and casing

HTML lowercases attribute names, so write signal keys in kebab-case and let
Datastar convert them, or add `__case.camel`:

```clojure
[:input {:data-bind:first-name ""}]          ; $firstName
[:input {:data-bind:first-name__case.snake ""}] ; $first_name
```

`data-signals:user-name` creates `$userName`; `data-signals:user.name` creates
`$user.name`.

### Structured values

Use JSON, not Clojure printing:

```clojure
(require '[charred.api :as charred])

[:div {:data-signals (charred/write-json-str {:count 0
                                              :user {:name ""}})}]
```

```clojure
;; WRONG: Clojure syntax is not JSON or JavaScript.
[:div {:data-signals (pr-str {:count 0})}]
```

`pr-str` emits `{:count 0}`, with a colon on the key and no quoted key. That is
not valid JSON and not valid JavaScript.

## Attribute order

Datastar walks the DOM depth-first and applies attributes in source order. Some
attributes depend on others:

- `data-indicator` must be on the same element as the fetch and applied before
  it starts.
- `data-signals` should come before `data-computed` that reads it.
- Later signal declarations override earlier ones.

Hiccup renders a map in sequence order. Clojure array-maps (up to 8 entries)
preserve insertion order; larger maps become hash maps with unspecified order.
For order-sensitive groups, keep the map small or split the element. Signal
declarations may sit on an ancestor, but `data-indicator` cannot.

```clojure
[:button {:data-indicator:loading ""
          :data-on:click "@post('/save')"} "Save"]
```

## Escaping and raw HTML

Hiccup escapes element text and attribute values by default. Keep it that way.

Raw HTML bypasses escaping and is only for trusted fragments:

- hiccup 1: `hiccup.util/raw-string`
- hiccup 2: `hiccup2.core/raw`

Never wrap user input in a raw string. If you need to inject a server-rendered
fragment into a larger page, render the fragment with Hiccup first and mark the
result trusted explicitly.

## SVG and MathML

Normal Hiccup handles inline SVG in an HTML document. When an SSE patch targets
an SVG subtree, tell Datastar the namespace:

```clojure
(d*/patch-elements! sse svg-fragment
  {d*/element-ns d*/ns-svg})
```

The same applies to MathML with `d*/ns-mathml`.

## React-based renderers

Reagent, Rum, and other React wrappers own their DOM subtree and reconcile it on
render. Datastar also mutates the DOM through morphing. Mixing them causes
flicker, lost state, and duplicated nodes.

Prefer server-rendered Hiccup (or Chassis) for anything Datastar patches. If you
must embed a React widget:

- mount it outside the Datastar-managed root, or
- mark its container `data-ignore` so Datastar does not process it, and
- mark it `data-ignore-morph` so patches do not replace it.

## Testing rendered markup

Because the output is a string, tests are ordinary string assertions:

```clojure
(require '[clojure.string :as str]
         '[clojure.test :refer [deftest is]])

(deftest button-wiring
  (let [html (app.page/render [:button {:data-on:click "@get('/hello')"} "Hi"])]
    (is (str/includes? html "data-on:click"))
    (is (str/includes? html "@get(&#39;/hello&#39;)"))))
```

For SSE handlers, combine this with the test adapter in
`references/clojure-sdk.md`.

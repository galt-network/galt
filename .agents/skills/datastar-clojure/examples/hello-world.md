# Hello world (http-kit + Hiccup)

A complete minimal app: one page, one SSE endpoint, one patch.

## `deps.edn`

```clojure
{:paths ["src"]
 :deps {org.clojure/clojure          {:mvn/version "1.12.0"}
        hiccup/hiccup                {:mvn/version "2.0.0-RC3"}
        dev.data-star.clojure/sdk    {:mvn/version "1.0.0-RC13"}
        dev.data-star.clojure/http-kit {:mvn/version "1.0.0-RC13"}}}
```

This is also available as a copy-paste project in `assets/starter/`.

## `src/app/page.clj`

```clojure
(ns app.page
  (:require [hiccup2.core :as h]))

(defn render [hiccup]
  (str (h/html hiccup)))

(defn index []
  (render
   [:html
    [:head
     [:meta {:charset "utf-8"}]
     [:title "Datastar + Clojure"]
     [:script {:type "module"
               :src "https://cdn.jsdelivr.net/gh/starfederation/datastar@v1.0.5/bundles/datastar.js"}]]
    [:body
     [:h1 "Datastar hello"]
     [:button {:data-on:click "@get('/hello')"} "Say hello"]
     [:p {:id "hello"}]]]))
```

## `src/app/handlers.clj`

```clojure
(ns app.handlers
  (:require [starfederation.datastar.clojure.api :as d*]
            [starfederation.datastar.clojure.adapter.http-kit :as hk]
            [app.page :as page]))

(defn index [_]
  (page/index))

(defn hello [request]
  (hk/->sse-response request
    {hk/on-open
     (fn [sse]
       (d*/with-open-sse sse
         (d*/patch-elements!
          sse
          (page/render [:p {:id "hello"} "Hello, world!"]))))}))
```

## `src/app/server.clj`

```clojure
(ns app.server
  (:require [org.httpkit.server :as http]
            [app.handlers :as handlers]))

(defn app [request]
  (case (:uri request)
    "/"      {:status 200
              :headers {"Content-Type" "text/html; charset=utf-8"}
              :body (handlers/index request)}
    "/hello" (handlers/hello request)
    {:status 404
     :headers {"Content-Type" "text/plain"}
     :body "Not found"}))

(defn -main [& _]
  (http/run-server app {:port 8080})
  (println "http://localhost:8080"))
```

Run:

```bash
clj -M -m app.server
```

Open `http://localhost:8080` and click the button. The paragraph is replaced
with `Hello, world!` without a page reload.

## Why it works

1. `data-on:click="@get('/hello')"` sends a GET with the current signals in the
   `datastar` query parameter.
2. `->sse-response` opens a `text/event-stream` and calls `on-open` with a
   generator.
3. `patch-elements!` sends a `datastar-patch-elements` event containing
   `<p id="hello">Hello, world!</p>`.
4. Datastar morphs the existing `#hello` element by id.
5. `with-open-sse` closes the stream after the patch.

## Gotchas

- The top-level patched element needs the same `id` as the existing element.
  Without it, morphing has nothing to match.
- `hiccup2.core/html` returns an object; `str` is required before passing it to
  `patch-elements!`.
- Do not call `close-sse!` and then keep sending; `patch-elements!` returns
  `false` once closed.
- If you swap adapters, the `->sse-response` shape is the same, but the
  http-kit2 adapter needs its start-responding middleware.

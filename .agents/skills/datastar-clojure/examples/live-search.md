# Live search (GET signals + debounce)

A search box that sends the query signal on every (debounced) keystroke and
replaces the result list. Shows GET signal transport and request cancellation.

## Page

```clojure
(ns app.page
  (:require [charred.api :as charred]
            [hiccup2.core :as h]))

(defn render [hiccup] (str (h/html hiccup)))

(defn search-page []
  (render
   [:html
    [:head
     [:script {:type "module"
               :src "https://cdn.jsdelivr.net/gh/starfederation/datastar@v1.0.5/bundles/datastar.js"}]]
    [:body
     [:h1 "Live search"]
     [:div {:data-signals (charred/write-json-str {:query ""})}
      [:input {:type "search"
               :placeholder "Search fruit..."
               :data-indicator:searching ""
               :data-bind:query ""
               :data-on:input__debounce.300ms "@get('/search')"}]
      [:span {:data-show "$searching"} "Searching..."]
      [:ul {:id "results"}]]]]))
```

`data-indicator:searching` comes first so the `searching` signal exists before
`data-on:input` runs. It must be on the input itself, the element that starts
the fetch.

## Handler

```clojure
(ns app.handlers
  (:require [charred.api :as charred]
            [clojure.string :as str]
            [starfederation.datastar.clojure.api :as d*]
            [starfederation.datastar.clojure.adapter.http-kit :as hk]
            [app.page :as page]))

(def items ["apple" "apricot" "banana" "blueberry" "cherry" "date" "fig" "grape"])

(defn read-signals [request]
  (charred/read-json (d*/get-signals request)))

(defn search [request]
  (let [query (get (read-signals request) "query")
        q (str/lower-case (str query))
        matches (if (str/blank? q)
                  items
                  (filter #(str/includes? (str/lower-case %) q) items))]
    (hk/->sse-response request
      {hk/on-open
       (fn [sse]
         (d*/with-open-sse sse
           (d*/patch-elements!
            sse
            (page/render
             [:ul {:id "results"}
              (for [item matches]
                [:li item])]))))})))
```

## Wiring

GET and DELETE requests put the signals in the `datastar` query parameter, so
the request must be parsed before the handler reads them:

```clojure
(ns app.server
  (:require [org.httpkit.server :as http]
            [ring.middleware.params :refer [wrap-params]]
            [app.handlers :as handlers]
            [app.page :as page]))

(defn routes [request]
  (case (:uri request)
    "/"       {:status 200
               :headers {"Content-Type" "text/html; charset=utf-8"}
               :body (page/search-page)}
    "/search" (handlers/search request)
    {:status 404 :headers {"Content-Type" "text/plain"} :body "Not found"}))

(def handler (wrap-params routes))

(defn -main [& _]
  (http/run-server handler {:port 8080})
  (println "http://localhost:8080"))
```

With reitit, the equivalent is the `:parameters` middleware from
`reitit.ring.middleware.parameters`.

## Why it works

1. `data-bind:query` keeps the input and the `query` signal in sync.
2. `__debounce.300ms` waits for 300 ms of quiet before sending.
3. `@get('/search')` serialises the signals into `?datastar={...}`.
4. `wrap-params` parses the query string; `get-signals` returns the JSON text.
5. The server patches the whole `<ul id="results">`, so old results disappear.
6. `requestCancellation` defaults to `auto`: a new GET to the same URL aborts
   the previous one.

## Gotchas

- Without `wrap-params`, `(:query-params request)` is nil and `get-signals`
  returns nil.
- `data-on:input` is the Datastar attribute; `:on-input` is not.
- Patch the container, not individual `<li>`s, or stale results accumulate.
- `str/blank?` handles the empty query; otherwise `includes?` matches
  everything.
- The debounce modifier needs a unit: `__debounce.300ms` or `__debounce.1s`.
- Search text is rendered by Hiccup, which escapes it. Never build the result
  HTML with `str` and user input.

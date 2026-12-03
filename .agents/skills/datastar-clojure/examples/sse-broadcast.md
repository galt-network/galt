# Server-sent broadcast (long-lived connections)

One long-lived SSE connection per browser, kept in an atom, and a second
endpoint that pushes a patch to every connected client. This is the pattern for
live scores, dashboards, chat and notifications.

## Page

```clojure
(ns app.page
  (:require [hiccup2.core :as h]))

(defn render [hiccup] (str (h/html hiccup)))

(defn score-page []
  (render
   [:html
    [:head
     [:script {:type "module"
               :src "https://cdn.jsdelivr.net/gh/starfederation/datastar@v1.0.5/bundles/datastar.js"}]]
    [:body
     [:h1 "Live score"]
     [:button {:data-on:click "@post('/score')"} "Score!"]
     [:p {:id "score"} "0"]
     [:div {:data-init "@get('/live')"}]]]))
```

`data-init` opens the stream once, when the element is initialised. Do not use
`data-on:load` on a `div`: the DOM `load` event only fires on loadable elements
such as `img`, `iframe` and `script`.

## Handlers

```clojure
(ns app.handlers
  (:require [charred.api :as charred]
            [starfederation.datastar.clojure.api :as d*]
            [starfederation.datastar.clojure.adapter.http-kit :as hk]
            [app.page :as page]))

(defonce !clients (atom #{}))
(defonce !score (atom 0))

(defn score-html []
  (page/render [:p {:id "score"} (str @!score)]))

(defn live [request]
  (hk/->sse-response request
    {hk/on-open
     (fn [sse]
       (swap! !clients conj sse)
       (d*/lock-sse! sse
         (d*/patch-elements! sse (score-html))))

     hk/on-close
     (fn [sse _status]
       (swap! !clients disj sse))

     ;; Optional: compress the event stream.
     hk/write-profile hk/gzip-profile}))

(defn broadcast! []
  (let [html (score-html)]
    (doseq [sse @!clients]
      (let [sent? (try
                    (d*/lock-sse! sse
                      (d*/patch-elements! sse html))
                    (catch Exception _ false))]
        (when-not sent?
          (swap! !clients disj sse))))))

(defn score [request]
  (let [points (get (charred/read-json (d*/get-signals request)) "points")]
    (swap! !score + (or points 1))
    (broadcast!)
    {:status 204}))
```

## Wiring

```clojure
(defn routes [request]
  (case (:uri request)
    "/"      {:status 200
              :headers {"Content-Type" "text/html; charset=utf-8"}
              :body (page/score-page)}
    "/live"  (handlers/live request)
    "/score" (handlers/score request)
    {:status 404 :headers {"Content-Type" "text/plain"} :body "Not found"}))
```

`/score` returns `204 No Content`: Datastar treats it as success and does
nothing else. The update reaches the browser through the open SSE stream, not
through the POST response.

## Why it works

- `->sse-response` keeps the connection open until the client disconnects or
  the server closes it. Unlike `with-open-sse`, `on-open` returns without
  closing.
- `on-close` fires on disconnect and removes the dead generator.
- `lock-sse!` serialises writes to one generator, so two threads cannot
  interleave events.
- `patch-elements!` returns `false` when the connection is already closed; the
  broadcast drops those clients instead of failing forever.

## Gotchas

- `!clients` is process-local. With several app instances, use a pub/sub bus
  (Redis, NATS, core.async fan-out behind one node) so every instance can
  broadcast to its own clients.
- Keep `on-open` short. It runs on a request thread; long blocking work delays
  the response. The SDK's long-lived example just registers and patches.
- Do not wrap a long-lived stream in `with-open-sse`; it would close
  immediately after the first patch.
- `gzip-profile` sets `Content-Encoding: gzip`; if a proxy also compresses,
  disable one of them.
- Proxies and load balancers may time out idle streams. Send a periodic no-op
  patch (for example a `data-on-interval` counter) or raise the idle timeout.
- Compressing every small patch can cost more CPU than it saves; measure before
  enabling `gzip-profile`.

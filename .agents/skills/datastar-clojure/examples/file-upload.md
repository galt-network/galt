# File upload (multipart form)

Files are too large for signals. Use a real multipart form: Datastar submits the
form with `contentType: 'form'`, and Ring's multipart middleware puts the file
in `:params`.

## Page

```clojure
(ns app.page
  (:require [hiccup2.core :as h]))

(defn render [hiccup] (str (h/html hiccup)))

(defn upload-page []
  (render
   [:html
    [:head
     [:script {:type "module"
               :src "https://cdn.jsdelivr.net/gh/starfederation/datastar@v1.0.5/bundles/datastar.js"}]]
    [:body
     [:h1 "Upload a file"]
     [:form {:enctype "multipart/form-data"
             :data-indicator:uploading ""
             :data-on:submit "@post('/upload', {contentType: 'form'})"}
      [:input {:type "file" :name "file" :required true}]
      [:button {:type "submit"
                :data-attr:disabled "$uploading"}
       "Upload"]
      [:span {:data-show "$uploading"} "Uploading..."]
      [:p {:id "status"}]]]]))
```

The `enctype` must be `multipart/form-data`. The button's `data-attr:disabled`
reads the indicator signal created on the form.

## Handler

```clojure
(ns app.handlers
  (:require [clojure.java.io :as io]
            [starfederation.datastar.clojure.api :as d*]
            [starfederation.datastar.clojure.adapter.http-kit :as hk]
            [app.page :as page]))

(defn upload [request]
  (let [{:keys [filename size tempfile]} (get-in request [:params "file"])
        dest (io/file "uploads" (str (random-uuid)))]
    (hk/->sse-response request
      {hk/on-open
       (fn [sse]
         (d*/with-open-sse sse
           (if (and tempfile (pos? (long size)))
             (do
               (io/make-parents dest)
               (io/copy tempfile dest)
               (d*/patch-elements!
                sse
                (page/render
                 [:p {:id "status"}
                  (str "Uploaded " filename " (" size " bytes)")])))
             (d*/patch-elements!
              sse
              (page/render [:p {:id "status"} "No file received."])))))})))
```

`(get-in request [:params "file"])` is a map with `:filename`, `:content-type`,
`:tempfile` and `:size`. The client filename is only for display: the stored
file gets a random name, so a `../` path cannot escape the upload directory.

## Wiring

```clojure
(ns app.server
  (:require [org.httpkit.server :as http]
            [ring.middleware.multipart-params :refer [wrap-multipart-params]]
            [app.handlers :as handlers]
            [app.page :as page]))

(defn routes [request]
  (case (:uri request)
    "/"       {:status 200
               :headers {"Content-Type" "text/html; charset=utf-8"}
               :body (page/upload-page)}
    "/upload" (handlers/upload request)
    {:status 404 :headers {"Content-Type" "text/plain"} :body "Not found"}))

(def handler
  (wrap-multipart-params routes {:max-file-size (* 5 1024 1024)}))

(defn -main [& _]
  (http/run-server handler {:port 8080})
  (println "http://localhost:8080"))
```

## Why it works

1. `contentType: 'form'` makes Datastar build a `FormData` from the form
   element, including the file input.
2. The browser sets `Content-Type: multipart/form-data; boundary=...`.
3. `wrap-multipart-params` parses the body and merges the parts into `:params`.
4. The handler copies the temp file and patches `#status` over SSE.

## Gotchas

- With `contentType: 'form'`, Datastar sends the **form fields**, not the
  signals. `d*/get-signals` returns the raw multipart body, not JSON. Read
  `:params` instead.
- `enctype` is required. Without it the request is urlencoded and the file is
  lost.
- Never store the client's `:filename` directly; sanitise it or generate a name.
- `wrap-multipart-params` defaults to a 1-hour temp-file expiry. Set
  `:max-file-size` (and a `:store` for large files) deliberately.
- `:tempfile` is deleted by Ring's cleanup thread; copy it before the response
  finishes if you need it later.
- For small files (icons, avatars) `data-bind:files` encodes the content as
  base64 into a signal: `{name, contents, mime}[]`. The client sends it as JSON.
  This is simpler but inflates memory and request size; do not use it for large
  uploads.

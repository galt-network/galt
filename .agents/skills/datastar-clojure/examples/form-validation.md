# Form validation without a reload

Signals hold the form state, `@post` sends it, the server validates and patches
both an error signal and a result element.

## Page

```clojure
(ns app.page
  (:require [charred.api :as charred]
            [hiccup2.core :as h]))

(defn render [hiccup] (str (h/html hiccup)))

(defn signup-page []
  (render
   [:html
    [:head
     [:script {:type "module"
               :src "https://cdn.jsdelivr.net/gh/starfederation/datastar@v1.0.5/bundles/datastar.js"}]]
    [:body
     [:h1 "Sign up"]
     [:form {:data-indicator:saving ""
             :data-signals (charred/write-json-str {:email ""
                                                    :error ""
                                                    :submitted false})
             :data-on:submit "@post('/signup')"}
      [:label {:for "email"} "Email"]
      [:input {:id "email"
               :type "email"
               :data-bind:email ""
               :required true}]
      [:button {:type "submit"
                :data-attr:disabled "$saving"}
       "Sign up"]
      [:span {:data-show "$saving"} "Saving..."]
      [:p {:data-show "$error != ''"
           :data-text "$error"
           :style "color: red"}]
      [:p {:id "result"}]]]]))
```

The indicator sits on the form because the form is the element that starts the
fetch. The button reads `$saving` to disable itself.

## Handler

```clojure
(ns app.handlers
  (:require [charred.api :as charred]
            [clojure.string :as str]
            [starfederation.datastar.clojure.api :as d*]
            [starfederation.datastar.clojure.adapter.http-kit :as hk]
            [app.page :as page]))

(defn read-signals [request]
  (charred/read-json (d*/get-signals request)))

(defn valid-email? [email]
  (boolean (re-matches #"(?i)[^@\s]+@[^@\s]+\.[^@\s]+" (str email))))

(defn signup [request]
  (let [email (get (read-signals request) "email")]
    (hk/->sse-response request
      {hk/on-open
       (fn [sse]
         (d*/with-open-sse sse
           (if (valid-email? email)
             (do
               (d*/patch-signals!
                sse
                (charred/write-json-str {:email ""
                                         :error ""
                                         :submitted true}))
               (d*/patch-elements!
                sse
                (page/render [:p {:id "result"} "Signed up!"])))
             (d*/patch-signals!
              sse
              (charred/write-json-str
               {:error "Enter a valid email address"})))))})))
```

## Route

```clojure
(defn app [request]
  (case (:uri request)
    "/"       {:status 200
               :headers {"Content-Type" "text/html; charset=utf-8"}
               :body (page/signup-page)}
    "/signup" (handlers/signup request)
    {:status 404 :body "Not found"}))
```

`@post` sends signals as a JSON body, so no query-param middleware is needed
here. `d*/get-signals` returns the body `InputStream` and `charred/read-json`
parses it.

## Gotchas

- `data-text` is safe for the error message; do not build HTML from user input.
- On success, patch the `email` signal to `""`; `data-bind` updates the input.
- The result element `#result` must already exist in the page or the patch has
  no target id to morph.
- If you validate with `data-on:submit`, Datastar prevents the default form
  submission automatically.
- Signals are client-controlled. The server must re-validate every field; the
  client-side `required` attribute is convenience only.
- Charred keeps JSON keys as strings: read `(get signals "email")`, not
  `{:keys [email]}`.
- Hiccup renders `true` for a key-only attribute as `attr="attr"`; use `""`.
- For CSRF, add a token to `headers` in the action options and check it
  server-side.

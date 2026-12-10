(ns galt.core.views.datastar-helpers
  (:require
    [charred.api :as charred]
    [clojure.string :as str]
    [camel-snake-kebab.core :as csk]))

(defrecord JsRegex [pattern])

(defn js-regex
  "Marks a string to be emitted as a JavaScript regex literal."
  [pattern]
  (->JsRegex pattern))

(defn- js-string
  "JSON-encodes a string for a JavaScript expression. The extra escapes keep the
  value inert in HTML attributes and safe when a browser evaluates an older
  JavaScript engine that treats U+2028 and U+2029 as line breaks."
  [value]
  (-> (charred/write-json-str value)
      (str/replace "'" "\\u0027")
      (str/replace "<" "\\u003c")
      (str/replace ">" "\\u003e")
      (str/replace "\u2028" "\\u2028")
      (str/replace "\u2029" "\\u2029")))

(defn js-literal
  "Recursively converts a clojure map into a JavaScript object string with camelCase keys.
  Strings are JSON-encoded; wrap a regex pattern with js-regex to emit a regex literal.

  Example:
    (js-literal {:filter-signals {:excludeThings (js-regex \"/files/\")}})
     ; => \"{\\\"filterSignals\\\": {\\\"excludeThings\\\": /files/}}\""
  [x]
  (cond
    (instance? JsRegex x) (:pattern x)

    (map? x)
    (str "{"
         (clojure.string/join ", "
           (for [[k v] x]
             (str (js-string (if (keyword? k) (csk/->camelCase (name k)) (str k)))
                  ": " (js-literal v))))
         "}")

    (sequential? x)
    (str "["
         (clojure.string/join ", " (map js-literal x))
         "]")

    (nil? x) "null"
    (number? x) (str x)
    (boolean? x) (if x "true" "false")
    (string? x) (js-string x)
    :else (pr-str x)))

(defn map->query-params
  "Converts a Clojure map into a URL query string."
  [m]
  (let [encoded-pairs (for [[k v] m]
                        (str (java.net.URLEncoder/encode (name k) "UTF-8")
                             "="
                             (java.net.URLEncoder/encode (str v) "UTF-8")))]
    (when (seq encoded-pairs)
      (str/join "&" encoded-pairs))))

(defn d*-backend-action
  "Returns a string with specified query method to given url with URL encoded query params

  Example:
    (d*-backend-action \"/my-endpoint\" :get {:hello 42 :bye 21})
      ; => @get('/my-endpoint?hello=42&bye=21')"
  ([url]
   (d*-backend-action url :get))
  ([url method]
   (d*-backend-action url method {}))
  ([url method params]
   (d*-backend-action url method params {}))
  ([url method params d*-params]
    (let [encoded-query-params (map->query-params params)
          d*-params-str (js-literal d*-params)]
      (str "@" (name method) "('" url "?" encoded-query-params "'," d*-params-str ");"))))

(comment
  (d*-backend-action "/end/of/the-world" :post {:windows 95 :name "unknown thing"})
  (js-literal {:filter-signals {:exclude-things (js-regex "/files/")}})
  (d*-backend-action "/geocoding/search-cities" :get {:id "el.value"} {:filter-signals {:exclude (js-regex "/files/")}}))

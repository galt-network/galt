(ns galt.core.adapters.url-helpers
  (:require
    [clojure.string :as str]
    [ring.util.codec :as codec]))

(defn add-query-params
  "Add query parameters to a URL. Params is a map of key-value pairs."
  [url params]
  (if (seq params)
    (str url (if (str/includes? url "?") "&" "?") (codec/form-encode params))
    url))

(defn safe-return-to
  "The path when it stays on this origin, else nil. Blocks protocol-relative URLs such as //evil.example."
  [target]
  (when (and (string? target)
             (re-matches #"/([^/\\\s].*)?" target)
             (not (re-find #"[\x00-\x1f\x7f]" target)))
    target))

(defn decode-url-encoded
  "Decodes a URI parameter string"
  [s]
  (when s (java.net.URLDecoder/decode s "UTF-8")))

(comment
  (add-query-params "/hello?wut=is" {:return-to "/home"})
  (codec/form-decode "type=galt-membership-payment&return-to=%252Fusers%252Fme")
  (codec/form-decode (codec/form-encode "/hello/world")))

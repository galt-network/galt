(ns galt.core.infrastructure.bitcoin.lnurl
  (:require
    [galt.core.infrastructure.bitcoin.encoding :as encoding]
    [galt.core.adapters.url-helpers :refer [add-query-params]])
  (:import
    [java.security SecureRandom]))

(defn random-hex
  "32 cryptographically random bytes, hex encoded."
  []
  (let [bytes (byte-array 32)]
    (.nextBytes (SecureRandom.) bytes)
    (encoding/hex-encode bytes)))

(defn generate-lnurl
  "Bech32 `lnurl` for `path` of `base-url`. Generates the challenge k1 unless `query-params` brings one."
  [base-url path query-params]
  (let [k1-hex (or (:k1 query-params) (random-hex))
        callback-url (add-query-params (str base-url path) (merge {:tag "login" :k1 k1-hex} query-params))]
    {:lnurl (encoding/encode-bech32 "lnurl" callback-url) :url callback-url :k1-hex k1-hex}))

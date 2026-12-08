(ns galt.auth.domain.nostr-event
  (:require [charred.api :as json]
            [clojure.string :as str]
            [galt.auth.domain.schnorr :as schnorr]
            [galt.core.infrastructure.bitcoin.encoding :as encoding])
  (:import [java.nio.charset StandardCharsets]
           [java.security MessageDigest]))

(def authentication-kind 22242)
(def max-event-age-seconds 300)

(defn- hex-bytes
  [hex]
  (when (and (string? hex) (re-matches #"[0-9a-fA-F]*" hex) (even? (count hex)))
    (encoding/hex-decode hex)))

(defn event-id
  "NIP-01 id: sha256 of the serialized event."
  [{:keys [pubkey created_at kind tags content]}]
  (let [serialized (json/write-json-str [0 pubkey created_at kind tags content]
                                        :escape-slash false :escape-unicode false :escape-js-separators false)
        digest (.digest (MessageDigest/getInstance "SHA-256")
                        (.getBytes ^String serialized StandardCharsets/UTF_8))]
    (encoding/hex-encode digest)))

(defn verified-pubkey
  "The lower-cased pubkey when `event` is a fresh, correctly signed NIP-42 event whose content is the
  challenge, else nil."
  [{:keys [pubkey sig created_at kind tags content] :as event} challenge now-ms]
  (try
    (when (and (string? pubkey) (string? sig) (string? challenge) (string? (:id event))
               (integer? created_at)
               (vector? tags)
               (= authentication-kind kind)
               (= content challenge)
               (< (Math/abs (- created_at (quot now-ms 1000))) max-event-age-seconds)
               (= (str/lower-case (:id event)) (event-id event))
               (boolean (schnorr/verify (hex-bytes pubkey) (hex-bytes (:id event)) (hex-bytes sig))))
      (str/lower-case pubkey))
    (catch RuntimeException _ nil)))

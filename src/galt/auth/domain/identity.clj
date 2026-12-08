(ns galt.auth.domain.identity
  (:require [clojure.string :as str]))

(def key-methods
  "The two ways a User proves control of a key."
  #{:lightning :nostr})

(defn valid-key?
  [method pub-key]
  (boolean
   (when (string? pub-key)
     (re-matches (case method
                   :lightning #"0[23][0-9a-fA-F]{64}"
                   :nostr #"[0-9a-fA-F]{64}"
                   #"a^")
                 pub-key))))

(defn normalize-key
  [pub-key]
  (str/lower-case pub-key))

(defn key-label
  "Shortened key for display, e.g. 038f4a9...c91e2b."
  [pub-key]
  (str (subs pub-key 0 6) "..." (subs pub-key (- (count pub-key) 6))))

(defrecord Identity [user-id method pub-key created-at last-used-at])

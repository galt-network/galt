(ns galt.learn.domain.slug
  (:require [clojure.string :as str]))

(def ^:private max-length 80)

(def reserved-slugs #{"admin"})

(defn slug-from-title
  [title]
  (let [words (take 4 (str/split (str/lower-case (str title)) #"\s+"))]
    (-> (str/join "-" words)
        (str/replace #"[^a-z0-9-]" "-")
        (str/replace #"-+" "-")
        (str/replace #"^-+|-+$" ""))))

(defn valid-slug?
  [slug]
  (and (string? slug)
       (<= 1 (count slug) max-length)
       (re-matches #"[a-z0-9]+(-[a-z0-9]+)*" slug)
       (not (reserved-slugs slug))))

(defn conflict
  [other id]
  (when (and other (not= (:id other) id))
    other))

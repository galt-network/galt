(ns galt.learn.domain.topics
  (:require [clojure.string :as str]))

(def max-topics 12)
(def max-topic-length 30)
(def max-matches 8)

(defn normalize-name
  [name]
  (some-> (str name) str/trim str/lower-case not-empty))

(defn normalize
  [names]
  (->> (cond
         (string? names) (str/split names #",")
         (coll? names) names
         :else [names])
       (keep normalize-name)
       distinct
       vec))

(ns galt.learn.domain.use-cases.list-topic-suggestions
  (:require [galt.learn.domain.topic-suggestion-repository :as repo]))

(def ^:private listed-fields [:id :title :description :author-name :created-at])

(defn- newest-first
  [suggestions]
  (sort-by (juxt :created-at :id)
           (fn [a b] (compare b a))
           suggestions))

(defn list-topic-suggestions-use-case
  [{:keys [topic-suggestion-repo]}]
  [:ok (->> (repo/list-topic-suggestions topic-suggestion-repo)
            newest-first
            (mapv #(select-keys % listed-fields)))
   nil])

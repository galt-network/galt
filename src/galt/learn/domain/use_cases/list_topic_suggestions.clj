(ns galt.learn.domain.use-cases.list-topic-suggestions
  (:require [galt.learn.domain.ordering :as ordering]
            [galt.learn.domain.topic-suggestion-repository :as repo]))

(def ^:private listed-fields [:id :title :description :author-name :created-at])

(defn list-topic-suggestions-use-case
  [{:keys [topic-suggestion-repo]}]
  [:ok (->> (repo/list-topic-suggestions topic-suggestion-repo)
            ordering/newest-first
            (mapv #(select-keys % listed-fields)))
   nil])

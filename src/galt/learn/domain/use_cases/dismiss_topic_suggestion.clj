(ns galt.learn.domain.use-cases.dismiss-topic-suggestion
  (:require [galt.learn.domain.topic-suggestion-repository :as repo]))

(defn dismiss-topic-suggestion-use-case
  [{:keys [topic-suggestion-repo]} id]
  [:ok (repo/dismiss-topic-suggestion topic-suggestion-repo id) nil])

(ns galt.learn.adapters.db-topic-repository
  (:require [clojure.string :as str]
            [galt.core.adapters.db-access :refer [query]]
            [galt.learn.domain.topic-repository :refer [TopicRepository]]
            [galt.learn.domain.topics :as topics]))

(defn- topic-name
  [row]
  (:name (update-keys row (comp keyword name))))

(defn search-topics-query
  [text chosen]
  (when-not (str/blank? text)
    (cond-> {:select [:name]
             :from [:learn_topics]
             :where [:> [:strpos :name text] 0]
             :order-by [[:name :asc]]
             :limit topics/max-matches}
      (seq chosen) (assoc :where [:and
                                  [:> [:strpos :name text] 0]
                                  [:not-in :name chosen]]))))

(defrecord DbTopicRepository [db-access]
  TopicRepository
  (search-topics [_ text chosen]
    (if-let [q (search-topics-query text chosen)]
      (mapv topic-name (query db-access q))
      []))
  (find-existing-topics [_ names]
    (if (seq names)
      (mapv topic-name (query db-access {:select [:name]
                                        :from [:learn_topics]
                                        :where [:in :name (vec names)]}))
      [])))

(defn new-db-topic-repository
  [db-access]
  (->DbTopicRepository db-access))

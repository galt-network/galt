(ns galt.learn.adapters.db-topic-repository
  (:require [clojure.string :as str]
            [galt.core.adapters.db-access :refer [query]]
            [galt.learn.domain.topic-repository :refer [TopicRepository]]))

(def ^:private max-matches 8)

(defn- topic-name
  [row]
  (:name (update-keys row (comp keyword name))))

(defn- chosen-names
  [chosen]
  (->> (cond
         (string? chosen) (str/split chosen #",")
         (coll? chosen) chosen
         :else [])
       (map #(-> % str str/trim str/lower-case))
       (remove str/blank?)
       distinct
       vec))

(defn search-topics-query
  [text chosen]
  (let [text (-> text str str/trim str/lower-case)
        chosen (chosen-names chosen)]
    (when-not (str/blank? text)
      (cond-> {:select [:name]
               :from [:learn_topics]
               :where [:> [:strpos :name text] 0]
               :order-by [[:name :asc]]
               :limit max-matches}
        (seq chosen) (assoc :where [:and
                                    [:> [:strpos :name text] 0]
                                    [:not-in :name chosen]])))))

(defrecord DbTopicRepository [db-access]
  TopicRepository
  (search-topics [_ text chosen]
    (if-let [q (search-topics-query text chosen)]
      (->> (query db-access q)
           (map topic-name)
           sort
           (take max-matches)
           vec)
      [])))

(defn new-db-topic-repository
  [db-access]
  (->DbTopicRepository db-access))

(ns galt.learn.adapters.db-topic-repository-test
  (:require [clojure.test :refer [deftest is testing]]
            [galt.core.adapters.db-access :as db]
            [galt.learn.adapters.db-topic-repository :as repo]
            [galt.learn.adapters.fake-db :as fake]
            [galt.learn.domain.topic-repository :as topic-repo]
            [galt.learn.domain.topics :as topics]))

(defn- seeded-db
  [names]
  (let [{:keys [db state]} (fake/new-db)]
    (doseq [name names] (fake/add-topic! state name))
    {:db db :state state}))

(deftest search-uses-normalised-text-and-chosen-names
  (let [{:keys [db]} (seeded-db ["money" "sound money" "praxeology" "austrian econ"])
        repository (repo/new-db-topic-repository db)]
    (is (= ["sound money"]
           (topic-repo/search-topics repository "money" ["money"])))
    (is (= ["austrian econ"]
           (topic-repo/search-topics repository "econ" [])))))

(deftest search-returns-matches-alphabetically
  (let [{:keys [db]} (seeded-db ["zebra economics" "economics" "austrian economics"])
        repository (repo/new-db-topic-repository db)]
    (is (= ["austrian economics" "economics" "zebra economics"]
           (topic-repo/search-topics repository "economics" [])))))

(deftest search-is-limited-by-the-shared-maximum
  (let [{:keys [db]} (seeded-db (map #(str "topic " %) (range 1 (+ topics/max-matches 5))))
        repository (repo/new-db-topic-repository db)
        matches (topic-repo/search-topics repository "topic" [])]
    (is (= topics/max-matches (count matches)))
    (is (= (sort matches) matches))))

(deftest search-reads-postgres-qualified-column-names
  (let [rows [{:learn_topics/name "money"} {:learn_topics/name "sound money"}]
        repository (repo/new-db-topic-repository
                     (reify db/DbAccess
                       (query [_ _] rows)
                       (query-one [_ _] (first rows))
                       (in-transaction [_ callback] (callback (fn [_] rows)))))]
    (is (= ["money" "sound money"]
           (topic-repo/search-topics repository "money" [])))))

(deftest blank-search-has-no-matches
  (let [{:keys [db]} (seeded-db ["money"])
        repository (repo/new-db-topic-repository db)]
    (is (= [] (topic-repo/search-topics repository "  " [])))
    (is (= [] (topic-repo/search-topics repository nil [])))))

(ns galt.learn.adapters.db-topic-repository-test
  (:require [clojure.test :refer [deftest is testing]]
            [galt.core.adapters.db-access :as db]
            [galt.learn.adapters.db-topic-repository :as repo]
            [galt.learn.adapters.fake-db :as fake]
            [galt.learn.domain.topic-repository :as topic-repo]))

(defn- seeded-db
  [names]
  (let [{:keys [db state]} (fake/new-db)]
    (doseq [name names] (fake/add-topic! state name))
    {:db db :state state}))

(deftest search-ignores-case-for-the-typed-text-and-the-chosen-names
  (let [{:keys [db]} (seeded-db ["money" "sound money" "praxeology" "austrian econ"])
        repository (repo/new-db-topic-repository db)]
    (is (= ["sound money"]
           (topic-repo/search-topics repository "MONEY" ["Money"])))
    (is (= ["austrian econ"]
           (topic-repo/search-topics repository "EcOn" [])))))

(deftest search-returns-matches-alphabetically
  (let [{:keys [db]} (seeded-db ["zebra economics" "economics" "austrian economics"])
        repository (repo/new-db-topic-repository db)]
    (is (= ["austrian economics" "economics" "zebra economics"]
           (topic-repo/search-topics repository "economics" [])))))

(deftest search-limited-to-eight-matches
  (let [{:keys [db]} (seeded-db (map #(str "topic " %) (range 1 13)))
        repository (repo/new-db-topic-repository db)
        matches (topic-repo/search-topics repository "topic" [])]
    (is (= 8 (count matches)))
    (is (= (sort matches) matches))))

(deftest search-reads-postgres-qualified-column-names
  (let [rows [{:learn_topics/name "sound money"} {:learn_topics/name "money"}]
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

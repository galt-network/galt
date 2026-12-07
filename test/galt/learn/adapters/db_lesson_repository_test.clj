(ns galt.learn.adapters.db-lesson-repository-test
  (:require [clojure.test :refer [deftest is testing]]
            [galt.learn.adapters.db-lesson-repository :as repo]
            [galt.learn.adapters.fake-db :as fake]
            [galt.learn.domain.lesson-repository :as lesson-repo])
  (:import (java.time LocalDateTime)))

(defn- lesson
  [id topics]
  {:id id
   :title "Sound Money"
   :slug "sound-money"
   :summary "Summary"
   :topics topics
   :content "Body"
   :reward-obj 5})

(defn- published-lesson
  [id publish-at topics]
  (assoc (lesson id topics) :publish-at publish-at))

(defn- write-tables
  [state]
  (->> (fake/writes state)
       (map (comp first :insert-into second))
       (remove nil?)
       set))

(deftest add-lesson-saves-topics-and-links-in-one-transaction
  (let [{:keys [db state]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        id (random-uuid)]
    (is (= ["money" "praxeology"]
           (:topics (lesson-repo/add-lesson repository (lesson id ["praxeology" "money"])))))
    (is (every? #(= :inside (first %)) (fake/writes state)))
    (is (= #{:learn_lessons :learn_topics :learn_lesson_topics} (write-tables state)))
    (is (= ["money" "praxeology"] (:topics (lesson-repo/find-lesson-by-id repository id))))))

(deftest reads-return-topics-alphabetically
  (let [{:keys [db]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        id (random-uuid)]
    (lesson-repo/add-lesson repository (lesson id ["zulu" "alpha" "mike"]))
    (is (= ["alpha" "mike" "zulu"] (:topics (lesson-repo/find-lesson-by-id repository id))))
    (is (= ["alpha" "mike" "zulu"] (:topics (lesson-repo/find-lesson-by-slug repository "sound-money"))))
    (is (= ["alpha" "mike" "zulu"] (:topics (first (lesson-repo/list-lessons repository {})))))))

(deftest update-lesson-replaces-topics-in-one-transaction
  (let [{:keys [db state]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        id (random-uuid)]
    (lesson-repo/add-lesson repository (lesson id ["old" "topics"]))
    (swap! state assoc :writes [])
    (lesson-repo/update-lesson repository id {:topics ["beta" "alpha"]})
    (is (= ["alpha" "beta"] (:topics (lesson-repo/find-lesson-by-id repository id))))
    (is (every? #(= :inside (first %)) (fake/writes state)))
    (is (some #(= :learn_lesson_topics (first (:delete-from (second %)))) (fake/writes state)))))

(deftest updating-without-topics-keeps-the-links
  (let [{:keys [db]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        id (random-uuid)]
    (lesson-repo/add-lesson repository (lesson id ["kept"]))
    (lesson-repo/update-lesson repository id {:publish-at nil})
    (is (= ["kept"] (:topics (lesson-repo/find-lesson-by-id repository id))))))

(deftest slug-owner-reads-only-the-title
  (let [{:keys [db]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        id (random-uuid)]
    (lesson-repo/add-lesson repository (lesson id ["money"]))
    (is (= "Sound Money" (lesson-repo/find-lesson-title-by-slug repository "sound-money")))
    (is (nil? (lesson-repo/find-lesson-title-by-slug repository "missing")))))

(deftest list-lessons-published-before-includes-published-rows-oldest-first
  (let [{:keys [db]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        cut-off (LocalDateTime/of 2026 3 1 12 0)
        at-cut-off (random-uuid)
        just-before (random-uuid)
        draft (random-uuid)
        scheduled (random-uuid)]
    (lesson-repo/add-lesson repository (published-lesson at-cut-off cut-off ["sound"]))
    (lesson-repo/add-lesson repository (published-lesson just-before (.minusHours cut-off 1) ["money"]))
    (lesson-repo/add-lesson repository (published-lesson draft nil []))
    (lesson-repo/add-lesson repository (published-lesson scheduled (.plusHours cut-off 1) []))
    (let [published (lesson-repo/list-lessons repository {:published-before cut-off})]
      (is (= [just-before at-cut-off] (mapv :id published)))
      (is (= [["money"] ["sound"]] (mapv :topics published))))
    (let [all (lesson-repo/list-lessons repository {})]
      (is (= 4 (count all)))
      (is (every? #(contains? % :topics) all)))))

(deftest list-lessons-published-before-skips-paging
  (let [{:keys [db]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        cut-off (LocalDateTime/of 2026 3 1 12 0)]
    (dotimes [_ 7]
      (lesson-repo/add-lesson repository (published-lesson (random-uuid) (.minusDays cut-off 1) [])))
    (is (= 7 (count (lesson-repo/list-lessons repository {:published-before cut-off}))))
    (is (= 5 (count (lesson-repo/list-lessons repository {}))))))

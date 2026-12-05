(ns galt.learn.adapters.db-lesson-repository-test
  (:require [clojure.test :refer [deftest is testing]]
            [galt.learn.adapters.db-lesson-repository :as repo]
            [galt.learn.adapters.fake-db :as fake]
            [galt.learn.domain.lesson-repository :as lesson-repo]))

(defn- lesson
  [id topics]
  {:id id
   :title "Sound Money"
   :slug "sound-money"
   :summary "Summary"
   :topics topics
   :content "Body"
   :reward-obj 5})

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

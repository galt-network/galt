(ns galt.learn.adapters.db-learn-content-repository-test
  (:require [clojure.test :refer [deftest is]]
            [galt.learn.adapters.db-learn-content-repository :as content-repo]
            [galt.learn.adapters.fake-db :as fake]
            [galt.learn.domain.curriculum-repository :as cr]
            [galt.learn.domain.module-repository :as mr]))

(defn- content
  [title topics]
  {:title title
   :summary "Summary"
   :topics topics
   :content "Body"})

(defn- lesson-ids
  []
  [(random-uuid) (random-uuid)])

(defn- module-ids
  []
  [(random-uuid) (random-uuid)])

(defn- all-writes-inside?
  [state]
  (every? #(= :inside (first %)) (fake/writes state)))

(deftest module-saves-lesson-links-and-topics-in-one-transaction
  (let [{:keys [db state]} (fake/new-db)
        repository (content-repo/new-db-module-repository db)
        children (lesson-ids)
        saved (mr/add-module repository (content "Sound Architecture" ["zulu" "alpha"]) children)]
    (is (= ["alpha" "zulu"] (:topics saved)))
    (is (= (set children) (set (:lesson-ids saved))))
    (is (all-writes-inside? state))
    (is (= ["alpha" "zulu"] (:topics (mr/find-module-by-id repository (:id saved)))))
    (is (= (set children) (set (:lesson-ids (mr/find-module-by-id repository (:id saved))))))))

(deftest curriculum-saves-module-links-and-topics-in-one-transaction
  (let [{:keys [db state]} (fake/new-db)
        repository (content-repo/new-db-curriculum-repository db)
        children (module-ids)
        saved (cr/add-curriculum repository (content "Foundational" ["zulu" "alpha"]) children)]
    (is (= ["alpha" "zulu"] (:topics saved)))
    (is (= (set children) (set (:module-ids saved))))
    (is (all-writes-inside? state))
    (is (= ["alpha" "zulu"] (:topics (cr/find-curriculum-by-id repository (:id saved)))))
    (is (= (set children) (set (:module-ids (cr/find-curriculum-by-id repository (:id saved))))))))

(deftest reads-return-content-topics-alphabetically
  (let [{:keys [db]} (fake/new-db)
        modules (content-repo/new-db-module-repository db)
        curricula (content-repo/new-db-curriculum-repository db)
        module (mr/add-module modules (content "Module" ["zulu" "alpha" "mike"]) [])
        curriculum (cr/add-curriculum curricula (content "Curriculum" ["zulu" "alpha" "mike"]) [])]
    (is (= ["alpha" "mike" "zulu"] (:topics (mr/find-module-by-id modules (:id module)))))
    (is (= ["alpha" "mike" "zulu"] (:topics (first (mr/list-modules modules {})))))
    (is (= ["alpha" "mike" "zulu"] (:topics (cr/find-curriculum-by-id curricula (:id curriculum)))))
    (is (= ["alpha" "mike" "zulu"] (:topics (first (cr/list-curricula curricula {})))))))

(deftest updating-content-replaces-its-topics
  (let [{:keys [db state]} (fake/new-db)
        modules (content-repo/new-db-module-repository db)
        curricula (content-repo/new-db-curriculum-repository db)
        module (mr/add-module modules (content "Module" ["old"]) [])
        curriculum (cr/add-curriculum curricula (content "Curriculum" ["old"]) [])]
    (swap! state assoc :writes [])
    (mr/update-module modules (:id module) (content "Module" ["beta" "alpha"]) [])
    (cr/update-curriculum curricula (:id curriculum) (content "Curriculum" ["beta" "alpha"]) [])
    (is (= ["alpha" "beta"] (:topics (mr/find-module-by-id modules (:id module)))))
    (is (= ["alpha" "beta"] (:topics (cr/find-curriculum-by-id curricula (:id curriculum)))))
    (is (all-writes-inside? state))))

(deftest updating-content-without-topics-keeps-its-links
  (let [{:keys [db state]} (fake/new-db)
        modules (content-repo/new-db-module-repository db)
        curricula (content-repo/new-db-curriculum-repository db)
        module (mr/add-module modules (content "Module" ["kept"]) [])
        curriculum (cr/add-curriculum curricula (content "Curriculum" ["kept"]) [])]
    (swap! state assoc :writes [])
    (mr/update-module modules (:id module) {:publish-at nil} [])
    (cr/update-curriculum curricula (:id curriculum) {:publish-at nil} [])
    (is (= ["kept"] (:topics (mr/find-module-by-id modules (:id module)))))
    (is (= ["kept"] (:topics (cr/find-curriculum-by-id curricula (:id curriculum)))))
    (is (not-any? #(= :learn_topics (first (:insert-into (second %))))
                  (fake/writes state)))))

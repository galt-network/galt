(ns galt.learn.adapters.db-learn-content-repository-test
  (:require [clojure.test :refer [deftest is]]
            [galt.learn.adapters.db-learn-content-repository :as content-repo]
            [galt.learn.adapters.fake-db :as fake]
            [galt.learn.domain.curriculum-repository :as cr]
            [galt.learn.domain.module-repository :as mr])
  (:import (java.time LocalDateTime)))

(defn- content
  [title topics]
  {:title title
   :summary "Summary"
   :topics topics
   :content "Body"})

(defn- published-content
  [title publish-at topics]
  (assoc (content title topics) :publish-at publish-at))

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

(deftest list-modules-published-before-includes-published-rows-oldest-first
  (let [{:keys [db]} (fake/new-db)
        repository (content-repo/new-db-module-repository db)
        cut-off (LocalDateTime/of 2026 3 1 12 0)
        children [(random-uuid)]
        at-cut-off (:id (mr/add-module repository (published-content "At" cut-off ["sound"]) children))
        just-before (:id (mr/add-module repository (published-content "Before" (.minusHours cut-off 1) ["money"]) []))
        draft (:id (mr/add-module repository (published-content "Draft" nil []) []))
        scheduled (:id (mr/add-module repository (published-content "Scheduled" (.plusHours cut-off 1) []) []))]
    (let [published (mr/list-modules repository {:published-before cut-off})]
      (is (= [just-before at-cut-off] (mapv :id published)))
      (is (= [["money"] ["sound"]] (mapv :topics published)))
      (is (= 1 (count (:lessons (last published))))))
    (let [all (mr/list-modules repository {})]
      (is (= #{at-cut-off just-before draft scheduled} (set (map :id all))))
      (is (= [children] (mapv :lesson-ids (filter #(= at-cut-off (:id %)) all))))
      (is (every? #(contains? % :topics) all)))))

(deftest list-curricula-published-before-includes-published-rows-oldest-first
  (let [{:keys [db]} (fake/new-db)
        repository (content-repo/new-db-curriculum-repository db)
        cut-off (LocalDateTime/of 2026 3 1 12 0)
        children [(random-uuid)]
        at-cut-off (:id (cr/add-curriculum repository (published-content "At" cut-off ["sound"]) children))
        just-before (:id (cr/add-curriculum repository (published-content "Before" (.minusHours cut-off 1) ["money"]) []))
        draft (:id (cr/add-curriculum repository (published-content "Draft" nil []) []))
        scheduled (:id (cr/add-curriculum repository (published-content "Scheduled" (.plusHours cut-off 1) []) []))]
    (let [published (cr/list-curricula repository {:published-before cut-off})]
      (is (= [just-before at-cut-off] (mapv :id published)))
      (is (= [["money"] ["sound"]] (mapv :topics published)))
      (is (= 1 (count (:modules (last published))))))
    (let [all (cr/list-curricula repository {})]
      (is (= #{at-cut-off just-before draft scheduled} (set (map :id all))))
      (is (= [children] (mapv :module-ids (filter #(= at-cut-off (:id %)) all))))
      (is (every? #(contains? % :topics) all)))))

(deftest list-modules-published-before-skips-paging
  (let [{:keys [db]} (fake/new-db)
        repository (content-repo/new-db-module-repository db)
        cut-off (LocalDateTime/of 2026 3 1 12 0)]
    (dotimes [_ 101]
      (mr/add-module repository (published-content "Module" (.minusDays cut-off 1) []) []))
    (is (= 101 (count (mr/list-modules repository {:published-before cut-off}))))
    (is (= 100 (count (mr/list-modules repository {}))))))

(deftest list-curricula-published-before-skips-paging
  (let [{:keys [db]} (fake/new-db)
        repository (content-repo/new-db-curriculum-repository db)
        cut-off (LocalDateTime/of 2026 3 1 12 0)]
    (dotimes [_ 6]
      (cr/add-curriculum repository (published-content "Curriculum" (.minusDays cut-off 1) []) []))
    (is (= 6 (count (cr/list-curricula repository {:published-before cut-off}))))
    (is (= 5 (count (cr/list-curricula repository {}))))))

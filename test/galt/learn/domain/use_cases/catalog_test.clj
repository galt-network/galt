(ns galt.learn.domain.use-cases.catalog-test
  (:require [clojure.test :refer [deftest is]]
            [galt.learn.domain.use-cases.catalog :as catalog]))

(def lessons
  [{:id 1 :title "Sound money" :slug "sound-money" :topics ["bitcoin"]}
   {:id 2 :title "Praxeology" :slug "praxeology" :topics ["praxeology"]}
   {:id 3 :title "Margins" :slug "margins" :topics ["praxeology" "value-theory"]}])

(def modules
  [{:id 10 :title "Bitcoin basics" :topics ["bitcoin"] :lesson-ids [1 99]}
   {:id 11 :title "Thinking" :topics ["praxeology"] :lesson-ids [3 2]}])

(def curricula
  [{:id 20 :title "Austrian path" :topics ["praxeology"] :module-ids [11 10 77]}])

(def published (catalog/published lessons modules curricula))

(deftest parse-view-test
  (is (= :modules (catalog/parse-view "modules")))
  (is (= :curricula (catalog/parse-view "curricula")))
  (is (= :lessons (catalog/parse-view "nonsense")))
  (is (= :lessons (catalog/parse-view nil))))

(deftest published-nests-only-existing-children-test
  (let [{:keys [modules curricula]} published]
    (is (= [1 2 3] (mapv :ordinal (:lessons published))))
    (is (= [{:id 1 :title "Sound money" :slug "sound-money" :topics ["bitcoin"] :ordinal 1}]
           (:lessons (first modules))))
    (is (= [1 2] (mapv :ordinal (mapcat :modules curricula))))
    (is (= 3 (:lesson-count (first curricula))))))

(deftest catalog-counts-each-view-under-the-topic-test
  (let [{:keys [view topic tabs topics items]} (catalog/catalog published {:view "modules" :topic "Praxeology"})]
    (is (= [:modules "praxeology"] [view topic]))
    (is (= [2 1 1] (mapv :count tabs)))
    (is (= [false true false] (mapv :active? tabs)))
    (is (= ["bitcoin" "praxeology"] topics))
    (is (= [11] (mapv :id items)))))

(deftest topic-matching-nothing-in-the-view-is-ignored-test
  (let [{:keys [topic items]} (catalog/catalog published {:view "lessons" :topic "economics"})]
    (is (nil? topic))
    (is (= 3 (count items)))))

(deftest lesson-context-test
  (let [modules (:modules published)]
    (is (= {:module-title "Bitcoin basics" :module-ordinal 1 :lesson-ordinal 1 :next-lesson nil}
           (catalog/lesson-context (first lessons) modules)))
    (is (= {:module-title "Thinking" :module-ordinal 2 :lesson-ordinal 1
            :next-lesson {:title "Praxeology" :slug "praxeology"}}
           (catalog/lesson-context {:id 3} modules)))
    (is (nil? (catalog/lesson-context {:id 42} modules)))))

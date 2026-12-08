(ns galt.learn.domain.use-cases.recent-published-lessons-test
  (:require [clojure.test :refer [deftest is]]
            [galt.learn.domain.lesson-repository :as repo]
            [galt.learn.domain.use-cases.recent-published-lessons :as recent])
  (:import (java.time LocalDateTime)))

(def ^:private now
  (LocalDateTime/of 2026 12 8 12 0))

(defn- lesson
  [slug publish-at topics & {:keys [thumbnail-key]}]
  {:id (random-uuid)
   :title (str "Title " slug)
   :slug slug
   :summary (str "Summary " slug)
   :thumbnail-key thumbnail-key
   :topics topics
   :content "Body"
   :reward-obj 0
   :publish-at publish-at
   :created-at (or publish-at now)})

(defrecord FakeLessonRepository [rows]
  repo/LessonRepository
  (add-lesson [_ lesson] lesson)
  (find-lesson-by-id [_ _] nil)
  (find-lesson-by-slug [_ _] nil)
  (find-lesson-title-by-slug [_ _] nil)
  (update-lesson [_ _ _] nil)
  (delete-lesson [_ _] nil)
  (list-lessons [_ {:keys [published-before]}]
    (->> rows
         (filter #(and (:publish-at %)
                       (not (pos? (compare (:publish-at %) published-before)))))
         (sort-by (juxt :publish-at :created-at :id))))
  (count-lessons [_] (count rows)))

(defn- run
  [rows]
  (recent/recent-published-lessons-use-case
   {:lesson-repo (->FakeLessonRepository rows)
    :clock (constantly now)}))

(deftest returns-the-five-newest-published-lessons
  (let [published (mapv (fn [days-ago]
                          (lesson (str "lesson-" days-ago)
                                  (.minusDays now days-ago)
                                  ["bitcoin"]))
                        (range 1 8))
        rows (conj published
                   (lesson "draft" nil [])
                   (lesson "scheduled" (.plusDays now 1) []))
        [status lessons] (run rows)]
    (is (= :ok status))
    (is (= ["lesson-1" "lesson-2" "lesson-3" "lesson-4" "lesson-5"]
           (mapv :slug lessons)))
    (is (not-any? #{"draft" "scheduled"} (map :slug lessons)))))

(deftest returns-the-card-fields-and-topics
  (let [[_ [lesson]] (run [(lesson "sound-money" (.minusDays now 1)
                                   ["money" "austrian-economics"]
                                   :thumbnail-key "public/sound-money.png")])]
    (is (= #{:title :slug :summary :thumbnail-key :topics} (set (keys lesson))))
    (is (= "Title sound-money" (:title lesson)))
    (is (= "Summary sound-money" (:summary lesson)))
    (is (= "public/sound-money.png" (:thumbnail-key lesson)))
    (is (= ["money" "austrian-economics"] (:topics lesson)))))

(deftest empty-when-nothing-is-published
  (is (= [:ok []] (run [(lesson "draft" nil [])
                        (lesson "scheduled" (.plusDays now 1) [])]))))

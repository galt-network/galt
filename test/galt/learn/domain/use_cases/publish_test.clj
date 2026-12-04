(ns galt.learn.domain.use-cases.publish-test
  (:require [clojure.test :refer [deftest is]]
            [galt.learn.domain.use-cases.publish :as publish]
            [java-time.api :as jt]))

(def ^:private now (jt/local-date-time 2026 12 4 12 0))
(def ^:private future-at (jt/local-date-time 2026 12 5 9 0))
(def ^:private past-at (jt/local-date-time 2026 12 3 9 0))

(deftest state-test
  (is (= :draft (publish/state {:publish-at nil} now)))
  (is (= :scheduled (publish/state {:publish-at (jt/plus now (jt/hours 1))} now)))
  (is (= :published (publish/state {:publish-at (jt/minus now (jt/hours 1))} now))))

(deftest parse-timing-test
  (is (= [:ok nil nil] (publish/parse-timing {:publish-timing "draft"} now)))
  (is (= [:ok now nil] (publish/parse-timing {:publish-timing "immediate"} now)))
  (is (= [:ok future-at nil]
         (publish/parse-timing {:publish-timing "scheduled"
                                :publish-date "2026-12-05"
                                :publish-hour "09:00"} now)))
  (is (= [:error nil ["The publish date must be in the future."]]
         (publish/parse-timing {:publish-timing "scheduled"
                                :publish-date "2026-01-01"
                                :publish-hour "09:00"} now)))
  (is (= [:error nil ["Pick a publish date and hour."]]
         (publish/parse-timing {:publish-timing "scheduled"} now))))

(deftest publish-at-for-keeps-the-current-value-without-a-timing-field
  (is (= [:ok nil nil] (publish/publish-at-for {} nil now)))
  (is (= [:ok past-at nil] (publish/publish-at-for {} past-at now))))

(deftest publish-at-for-applies-a-submitted-timing
  (is (= [:ok nil nil] (publish/publish-at-for {:publish-timing "draft"} past-at now)))
  (is (= [:ok future-at nil]
         (publish/publish-at-for {:publish-timing "scheduled"
                                  :publish-date "2026-12-05"
                                  :publish-hour "09:00"} past-at now))))

(deftest publish-at-for-publishing-immediately-keeps-an-old-date
  (is (= [:ok past-at nil] (publish/publish-at-for {:publish-timing "immediate"} past-at now)))
  (is (= [:ok now nil] (publish/publish-at-for {:publish-timing "immediate"} future-at now)))
  (is (= [:ok now nil] (publish/publish-at-for {:publish-timing "immediate"} nil now))))

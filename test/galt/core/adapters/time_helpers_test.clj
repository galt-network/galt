(ns galt.core.adapters.time-helpers-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.core.adapters.time-helpers :as th]
   [java-time.api :as jt]))

(def ^:private now
  (jt/local-date-time 2026 12 12 12 0))

(defn- amount
  [n unit]
  (case unit
    :minutes (jt/minutes n)
    :hours (jt/hours n)
    :days (jt/days n)))

(defn- ago
  [n unit]
  (th/relative-time-short (jt/minus now (amount n unit)) now))

(defn- from-now
  [n unit]
  (th/relative-time-short (jt/plus now (amount n unit)) now))

(deftest short-relative-time-is-compact
  (testing "past instants"
    (is (= "now" (th/relative-time-short now now)))
    (is (= "5m ago" (ago 5 :minutes)))
    (is (= "3h ago" (ago 3 :hours)))
    (is (= "2d ago" (ago 2 :days)))
    (is (= "1w ago" (ago 8 :days)))
    (is (= "3w ago" (ago 22 :days)))
    (is (= "2mo ago" (ago 65 :days)))
    (is (= "1y ago" (ago 400 :days))))
  (testing "future instants"
    (is (= "in 2d" (from-now 2 :days)))))

(deftest short-relative-time-accepts-database-timestamp-types
  (testing "a zoned timestamp"
    (is (= "2d ago"
           (th/relative-time-short
            (jt/zoned-date-time 2026 12 10 12 0)
            (jt/zoned-date-time 2026 12 12 12 0)))))
  (testing "a java.util.Date"
    (is (= "2d ago"
           (th/relative-time-short
            (java.util.Date. (jt/to-millis-from-epoch
                              (jt/zoned-date-time 2026 12 10 12 0)))
            now))))
  (testing "missing instants render nothing"
    (is (nil? (th/relative-time-short nil now)))))

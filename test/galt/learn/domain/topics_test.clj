(ns galt.learn.domain.topics-test
  (:require [clojure.test :refer [deftest is testing]]
            [galt.learn.domain.topics :as topics]))

(deftest normalize-test
  (testing "topics are trimmed, lower-cased, deduped and blank entries dropped"
    (is (= ["sound money" "praxeology"]
           (topics/normalize " Sound Money , Praxeology,, sound money ")))
    (is (= [] (topics/normalize "  ")))
    (is (= [] (topics/normalize nil))))
  (testing "a collection of names is accepted without splitting a name on commas"
    (is (= ["sound money" "austrian econ, praxeology"]
           (topics/normalize [" Sound Money " "Austrian Econ, Praxeology" "" "SOUND MONEY"]))))
  (testing "the maximum number of longest topics is kept"
    (let [longest (apply str (repeat (dec topics/max-topic-length) "a"))]
      (is (= topics/max-topics
             (count (topics/normalize (map #(str % longest) (range topics/max-topics)))))))))

(deftest normalize-name-test
  (is (= "sound money" (topics/normalize-name " Sound Money ")))
  (is (nil? (topics/normalize-name "  ")))
  (is (nil? (topics/normalize-name nil))))

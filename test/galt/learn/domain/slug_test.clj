(ns galt.learn.domain.slug-test
  (:require [clojure.test :refer [deftest is testing]]
            [galt.learn.domain.slug :as slug]))

(deftest slug-from-title-test
  (testing "the first four words, lowercased and hyphenated"
    (is (= "the-subjective-theory-of"
           (slug/slug-from-title "The Subjective Theory of Value & Marginal Utility")))
    (is (= "proof-of-work"
           (slug/slug-from-title "Proof of Work & Absolute Scarcity")))
    (is (= "lesson" (slug/slug-from-title "Lesson")))))

(deftest valid-slug-test
  (testing "lowercase words joined by hyphens"
    (is (slug/valid-slug? "sound-money"))
    (is (slug/valid-slug? "a1"))
    (is (slug/valid-slug? (apply str (repeat 80 "a")))))
  (testing "rejects case, punctuation, edge hyphens, length and reserved values"
    (is (not (slug/valid-slug? "Sound-Money")))
    (is (not (slug/valid-slug? "sound_money")))
    (is (not (slug/valid-slug? "-sound")))
    (is (not (slug/valid-slug? "sound-")))
    (is (not (slug/valid-slug? "sound--money")))
    (is (not (slug/valid-slug? "")))
    (is (not (slug/valid-slug? nil)))
    (is (not (slug/valid-slug? (apply str (repeat 81 "a")))))
    (is (not (slug/valid-slug? "admin")))
    (is (slug/valid-slug? "admins"))))

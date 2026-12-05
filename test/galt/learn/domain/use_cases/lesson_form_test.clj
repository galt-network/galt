(ns galt.learn.domain.use-cases.lesson-form-test
  (:require
    [clojure.test :refer [deftest is testing]]
    [galt.learn.domain.use-cases.lesson-form :as form]))

(deftest slug-from-title-test
  (testing "the first four words, lowercased and hyphenated"
    (is (= "the-subjective-theory-of"
           (form/slug-from-title "The Subjective Theory of Value & Marginal Utility")))
    (is (= "proof-of-work"
           (form/slug-from-title "Proof of Work & Absolute Scarcity")))
    (is (= "lesson" (form/slug-from-title "Lesson")))))

(deftest normalize-topics-test
  (testing "topics are trimmed, lower-cased, deduped and blank entries dropped"
    (is (= ["sound money" "praxeology"]
           (form/normalize-topics " Sound Money , Praxeology,, sound money ")))
    (is (= [] (form/normalize-topics "  ")))
    (is (= [] (form/normalize-topics nil))))
  (testing "a collection of names is accepted without splitting a name on commas"
    (is (= ["sound money" "austrian econ, praxeology"]
           (form/normalize-topics [" Sound Money " "Austrian Econ, Praxeology" "" "SOUND MONEY"]))))
  (testing "twelve topics of thirty characters are kept"
    (is (= 12 (count (form/normalize-topics (map #(str % (apply str (repeat 29 "a"))) (range 12))))))))

(deftest parse-form-test
  (testing "a blank slug is generated from the title and reward is parsed"
    (is (= {:title "Sound Money" :slug "sound-money" :summary "" :topics ["one"]
            :content "" :reward-obj 5
            :thumbnail-key nil :video-url nil :video-key nil}
           (form/parse-form {:title "Sound Money" :slug " " :topics "One"
                             :summary "" :content "" :reward-obj "5"}))))
  (testing "an explicit slug is kept"
    (is (= "my-slug" (:slug (form/parse-form {:title "Something Else" :slug "my-slug"}))))))

(deftest validate-test
  (let [valid {:title "Title" :slug "title" :summary "" :topics [] :content "" :reward-obj 0}
        thirty (apply str (repeat 30 "a"))]
    (testing "a valid lesson has no errors"
      (is (empty? (form/validate valid {}))))
    (testing "twelve topics of thirty characters are accepted"
      (is (empty? (form/validate (assoc valid :topics (vec (repeat 12 thirty))) {}))))
    (testing "each rule reports its own message"
      (is (= 1 (count (form/validate (assoc valid :title "") {}))))
      (is (= 1 (count (form/validate (assoc valid :slug "Not A Slug") {}))))
      (is (= 1 (count (form/validate (assoc valid :summary (apply str (repeat 321 "a"))) {}))))
      (is (= 1 (count (form/validate (assoc valid :topics ["ok" (apply str (repeat 31 "a"))]) {}))))
      (is (= 1 (count (form/validate (assoc valid :topics (repeat 13 "t")) {}))))
      (is (= 1 (count (form/validate (assoc valid :content (apply str (repeat 200001 "a"))) {}))))
      (is (= 1 (count (form/validate (assoc valid :reward-obj -1) {}))))
      (is (= 1 (count (form/validate (assoc valid :reward-obj nil) {})))))
    (testing "a slug conflict names the other lesson"
      (is (some #(clojure.string/includes? % "Other Lesson")
                (form/validate valid {:slug-taken-by {:title "Other Lesson"}}))))))

(deftest video-url-length-test
  (is (= 1 (count (form/validate {:title "T" :slug "t" :summary "" :topics [] :content ""
                                  :reward-obj 0
                                  :video-url (apply str (repeat 2001 "a"))}
                                 {})))))

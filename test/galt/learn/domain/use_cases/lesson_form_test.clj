(ns galt.learn.domain.use-cases.lesson-form-test
  (:require
    [clojure.test :refer [deftest is testing]]
    [galt.learn.domain.slug :as slug]
    [galt.learn.domain.topics :as topics]
    [galt.learn.domain.use-cases.lesson-form :as form]))

(deftest slug-from-title-test
  (testing "the first four words, lowercased and hyphenated"
    (is (= "the-subjective-theory-of"
           (slug/slug-from-title "The Subjective Theory of Value & Marginal Utility")))
    (is (= "proof-of-work"
           (slug/slug-from-title "Proof of Work & Absolute Scarcity")))
    (is (= "lesson" (slug/slug-from-title "Lesson")))))

(deftest parse-form-test
  (testing "a blank slug is generated from the title and reward is parsed"
    (is (= {:title "Sound Money" :slug "sound-money" :summary "" :topics ["one"]
            :content "" :reward-obj 5 :is-free false
            :thumbnail-key nil :video-url nil :video-key nil}
           (form/parse-form {:title "Sound Money" :slug " " :topics "One"
                             :summary "" :content "" :reward-obj "5"}))))
  (testing "an explicit slug is kept"
    (is (= "my-slug" (:slug (form/parse-form {:title "Something Else" :slug "my-slug"})))))
  (testing "markdown images are present only when supplied"
    (is (not (contains? (form/parse-form {:title "T"}) :markdown-images)))
    (is (= {"assets/pic.png" "public/pic.png"}
           (:markdown-images (form/parse-form {:title "T"
                                               :markdown-images {"assets/pic.png" "public/pic.png"}}))))))

(deftest validate-test
  (let [valid {:title "Title" :slug "title" :summary "" :topics [] :content "" :reward-obj 0}
        longest (apply str (repeat topics/max-topic-length "a"))]
    (testing "a valid lesson has no errors"
      (is (empty? (form/validate valid {}))))
    (testing "the maximum number of longest topics is accepted"
      (is (empty? (form/validate (assoc valid :topics (vec (repeat topics/max-topics longest))) {}))))
    (testing "each rule reports its own message"
      (is (= 1 (count (form/validate (assoc valid :title "") {}))))
      (is (= 1 (count (form/validate (assoc valid :slug "Not A Slug") {}))))
      (is (= 1 (count (form/validate (assoc valid :summary (apply str (repeat 321 "a"))) {}))))
      (is (= 1 (count (form/validate (assoc valid :topics ["ok" (apply str (repeat (inc topics/max-topic-length) "a"))]) {}))))
      (is (= 1 (count (form/validate (assoc valid :topics (repeat (inc topics/max-topics) "t")) {}))))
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

(deftest reserved-slug-test
  (is (not (slug/valid-slug? "admin")))
  (is (slug/valid-slug? "admins"))
  (is (= ["Slug is reserved."]
         (form/validate {:title "Title" :slug "admin" :summary "" :topics [] :content "" :reward-obj 0} {}))))

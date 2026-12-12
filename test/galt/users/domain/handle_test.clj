(ns galt.users.domain.handle-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.users.domain.handle :as handle]))

(deftest a-handle-drops-spaces-and-hyphens-and-keeps-capitalisation
  (is (= "SpotlessSource" (handle/derive-handle "Spotless Source")))
  (is (= "BigHeartedBear" (handle/derive-handle "Big-Hearted Bear")))
  (is (= "BigHeartedBear" (handle/derive-handle " Big - Hearted  Bear ")))
  (is (= "Ada" (handle/derive-handle "Ada"))))

(deftest a-derived-handle-is-at-most-sixteen-characters
  (is (= "ExtraordinarilyV" (handle/derive-handle "Extraordinarily Verbose")))
  (is (= 16 (count (handle/derive-handle "Extraordinarily Verbose"))))
  (is (= "abcdefghijklmnop" (handle/derive-handle "abcdefghijklmnop")))
  (is (= "abcdefghijklmnop" (handle/derive-handle "abcdefghijklmnopqrst"))))

(deftest a-free-handle-is-used-unchanged
  (is (= "SpotlessSource"
         (handle/unique-handle "SpotlessSource" (constantly false)))))

(deftest collisions-use-the-lowest-numeric-suffix-starting-at-two
  (let [taken #{"spotlesssource"}]
    (is (= "SpotlessSource2"
           (handle/unique-handle "SpotlessSource" (comp taken str/lower-case)))))
  (let [taken #{"spotlesssource" "spotlesssource2"}]
    (is (= "SpotlessSource3"
           (handle/unique-handle "SpotlessSource" (comp taken str/lower-case)))))
  (let [taken #{"spotlesssource" "spotlesssource3"}]
    (is (= "SpotlessSource2"
           (handle/unique-handle "SpotlessSource" (comp taken str/lower-case)))
        "the lowest free suffix wins, not the next after the highest")))

(deftest numeric-suffixes-stay-within-sixteen-characters
  (testing "the base is trimmed to make room for the suffix"
    (is (= "Abcdefghijklmno2"
           (handle/unique-handle "Abcdefghijklmnop" (comp #{"abcdefghijklmnop"} str/lower-case))))
    (is (= "Extraordinarily2"
           (handle/unique-handle "ExtraordinarilyVerbose" (comp #{"extraordinarilyv"} str/lower-case)))))
  (testing "every suffix length keeps the handle at most sixteen characters"
    (doseq [n (range 2 13)]
      (let [base "Abcdefghijklmnop"
            taken (into #{} (map #(str/lower-case (handle/handle-with-suffix base %)))
                        (range 1 n))
            candidate (handle/unique-handle base (comp taken str/lower-case))]
        (is (= n (cond (= candidate base) 1
                       :else (->> (re-find #"(\d+)$" candidate) second parse-long)))
            (str "suffix " n))
        (is (<= 3 (count candidate) 16) candidate)
        (is (re-matches #"[A-Za-z][A-Za-z0-9_]{2,15}" candidate) candidate)))))

(ns galt.users.domain.profile-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.users.domain.profile :as profile]))

(deftest a-name-is-three-to-forty-two-trimmed-characters
  (testing "valid names"
    (doseq [name ["Ada" "  Ada  " "A B" "abcdefghijklmnopqrstuvwxyz"
                  (apply str (repeat 42 "a"))]]
      (is (profile/valid-name? name) (pr-str name)))
    (is (profile/valid-name? "  abc  "))
    (is (profile/valid-name? (str "  " (apply str (repeat 42 "a")) "  ")))
    (is (nil? (profile/name-error "Ada"))))
  (testing "invalid names"
    (doseq [name [nil "" "   " "ab" "  ab  " (apply str (repeat 43 "a")) 42]]
      (is (not (profile/valid-name? name)) (pr-str name)))
    (is (keyword? (profile/name-error "ab")))))

(deftest a-handle-is-three-to-sixteen-letters-digits-and-underscores-starting-with-a-letter
  (testing "valid handles"
    (doseq [handle ["Ada" "abc" "A_1" "SpotlessSource" "a_b_c"
                    "Abcdefghijklmnop" "  Ada  "]]
      (is (profile/valid-handle? handle) (pr-str handle)))
    (is (nil? (profile/handle-error "SpotlessSource"))))
  (testing "invalid handles"
    (doseq [handle [nil "" "ab" "  ab  " "1Ada" "_Ada" "Ada-2" "Ada Two"
                    "Äda" "Ada!" "Abcdefghijklmnopq"]]
      (is (not (profile/valid-handle? handle)) (pr-str handle)))
    (is (keyword? (profile/handle-error "1Ada")))))

(deftest handles-compare-without-case
  (is (profile/same-handle? "SpotlessSource" "spotlesssource"))
  (is (profile/same-handle? " SPOTLESSSOURCE " "SpotlessSource"))
  (is (not (profile/same-handle? "SpotlessSource" "SpotlessSource2")))
  (is (not (profile/same-handle? nil "Ada"))))

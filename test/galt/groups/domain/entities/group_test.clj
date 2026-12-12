(ns galt.groups.domain.entities.group-test
  (:require
   [clojure.spec.alpha :as s]
   [clojure.test :refer [deftest is testing]]
   [galt.groups.domain.entities.group :as group]))

(def group-id #uuid "01900000-0000-7000-8000-000000000201")

(deftest a-group-name-is-three-to-sixty-four-trimmed-characters
  (testing "valid names"
    (doseq [name ["abc" "  abc  " "A B"
                  (apply str (repeat 64 "a"))
                  (str "  " (apply str (repeat 64 "a")) "  ")]]
      (is (group/valid-name? name) (pr-str name)))
    (is (= [] (group/validation-errors {:name "abc"}))))
  (testing "invalid names"
    (doseq [name [nil "" "   " "ab" "  ab  "
                  (apply str (repeat 65 "a")) 42]]
      (is (not (group/valid-name? name)) (pr-str name)))
    (is (= [group/name-length-error]
           (group/validation-errors {:name "ab"})))))

(deftest a-group-description-is-optional-markdown
  (doseq [description [nil "" "   " "short" (apply str (repeat 500 "x"))]]
    (is (group/valid-description? description) (pr-str description)))
  (is (not (group/valid-description? 42)))
  (is (= [] (group/validation-errors {:name "abc" :description nil})))
  (is (= [] (group/validation-errors {:name "abc" :description ""})))
  (is (= [group/description-type-error]
         (group/validation-errors {:name "abc" :description 42}))))

(deftest normalize-group-trims-the-name-and-description
  (is (= {:name "Circle" :description "A circle"}
         (select-keys (group/normalize-group
                        {:name "  Circle  " :description "  A circle  "})
                      [:name :description])))
  (is (= {:name "Circle" :description ""}
         (select-keys (group/normalize-group
                        {:name " Circle " :description nil})
                      [:name :description])))
  (is (= {:name "Circle"}
         (group/normalize-group {:name " Circle "}))))

(deftest new-group-keeps-avatar-and-location
  (let [created (group/new-group {:id group-id
                                  :name "  Circle  "
                                  :description "  A circle  "
                                  :avatar "groups/avatar.png"
                                  :location-id 42})]
    (is (= "groups/avatar.png" (:avatar created)))
    (is (= "Circle" (:name created)))
    (is (= "A circle" (:description created)))
    (is (= 42 (:location-id created)))
    (is (nil? (:created-at created)))
    (is (nil? (:deleted-at created)))
    (is (s/valid? ::group/group created))))

(deftest a-soft-deleted-group-keeps-its-deletion-time
  (let [deleted-at (java.time.LocalDateTime/of 2026 12 12 15 0)
        created (group/new-group {:id group-id
                                  :name "Circle"
                                  :description "A circle"
                                  :deleted-at deleted-at})]
    (is (= deleted-at (:deleted-at created)))
    (is (s/valid? ::group/group created))))

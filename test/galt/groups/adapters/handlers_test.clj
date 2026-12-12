(ns galt.groups.adapters.handlers-test
  (:require
    [clojure.test :refer [deftest is testing]]
    [galt.groups.adapters.handlers :as handlers]
    [galt.groups.domain.entities.group :as group]))

(def ^:private parse-group-params #'handlers/parse-group-params)
(def ^:private errors-by-field #'handlers/errors-by-field)

(deftest submitted-group-values-and-location-are-kept-for-a-422
  (let [{:keys [values uploaded]}
        (parse-group-params {:group-name "  New Group  "
                             :group-description "Keep me"
                             :uploaded-url " /files/public/avatar.png "
                             :country-code "EE"
                             :city-id "31716"
                             :location-name "Tallinn"
                             :latitude "59.4"
                             :longitude "24.7"}
                            {:country-code "" :city-id "" :location-name ""
                             :latitude "" :longitude ""})]
    (is (= "  New Group  " (:name values)))
    (is (= "Keep me" (:description values)))
    (is (= "/files/public/avatar.png" uploaded))
    (is (= "EE" (:country-code values)))
    (is (= "31716" (:city-id values)))
    (is (= "Tallinn" (:location-name values)))
    (is (= "59.4" (:latitude values)))
    (is (= "24.7" (:longitude values)))))

(deftest omitted-location-parameters-fall-back-to-the-saved-location
  (let [{:keys [values]}
        (parse-group-params {:group-name "Renamed"}
                            {:country-code "EE" :city-id "1"
                             :location-name "Tallinn"
                             :latitude "59.437" :longitude "24.7536"})]
    (is (= "EE" (:country-code values)))
    (is (= "1" (:city-id values)))
    (is (= "Tallinn" (:location-name values)))
    (is (= "59.437" (:latitude values)))
    (is (= "24.7536" (:longitude values)))))

(deftest use-case-messages-map-to-form-fields
  (testing "Group name errors stay on the name field"
    (is (= {:name [group/name-length-error]}
           (errors-by-field [group/name-length-error])))
    (is (= {:name [group/duplicate-name-error]}
           (errors-by-field [group/duplicate-name-error]))))
  (testing "Description and dependency errors use their own slots"
    (is (= {:description [group/description-type-error]}
           (errors-by-field [group/description-type-error])))
    (is (= {:form ["Maximum number of groups per user reached"]}
           (errors-by-field ["Maximum number of groups per user reached"])))))

(ns galt.groups.adapters.handlers-test
  (:require
    [clojure.test :refer [deftest is]]
    [galt.groups.adapters.handlers :as handlers]))

(def ^:private location-params #'handlers/location-params)

(deftest location-name-uses-the-selected-city
  (is (= {:latitude 59.4
          :longitude 24.7
          :name "Tallinn"
          :country-code "EE"
          :city-id 31716}
         (location-params {:location-name "Tallinn"
                           :country-code "EE"
                           :latitude "59.4"
                           :longitude "24.7"
                           :city-id "31716"}))))

(deftest location-name-falls-back-to-the-country-code
  (is (= "EE" (:name (location-params {:location-name " " :country-code "EE"})))))

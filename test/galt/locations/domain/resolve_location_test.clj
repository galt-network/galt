(ns galt.locations.domain.resolve-location-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.locations.domain.location-repository :as lr]
   [galt.locations.domain.resolve-location :as resolve-location]))

(defn- location-repo
  []
  (reify lr/LocationRepository
    (find-country-by-code [_ code]
      (when (= "EE" code)
        {:id 1 :code "EE" :name "Estonia" :latitude 58.5953 :longitude 25.0136}))
    (find-city-by-id [_ id]
      (when (= 42 id)
        {:id 42 :name "Tartu" :country-code "EE" :latitude 58.3776 :longitude 26.7290}))))

(deftest cleared-or-empty-parameters-resolve-to-no-location
  (let [repo (location-repo)]
    (testing "no parameters at all"
      (is (nil? (resolve-location/resolve-location repo {}))))

    (testing "cleared form fields never produce an empty location"
      (is (nil? (resolve-location/resolve-location
                 repo
                 {:country-code ""
                  :city-id ""
                  :location-name ""
                  :latitude ""
                  :longitude ""}))))

    (testing "whitespace-only fields count as cleared"
      (is (nil? (resolve-location/resolve-location
                 repo
                 {:country-code "  "
                  :location-name "  "
                  :latitude " "
                  :longitude " "}))))

    (testing "a name without coordinates is not a placeable location"
      (is (nil? (resolve-location/resolve-location repo {:location-name "Tartu"}))))

    (testing "coordinates without any usable name fall back to a coordinate label"
      (is (= {:name "58.3800, 26.7200"
              :latitude 58.38
              :longitude 26.72
              :country-code nil
              :city-id nil}
             (resolve-location/resolve-location
              repo
              {:location-name ""
               :latitude "58.38"
               :longitude "26.72"}))))))

(deftest explicit-coordinates-and-name-win
  (is (= {:name "Secret Salon"
          :latitude 59.437
          :longitude 24.7536
          :country-code "EE"
          :city-id 42}
         (resolve-location/resolve-location
          (location-repo)
          {:country-code "EE"
           :city-id "42"
           :location-name "Secret Salon"
           :latitude "59.437"
           :longitude "24.7536"}))))

(deftest a-country-supplies-coordinates-and-a-name
  (is (= {:name "Estonia"
          :latitude 58.5953
          :longitude 25.0136
          :country-code "EE"
          :city-id nil}
         (resolve-location/resolve-location
          (location-repo)
          {:country-code "EE"}))))

(deftest a-city-supplies-coordinates-name-and-country
  (is (= {:name "Tartu"
          :latitude 58.3776
          :longitude 26.7290
          :country-code "EE"
          :city-id 42}
         (resolve-location/resolve-location
          (location-repo)
          {:city-id "42"}))))

(deftest numeric-inputs-are-accepted-directly
  (is (= {:name "Pin"
          :latitude 12.5
          :longitude -3.25
          :country-code nil
          :city-id nil}
         (resolve-location/resolve-location
          (location-repo)
          {:location-name "Pin"
           :latitude 12.5
           :longitude -3.25}))))

(deftest unparseable-coordinates-are-ignored
  (is (nil? (resolve-location/resolve-location
             (location-repo)
             {:location-name "Nowhere"
              :latitude "north"
              :longitude "west"}))))

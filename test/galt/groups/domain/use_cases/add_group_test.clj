(ns galt.groups.domain.use-cases.add-group-test
  (:require
    [clojure.test :refer [deftest is]]
    [galt.groups.domain.use-cases.add-group :refer [create-group]]))

(def ^:private founder-id #uuid "01a20000-0000-7000-8000-000000000002")

(defn- deps
  [& {:as overrides}]
  (merge {:gen-uuid (constantly #uuid "01a20000-0000-7000-8000-000000000003")
          :add-location (fn [location] (assoc location :id 7))
          :add-group (fn [founder group] (assoc group :founder-id founder))}
         overrides))

(defn- command
  [location]
  {:founder-id founder-id
   :name "Circle"
   :description "A circle"
   :location location})

(deftest creates-a-group-without-a-location
  (let [add-location (atom false)
        group (create-group (deps :add-location (fn [l] (reset! add-location true) l))
                            (command {:name "" :latitude nil :longitude nil}))]
    (is (false? @add-location))
    (is (nil? (:location-id group)))
    (is (= "Circle" (:name group)))))

(deftest creates-a-group-with-a-location
  (let [group (create-group (deps) (command {:name "Tallinn" :latitude 59.4 :longitude 24.7}))]
    (is (= 7 (:location-id group)))))

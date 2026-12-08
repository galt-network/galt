(ns galt.connect.adapters.db-map-points-repository-test
  (:require
   [clojure.test :refer [deftest is]]
   [galt.connect.adapters.db-map-points-repository :as repo]
   [galt.connect.domain.map-points-repository :as map-points-repo]
   [galt.core.adapters.db-access :as db]
   [honey.sql :as sql])
  (:import
   (java.sql Timestamp)
   (java.time LocalDateTime)))

(defn- fake-db
  [user-rows event-rows]
  (letfn [(run [q] (if (= :users (first (:from q))) user-rows event-rows))]
    (reify db/DbAccess
      (query [_ q] (run q))
      (query-one [_ q] (first (run q)))
      (in-transaction [_ f] (f (fn [_] []))))))

(deftest user-locations-never-select-a-users-own-position
  (let [statement (first (sql/format (repo/user-locations-sql)))]
    (is (re-find #"(?i)left join cities" statement))
    (is (re-find #"(?i)left join countries" statement))
    (is (re-find #"(?i)cities\.latitude" statement))
    (is (re-find #"(?i)countries\.latitude" statement))
    (is (not (re-find #"(?i)locations\.latitude" statement)))
    (is (not (re-find #"(?i)locations\.longitude" statement)))
    (is (not (re-find #"(?i)users\.name" statement)))))

(deftest maps-user-location-rows
  (let [rows [{:city_id 1 :city_name "Tartu" :city_latitude 58.38M :city_longitude 26.72M
               :country_code "EE" :country_name "Estonia"
               :country_latitude 58.6M :country_longitude 25.0M}
              {:city_id nil :city_name nil :city_latitude nil :city_longitude nil
               :country_code "LV" :country_name "Latvia"
               :country_latitude 56.9M :country_longitude 24.6M}]
        repo (repo/new-db-map-points-repository (fake-db rows []))]
    (is (= [{:city-id 1 :city-name "Tartu" :city-latitude 58.38 :city-longitude 26.72
             :country-code "EE" :country-name "Estonia"
             :country-latitude 58.6 :country-longitude 25.0}
            {:city-id nil :city-name nil :city-latitude nil :city-longitude nil
             :country-code "LV" :country-name "Latvia"
             :country-latitude 56.9 :country-longitude 24.6}]
           (map-points-repo/user-locations repo)))))

(deftest maps-event-rows-and-converts-times
  (let [start (Timestamp/valueOf "2026-12-09 18:00:00")
        end (Timestamp/valueOf "2026-12-09 21:00:00")
        rows [{:id #uuid "01900000-0000-7000-8000-000000000001"
               :title "Salon"
               :start_time start
               :end_time end
               :latitude 58.38M
               :longitude 26.72M
               :hidden false}]
        repo (repo/new-db-map-points-repository (fake-db [] rows))]
    (is (= [{:id #uuid "01900000-0000-7000-8000-000000000001"
             :title "Salon"
             :start-time (LocalDateTime/of 2026 12 9 18 0)
             :end-time (LocalDateTime/of 2026 12 9 21 0)
             :latitude 58.38
             :longitude 26.72
             :hidden? false}]
           (map-points-repo/events-around repo {:from (LocalDateTime/of 2026 12 1 0 0)
                                                :to (LocalDateTime/of 2026 12 15 0 0)})))))

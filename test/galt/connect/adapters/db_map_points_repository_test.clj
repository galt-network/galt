(ns galt.connect.adapters.db-map-points-repository-test
  (:require
   [clojure.test :refer [deftest is]]
   [galt.connect.adapters.db-map-points-repository :as repo]
   [galt.connect.domain.map-points-repository :as map-points-repo]
   [galt.core.adapters.db-access :as db])
  (:import
   (java.sql Timestamp)
   (java.time LocalDateTime)))

(defn- fake-db
  ([user-rows event-rows]
   (fake-db {:users user-rows :events event-rows}))
  ([by-table]
   (letfn [(run [q]
             (let [from (first (:from q))
                   table (if (vector? from) (first from) from)]
               (get by-table table [])))]
     (reify db/DbAccess
       (query [_ q] (run q))
       (query-one [_ q] (first (run q)))
       (in-transaction [_ f] (f (fn [_] [])))))))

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

(deftest maps-accepted-user-connections
  (let [updated (Timestamp/valueOf "2026-12-09 18:00:00")
        u1 #uuid "01900000-0000-7000-8000-000000000001"
        u2 #uuid "01900000-0000-7000-8000-000000000002"
        rows [{:requester_id u1
               :addressee_id u2
               :updated_at updated
               :requester_lat 58.38M
               :requester_lng 26.72M
               :addressee_lat 59.44M
               :addressee_lng 24.75M
               :requester_last_used_at 1700000000000
               :addressee_last_used_at nil}]
        repo (repo/new-db-map-points-repository (fake-db {:user_connections rows}))]
    (is (= [{:requester-id u1
             :addressee-id u2
             :updated-at (.getTime updated)
             :requester-lat 58.38
             :requester-lng 26.72
             :addressee-lat 59.44
             :addressee-lng 24.75
             :requester-last-used-at 1700000000000
             :addressee-last-used-at nil}]
           (map-points-repo/accepted-user-connections repo)))))

(deftest maps-event-rsvps-and-skips-empty-event-ids
  (let [e1 #uuid "01900000-0000-7000-8000-000000000010"
        u1 #uuid "01900000-0000-7000-8000-000000000001"
        rows [{:event_id e1 :user_id u1 :latitude 58.38M :longitude 26.72M}]
        repo (repo/new-db-map-points-repository (fake-db {:event_rsvps rows}))]
    (is (= [] (map-points-repo/event-rsvps repo [])))
    (is (= [{:event-id e1 :user-id u1 :latitude 58.38 :longitude 26.72}]
           (map-points-repo/event-rsvps repo [e1])))))

(deftest maps-group-locations
  (let [g1 #uuid "01900000-0000-7000-8000-000000000020"
        rows [{:id g1 :latitude 59.44M :longitude 24.75M :member_count 7}]
        repo (repo/new-db-map-points-repository (fake-db {:groups rows}))]
    (is (= [{:id g1 :latitude 59.44 :longitude 24.75 :member-count 7}]
           (map-points-repo/group-locations repo)))))

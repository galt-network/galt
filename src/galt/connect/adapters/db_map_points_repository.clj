(ns galt.connect.adapters.db-map-points-repository
  (:require
   [galt.connect.domain.map-points-repository :as repo]
   [galt.core.adapters.db-access :as db]
   [galt.core.adapters.db-result-transformations :refer [plain-row]])
  (:import
   (java.sql Timestamp)
   (java.time LocalDateTime)))

(defn user-locations-sql
  "One row per User with a location, carrying only city or country centroids.
  Never selects the User's own coordinates or name."
  []
  {:select [[:cities.id :city_id]
            [:cities.name :city_name]
            [:cities.latitude :city_latitude]
            [:cities.longitude :city_longitude]
            [:countries.iso2 :country_code]
            [:countries.name :country_name]
            [:countries.latitude :country_latitude]
            [:countries.longitude :country_longitude]]
   :from [:users]
   :join [:locations [:= :locations.id :users.location_id]]
   :left-join [:cities [:= :cities.id :locations.city_id]
               :countries [:= :countries.iso2 :locations.country_code]]
   :where [:is :users.deleted_at nil]})

(defn events-around-sql
  "Located, non-hidden Events whose span overlaps the widest window."
  [{:keys [from to]}]
  {:select [[:events.id :id]
            [:events.name :title]
            [:events.start_time :start_time]
            [:events.end_time :end_time]
            [:locations.latitude :latitude]
            [:locations.longitude :longitude]
            [:events.hidden :hidden]]
   :from [:events]
   :join [:locations [:= :locations.id :events.location_id]]
   :where [:and
           [:= :events.hidden false]
           [:<= :events.start_time to]
           [:>= [:coalesce :events.end_time :events.start_time] from]]
   :order-by [[:events.start_time :asc] [:events.id :asc]]})

(defn- ->local-date-time
  [v]
  (cond
    (instance? Timestamp v) (.toLocalDateTime ^Timestamp v)
    (instance? LocalDateTime v) v
    :else v))

(defn- ->coordinate
  [v]
  (some-> v double))

(defn- row->user-location
  [row]
  (-> (plain-row row)
      (update :city-latitude ->coordinate)
      (update :city-longitude ->coordinate)
      (update :country-latitude ->coordinate)
      (update :country-longitude ->coordinate)))

(defn- row->event
  [row]
  (let [row (plain-row row)]
    {:id (:id row)
     :title (:title row)
     :start-time (->local-date-time (:start-time row))
     :end-time (->local-date-time (:end-time row))
     :latitude (->coordinate (:latitude row))
     :longitude (->coordinate (:longitude row))
     :hidden? (boolean (:hidden row))}))

(defrecord DbMapPointsRepository [db-access]
  repo/MapPointsRepository
  (user-locations [_]
    (->> (user-locations-sql)
         (db/query db-access)
         (map row->user-location)))
  (events-around [_ window]
    (->> (events-around-sql window)
         (db/query db-access)
         (map row->event))))

(defn new-db-map-points-repository
  [db-access]
  (DbMapPointsRepository. db-access))

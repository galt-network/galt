(ns galt.connect.adapters.db-map-points-repository
  (:require
   [galt.connect.domain.map-points-repository :as repo]
   [galt.core.adapters.db-access :as db]
   [galt.core.adapters.db-result-transformations :refer [plain-row]])
  (:import
   (java.sql Timestamp)
   (java.time LocalDateTime ZoneOffset)))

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

(defn accepted-user-connections-sql
  []
  (let [last-used-subquery {:select [:user_id [[:max :last_used_at] :last_used_at]]
                            :from [:identities]
                            :group-by [:user_id]}]
    {:select [[:uc.requester_id :requester_id]
              [:uc.addressee_id :addressee_id]
              [:uc.updated_at :updated_at]
              [[:coalesce :l1.latitude :c1.latitude :co1.latitude] :requester_lat]
              [[:coalesce :l1.longitude :c1.longitude :co1.longitude] :requester_lng]
              [[:coalesce :l2.latitude :c2.latitude :co2.latitude] :addressee_lat]
              [[:coalesce :l2.longitude :c2.longitude :co2.longitude] :addressee_lng]
              [:i1.last_used_at :requester_last_used_at]
              [:i2.last_used_at :addressee_last_used_at]]
     :from [[:user_connections :uc]]
     :join [[:users :u1] [:= :u1.id :uc.requester_id]
            [:users :u2] [:= :u2.id :uc.addressee_id]
            [:locations :l1] [:= :l1.id :u1.location_id]
            [:locations :l2] [:= :l2.id :u2.location_id]]
     :left-join [[:cities :c1] [:= :c1.id :l1.city_id]
                 [:countries :co1] [:= :co1.iso2 :l1.country_code]
                 [:cities :c2] [:= :c2.id :l2.city_id]
                 [:countries :co2] [:= :co2.iso2 :l2.country_code]
                 [last-used-subquery :i1] [:= :i1.user_id :u1.id]
                 [last-used-subquery :i2] [:= :i2.user_id :u2.id]]
     :where [:and
             [:= :uc.status "accepted"]
             [:is :u1.deleted_at nil]
             [:is :u2.deleted_at nil]]}))

(defn event-rsvps-sql
  [event-ids]
  {:select [[:er.event_id :event_id]
            [:er.user_id :user_id]
            [[:coalesce :l.latitude :c.latitude :co.latitude] :latitude]
            [[:coalesce :l.longitude :c.longitude :co.longitude] :longitude]]
   :from [[:event_rsvps :er]]
   :join [[:users :u] [:= :u.id :er.user_id]
          [:locations :l] [:= :l.id :u.location_id]]
   :left-join [[:cities :c] [:= :c.id :l.city_id]
               [:countries :co] [:= :co.iso2 :l.country_code]]
   :where [:and
           [:in :er.event_id event-ids]
           [:is :u.deleted_at nil]]
   :order-by [[:er.created_at :desc] [:er.event_id :asc] [:er.user_id :asc]]})

(defn group-locations-sql
  []
  {:select [[:g.id :id]
            [[:coalesce :l.latitude :c.latitude :co.latitude] :latitude]
            [[:coalesce :l.longitude :c.longitude :co.longitude] :longitude]
            [{:select [[[:count :*]]]
              :from [[:group_memberships :gm]]
              :where [:= :gm.group_id :g.id]} :member_count]]
   :from [[:groups :g]]
   :join [[:locations :l] [:= :l.id :g.location_id]]
   :left-join [[:cities :c] [:= :c.id :l.city_id]
               [:countries :co] [:= :co.iso2 :l.country_code]]
   :where [:is :g.deleted_at nil]
   :order-by [[:member_count :desc] [:g.id :asc]]})

(defn- ->local-date-time
  [v]
  (cond
    (instance? Timestamp v) (.toLocalDateTime ^Timestamp v)
    (instance? LocalDateTime v) v
    :else v))

(defn- ->epoch-ms
  [v]
  (cond
    (number? v) (long v)
    (instance? Timestamp v) (.getTime ^Timestamp v)
    (instance? LocalDateTime v) (-> ^LocalDateTime v (.atZone ZoneOffset/UTC) .toInstant .toEpochMilli)
    :else nil))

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

(defn- row->accepted-connection
  [row]
  (-> (plain-row row)
      (update :updated-at ->epoch-ms)
      (update :requester-lat ->coordinate)
      (update :requester-lng ->coordinate)
      (update :addressee-lat ->coordinate)
      (update :addressee-lng ->coordinate)
      (update :requester-last-used-at ->epoch-ms)
      (update :addressee-last-used-at ->epoch-ms)))

(defn- row->event-rsvp
  [row]
  (-> (plain-row row)
      (update :latitude ->coordinate)
      (update :longitude ->coordinate)))

(defn- row->group-location
  [row]
  (-> (plain-row row)
      (update :latitude ->coordinate)
      (update :longitude ->coordinate)
      (update :member-count #(long (or % 0)))))

(defrecord DbMapPointsRepository [db-access]
  repo/MapPointsRepository
  (user-locations [_]
    (->> (user-locations-sql)
         (db/query db-access)
         (map row->user-location)))
  (events-around [_ window]
    (->> (events-around-sql window)
         (db/query db-access)
         (map row->event)))
  (accepted-user-connections [_]
    (->> (accepted-user-connections-sql)
         (db/query db-access)
         (map row->accepted-connection)))
  (event-rsvps [_ event-ids]
    (if (seq event-ids)
      (->> (event-rsvps-sql event-ids)
           (db/query db-access)
           (map row->event-rsvp))
      []))
  (group-locations [_]
    (->> (group-locations-sql)
         (db/query db-access)
         (map row->group-location))))

(defn new-db-map-points-repository
  [db-access]
  (DbMapPointsRepository. db-access))

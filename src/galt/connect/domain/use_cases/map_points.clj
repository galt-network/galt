(ns galt.connect.domain.use-cases.map-points
  (:require
   [galt.connect.domain.map-points-repository :as repo]))

(def ^:private qualifying-events 3)
(def ^:private narrow-days 7)
(def ^:private wide-days 14)

(defn- usable-city?
  [row]
  (and (:city-id row)
       (some? (:city-latitude row))
       (some? (:city-longitude row))))

(defn- country-only?
  [row]
  (and (not (usable-city? row))
       (:country-code row)
       (some? (:country-latitude row))
       (some? (:country-longitude row))))

(defn- city-counts
  [rows]
  (->> rows
       (filter usable-city?)
       (group-by :city-id)
       vals
       (map (fn [city-rows]
              (let [row (first city-rows)]
                {:id (:city-id row)
                 :label (:city-name row)
                 :lat (:city-latitude row)
                 :lng (:city-longitude row)
                 :count (count city-rows)})))
       (sort-by (fn [city] [(- (:count city)) (:label city)]))
       (map-indexed (fn [index city] (assoc city :rank (inc index))))
       vec))

(defn- country-counts
  [rows]
  (->> rows
       (filter country-only?)
       (group-by :country-code)
       vals
       (map (fn [country-rows]
              (let [row (first country-rows)]
                {:code (:country-code row)
                 :label (:country-name row)
                 :lat (:country-latitude row)
                 :lng (:country-longitude row)
                 :count (count country-rows)})))
       (sort-by (fn [country] [(- (:count country)) (:label country)]))
       vec))

(defn- arcs
  [cities]
  (or (when-let [[origin & others] (seq cities)]
        (->> others
             (take 4)
             (mapv (fn [destination]
                     {:start-lat (:lat origin)
                      :start-lng (:lng origin)
                      :end-lat (:lat destination)
                      :end-lng (:lng destination)}))))
      []))

(defn- window
  [now days]
  {:from (.minusDays now days)
   :to (.plusDays now days)})

(defn- event-span-end
  [event]
  (or (:end-time event) (:start-time event)))

(defn- event-overlaps?
  [event {:keys [from to]}]
  (let [start (:start-time event)
        end (event-span-end event)]
    (and (not (:hidden? event))
         (some? (:latitude event))
         (some? (:longitude event))
         (some? start)
         (some? end)
         (not (.isBefore ^java.time.LocalDateTime end from))
         (not (.isAfter ^java.time.LocalDateTime start to)))))

(defn- qualifying
  [events window]
  (->> events
       (filter #(event-overlaps? % window))
       (map (fn [event]
              {:id (:id event)
               :title (:title event)
               :lat (:latitude event)
               :lng (:longitude event)
               :start-time (:start-time event)
               :end-time (:end-time event)}))
       (sort-by (juxt :start-time :id))))

(defn- events-around
  [events now]
  (let [narrow (qualifying events (window now narrow-days))]
    (if (>= (count narrow) qualifying-events)
      narrow
      (qualifying events (window now wide-days)))))

(defn map-points-use-case
  [{:keys [map-points-repo clock]}]
  (let [now (clock)
        user-rows (repo/user-locations map-points-repo)
        cities (city-counts user-rows)
        event-rows (repo/events-around map-points-repo (window now wide-days))]
    [:ok {:cities cities
          :countries (country-counts user-rows)
          :events (events-around event-rows now)
          :arcs (arcs cities)}]))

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

(defn- counted-points
  [group-key point rows]
  (->> (group-by group-key rows)
       vals
       (map (fn [group]
              (assoc (point (first group)) :count (count group))))
       (sort-by (juxt (comp - :count) :label))))

(defn- city-counts
  [rows]
  (->> (filter usable-city? rows)
       (counted-points :city-id
                       (fn [{:keys [city-id city-name city-latitude city-longitude]}]
                         {:id city-id
                          :label city-name
                          :lat city-latitude
                          :lng city-longitude}))
       (map-indexed (fn [index city] (assoc city :rank (inc index))))
       vec))

(defn- country-counts
  [rows]
  (->> (filter country-only? rows)
       (counted-points :country-code
                       (fn [{:keys [country-code country-name
                                    country-latitude country-longitude]}]
                         {:code country-code
                          :label country-name
                          :lat country-latitude
                          :lng country-longitude}))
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

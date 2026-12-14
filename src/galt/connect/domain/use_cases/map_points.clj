(ns galt.connect.domain.use-cases.map-points
  (:require
   [galt.connect.domain.map-points-repository :as repo]))

(def ^:private qualifying-events 3)
(def ^:private narrow-days 7)
(def ^:private wide-days 14)
(def ^:private min-coord-delta 0.001)

(def arc-config
  {:connections {:color {:dark ["#38bdf8" "#a5f3fc"]
                         :light ["#0284c7" "#38bdf8"]}
                 :animate-ms 2200
                 :dash-length 0.45
                 :dash-gap 0.65
                 :stagger 0.35
                 :altitude 0.25
                 :stroke 0.55
                 :max-arcs 5}
   :rsvps {:color {:dark ["#f5c242" "#ffe2a6"]
                   :light ["#d97706" "#b45309"]}
           :animate-ms 3800
           :dash-length 0.35
           :dash-gap 1.8
           :stagger 0.7
           :altitude 0.22
           :stroke 0.45
           :max-arcs 6}
   :groups {:color {:dark ["#2dd4bf" "#34d399"]
                    :light ["#0d9488" "#059669"]}
            :animate-ms 2800
            :dash-length 0.4
            :dash-gap 0.9
            :stagger 0.45
            :altitude 0.28
            :stroke 0.5
            :max-arcs 6}})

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
                       (fn [{:keys [city-id city-name city-latitude city-longitude country-code]}]
                         (cond-> {:id city-id
                                  :label city-name
                                  :lat city-latitude
                                  :lng city-longitude}
                           country-code (assoc :country-code country-code))))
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

(defn- distinct-coords?
  [lat1 lng1 lat2 lng2]
  (and (some? lat1) (some? lng1) (some? lat2) (some? lng2)
       (or (> (Math/abs (- (double lat1) (double lat2))) min-coord-delta)
           (> (Math/abs (- (double lng1) (double lng2))) min-coord-delta))))

(defn- build-arc
  [set-key idx [start-lat start-lng end-lat end-lng]]
  (let [{:keys [color animate-ms dash-length dash-gap stagger altitude stroke]}
        (get arc-config set-key)]
    {:set set-key
     :start-lat start-lat
     :start-lng start-lng
     :end-lat end-lat
     :end-lng end-lng
     :color color
     :animate-ms animate-ms
     :dash-length dash-length
     :dash-gap dash-gap
     :initial-gap (* idx stagger)
     :altitude altitude
     :stroke stroke}))

(defn- build-arcs
  [set-key pairs]
  (->> pairs
       (filter (fn [[lat1 lng1 lat2 lng2]] (distinct-coords? lat1 lng1 lat2 lng2)))
       (take (get-in arc-config [set-key :max-arcs]))
       (map-indexed #(build-arc set-key %1 %2))
       vec))

(defn- user-activity-score
  [online-at user-id last-used-at updated-at]
  (if-let [connected-at (get online-at user-id)]
    [1 (long connected-at)]
    [0 (long (or last-used-at updated-at 0))]))

(defn- connection-pair
  [online-at {:keys [requester-id requester-lat requester-lng requester-last-used-at
                     addressee-id addressee-lat addressee-lng addressee-last-used-at
                     updated-at]}]
  (let [req-score (user-activity-score online-at requester-id requester-last-used-at updated-at)
        addr-score (user-activity-score online-at addressee-id addressee-last-used-at updated-at)
        online-count (+ (first req-score) (first addr-score))
        max-ts (max (second req-score) (second addr-score))
        req-first? (>= (compare req-score addr-score) 0)
        coords (if req-first?
                 [requester-lat requester-lng addressee-lat addressee-lng]
                 [addressee-lat addressee-lng requester-lat requester-lng])]
    {:sort-key [(- online-count) (- max-ts)]
     :coords coords}))

(defn- connection-arcs
  [connections online-at]
  (let [top-online (into {} (take 10 (sort-by (comp - val) online-at)))]
    (->> connections
         (filter (fn [{:keys [requester-lat requester-lng addressee-lat addressee-lng]}]
                   (distinct-coords? requester-lat requester-lng addressee-lat addressee-lng)))
         (map #(connection-pair top-online %))
         (sort-by :sort-key)
         (map :coords)
         (build-arcs :connections))))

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

(defn- rsvp-arcs
  [events rsvps]
  (let [events-by-id (into {} (map (juxt :id identity)) events)]
    (->> rsvps
         (keep (fn [{:keys [event-id latitude longitude]}]
                 (when-let [ev (get events-by-id event-id)]
                   [(:lat ev) (:lng ev) latitude longitude])))
         (build-arcs :rsvps))))

(defn- group-arcs
  [groups]
  (let [sorted (sort-by (juxt (comp - :member-count) :id) groups)]
    (if-let [[hub & others] (seq sorted)]
      (let [spokes (map (fn [g] [(:latitude hub) (:longitude hub) (:latitude g) (:longitude g)]) others)
            chain (map (fn [[a b]] [(:latitude a) (:longitude a) (:latitude b) (:longitude b)])
                       (partition 2 1 others))]
        (build-arcs :groups (concat spokes chain)))
      [])))

(defn- group-points
  [groups]
  (->> groups
       (keep (fn [{:keys [id latitude longitude member-count]}]
               (when (and (some? latitude) (some? longitude))
                 {:id id
                  :lat latitude
                  :lng longitude
                  :member-count member-count})))
       vec))

(defn map-points-use-case
  [{:keys [map-points-repo online-connected-at clock]}]
  (let [now (clock)
        user-rows (repo/user-locations map-points-repo)
        events (events-around (repo/events-around map-points-repo (window now wide-days))
                              now)
        groups (repo/group-locations map-points-repo)]
    [:ok {:cities (city-counts user-rows)
          :countries (country-counts user-rows)
          :events events
          :groups (group-points groups)
          :arcs (vec (concat (connection-arcs (repo/accepted-user-connections map-points-repo)
                                              (if online-connected-at (online-connected-at) {}))
                             (rsvp-arcs events
                                        (if (seq events)
                                          (repo/event-rsvps map-points-repo (map :id events))
                                          []))
                             (group-arcs groups)))}]))

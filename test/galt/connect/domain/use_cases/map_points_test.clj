(ns galt.connect.domain.use-cases.map-points-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.connect.domain.map-points-repository :as repo]
   [galt.connect.domain.use-cases.map-points :as map-points])
  (:import
   (java.time LocalDateTime)))

(def ^:private now
  (LocalDateTime/of 2026 12 8 12 0))

(defrecord MemoryMapPointsRepository [user-rows event-rows windows connections rsvps groups]
  repo/MapPointsRepository
  (user-locations [_] user-rows)
  (events-around [_ window]
    (swap! windows conj window)
    event-rows)
  (accepted-user-connections [_] connections)
  (event-rsvps [_ event-ids]
    (let [id-set (set event-ids)]
      (filter #(contains? id-set (:event-id %)) rsvps)))
  (group-locations [_] groups))

(defn- run-use-case
  ([user-rows event-rows]
   (run-use-case user-rows event-rows (atom [])))
  ([user-rows event-rows windows]
   (run-use-case user-rows event-rows windows {}))
  ([user-rows event-rows windows {:keys [connections rsvps groups online-at]}]
   (map-points/map-points-use-case
    {:map-points-repo (->MemoryMapPointsRepository
                       user-rows event-rows windows
                       (or connections []) (or rsvps []) (or groups []))
     :online-connected-at (constantly (or online-at {}))
     :clock (constantly now)})))

(defn- result
  ([user-rows event-rows]
   (second (run-use-case user-rows event-rows)))
  ([user-rows event-rows windows]
   (second (run-use-case user-rows event-rows windows)))
  ([user-rows event-rows windows opts]
   (second (run-use-case user-rows event-rows windows opts))))

(deftest empty-database-yields-nothing
  (is (= [:ok {:cities [] :countries [] :events [] :groups [] :arcs []}]
         (run-use-case [] []))))

(defn- city-row
  [city-id city-name lat lng & {:keys [own-lat own-lng name]}]
  {:city-id city-id
   :city-name city-name
   :city-latitude lat
   :city-longitude lng
   ;; present in the row on purpose: a User's own position and name must never
   ;; reach the result.
   :latitude own-lat
   :longitude own-lng
   :name name})

(deftest users-are-grouped-by-city-at-the-city-centroid
  (let [tartu-1 (city-row 1 "Tartu" 58.38 26.72 :own-lat 58.377 :own-lng 26.729 :name "Alice")
        tartu-2 (city-row 1 "Tartu" 58.38 26.72 :own-lat 58.39 :own-lng 26.70 :name "Bob")
        tallinn (city-row 2 "Tallinn" 59.44 24.75 :own-lat 59.43 :own-lng 24.74 :name "Carol")]
    (is (= [{:id 1 :label "Tartu" :lat 58.38 :lng 26.72 :count 2 :rank 1}
            {:id 2 :label "Tallinn" :lat 59.44 :lng 24.75 :count 1 :rank 2}]
           (:cities (result [tartu-1 tartu-2 tallinn] []))))))

(defn- country-row
  [code name lat lng & {:keys [own-lat own-lng user-name]}]
  {:country-code code
   :country-name name
   :country-latitude lat
   :country-longitude lng
   :latitude own-lat
   :longitude own-lng
   :name user-name})

(deftest country-only-users-are-grouped-per-country-centroid
  (let [estonia-1 (country-row "EE" "Estonia" 58.6 25.0 :own-lat 59.1 :own-lng 24.2 :user-name "Dave")
        estonia-2 (country-row "EE" "Estonia" 58.6 25.0 :own-lat 58.9 :own-lng 25.1 :user-name "Erin")
        latvia (country-row "LV" "Latvia" 56.9 24.6 :own-lat 57.0 :own-lng 24.1 :user-name "Frank")
        city-and-country (assoc (city-row 1 "Tartu" 58.38 26.72 :own-lat 58.3 :own-lng 26.7 :name "Grace")
                                :country-code "EE"
                                :country-name "Estonia"
                                :country-latitude 58.6
                                :country-longitude 25.0)
        result (result [estonia-1 estonia-2 latvia city-and-country] [])]
    (is (= [{:code "EE" :label "Estonia" :lat 58.6 :lng 25.0 :count 2}
            {:code "LV" :label "Latvia" :lat 56.9 :lng 24.6 :count 1}]
           (:countries result)))
    (is (= [1] (map :count (:cities result))))
    (is (= ["EE"] (map :country-code (:cities result))))
    (is (not (re-find #"Alice|Bob|Carol|Dave|Erin|Frank|Grace" (pr-str result))))))

(deftest users-without-a-city-or-country-are-not-plotted
  (let [lost {:city-id nil :city-name nil :city-latitude nil :city-longitude nil
              :country-code nil :country-name nil :country-latitude nil :country-longitude nil
              :latitude 12.34 :longitude 56.78 :name "Heidi"}
        result (result [lost] [])]
    (is (= [] (:cities result)))
    (is (= [] (:countries result)))))

(defn- conn-row
  [req-id req-lat req-lng req-last addr-id addr-lat addr-lng addr-last updated-at]
  {:requester-id req-id
   :requester-lat req-lat
   :requester-lng req-lng
   :requester-last-used-at req-last
   :addressee-id addr-id
   :addressee-lat addr-lat
   :addressee-lng addr-lng
   :addressee-last-used-at addr-last
   :updated-at updated-at})

(deftest connection-arcs-prioritize-online-recency-and-originate-from-later-user
  (let [same-spot (conn-row 1 59.44 24.75 9000 2 59.4405 24.7505 9500 9500)
        offline-pair (conn-row 3 58.38 26.72 1000 4 56.95 24.11 2000 1500)
        one-online (conn-row 5 60.17 24.94 3000 6 59.33 18.07 2500 2500)
        both-online (conn-row 7 52.52 13.40 4000 8 48.85 2.35 4500 4000)
        extra-1 (conn-row 9 40.71 -74.00 500 10 34.05 -118.24 600 600)
        extra-2 (conn-row 11 35.68 139.69 400 12 37.56 126.97 450 450)
        extra-3 (conn-row 13 51.50 -0.12 300 14 53.34 -6.26 350 350)
        arcs (:arcs (result [] [] (atom [])
                            {:connections [same-spot offline-pair one-online both-online
                                           extra-1 extra-2 extra-3]
                             :online-at {5 8000 7 9000 8 10000}}))]
    (is (= 5 (count arcs)))
    (is (every? #(= :connections (:set %)) arcs))
    (testing "both online with most recent connected-at comes first, originating from user 8"
      (let [first-arc (first arcs)]
        (is (= [48.85 2.35 52.52 13.40]
               [(:start-lat first-arc) (:start-lng first-arc)
                (:end-lat first-arc) (:end-lng first-arc)]))
        (is (= {:dark ["#38bdf8" "#a5f3fc"]
                :light ["#0284c7" "#38bdf8"]}
               (:color first-arc)))
        (is (number? (:animate-ms first-arc)))
        (is (number? (:dash-length first-arc)))
        (is (number? (:dash-gap first-arc)))
        (is (number? (:initial-gap first-arc)))
        (is (number? (:altitude first-arc)))
        (is (number? (:stroke first-arc)))))
    (testing "single online pair comes second, originating from online user 5"
      (let [second-arc (second arcs)]
        (is (= [60.17 24.94 59.33 18.07]
               [(:start-lat second-arc) (:start-lng second-arc)
                (:end-lat second-arc) (:end-lng second-arc)]))))
    (testing "offline pair falls back to last-used-at, originating from user 4"
      (let [third-arc (nth arcs 2)]
        (is (= [56.95 24.11 58.38 26.72]
               [(:start-lat third-arc) (:start-lng third-arc)
                (:end-lat third-arc) (:end-lng third-arc)]))))))

(defn- days
  [n]
  (.plusDays now n))

(defn- event-row
  [id title start end & {:keys [hidden? lat lng]}]
  {:id id
   :title title
   :start-time start
   :end-time end
   :latitude lat
   :longitude lng
   :hidden? (boolean hidden?)})

(deftest events-must-overlap-the-seven-day-window
  (let [crosses-start (event-row 1 "Crosses start" (days -10) (days -6) :lat 1.0 :lng 2.0)
        inside (event-row 2 "Inside" (days 2) (days 4) :lat 3.0 :lng 4.0)
        crosses-end (event-row 3 "Crosses end" (days 6) (days 9) :lat 5.0 :lng 6.0)
        after (event-row 4 "After" (days 8) nil :lat 7.0 :lng 8.0)
        ended (event-row 5 "Ended" (days -10) (days -8) :lat 9.0 :lng 10.0)]
    (is (= [1 2 3] (map :id (:events (result [] [crosses-start inside crosses-end after ended])))))))

(deftest events-without-an-end-time-use-their-start-time
  (let [start-only (event-row 10 "One day" (days 1) nil :lat 1.0 :lng 2.0)
        away (event-row 11 "Next year" (days 365) nil :lat 3.0 :lng 4.0)]
    (is (= [10] (map :id (:events (result [] [start-only away])))))))

(deftest the-window-widens-to-fourteen-days-when-fewer-than-three-events-qualify
  (let [inside (event-row 1 "Inside" (days 2) nil :lat 1.0 :lng 2.0)
        ten-days (event-row 2 "Ten days" (days 10) nil :lat 3.0 :lng 4.0)
        twelve-days (event-row 3 "Twelve days" (days 12) nil :lat 5.0 :lng 6.0)
        fifteen-days (event-row 4 "Fifteen days" (days 15) nil :lat 7.0 :lng 8.0)]
    (is (= [1 2 3] (map :id (:events (result [] [inside ten-days twelve-days fifteen-days])))))))

(deftest the-window-stays-at-seven-days-when-three-events-qualify
  (let [inside-1 (event-row 1 "Inside 1" (days 1) nil :lat 1.0 :lng 2.0)
        inside-2 (event-row 2 "Inside 2" (days 2) nil :lat 3.0 :lng 4.0)
        inside-3 (event-row 3 "Inside 3" (days 3) nil :lat 5.0 :lng 6.0)
        ten-days (event-row 4 "Ten days" (days 10) nil :lat 7.0 :lng 8.0)]
    (is (= [1 2 3] (map :id (:events (result [] [inside-1 inside-2 inside-3 ten-days])))))))

(deftest hidden-and-locationless-events-never-qualify
  (let [visible (event-row 1 "Visible" (days 1) (days 2) :lat 1.0 :lng 2.0)
        hidden (event-row 2 "Hidden" (days 1) nil :lat 3.0 :lng 4.0 :hidden? true)
        no-location (event-row 3 "Nowhere" (days 1) nil)]
    (is (= [{:id 1 :title "Visible" :lat 1.0 :lng 2.0
             :start-time (days 1) :end-time (days 2)}]
           (:events (result [] [visible hidden no-location]))))))

(deftest rsvp-arcs-originate-from-qualifying-events-and-filter-same-location
  (let [ev-1 (event-row 1 "Bitcoin Meetup" (days 1) nil :lat 59.44 :lng 24.75)
        ev-2 (event-row 2 "Too Far" (days 30) nil :lat 52.52 :lng 13.40)
        rsvps (concat
               [{:event-id 1 :user-id 10 :latitude 59.4402 :longitude 24.7501 :created-at 100}
                {:event-id 2 :user-id 11 :latitude 48.85 :longitude 2.35 :created-at 200}]
               (for [i (range 8)]
                 {:event-id 1 :user-id (+ 20 i) :latitude (+ 50.0 i) :longitude (+ 10.0 i) :created-at (+ 300 i)}))
        arcs (:arcs (result [] [ev-1 ev-2] (atom []) {:rsvps rsvps}))]
    (is (= 6 (count arcs)))
    (is (every? #(= :rsvps (:set %)) arcs))
    (is (every? #(and (= 59.44 (:start-lat %)) (= 24.75 (:start-lng %))) arcs))
    (is (= {:dark ["#f5c242" "#ffe2a6"]
            :light ["#d97706" "#b45309"]}
           (:color (first arcs))))))

(deftest group-arcs-pair-top-groups-in-hub-and-chain-up-to-six
  (let [groups [{:id 1 :name "G1" :latitude 59.44 :longitude 24.75 :member-count 50}
                {:id 2 :name "G2" :latitude 58.38 :longitude 26.72 :member-count 30}
                {:id 3 :name "G3" :latitude 56.95 :longitude 24.11 :member-count 20}
                {:id 4 :name "G4" :latitude 60.17 :longitude 24.94 :member-count 10}
                {:id 5 :name "G5" :latitude 59.33 :longitude 18.07 :member-count 5}]
        res (result [] [] (atom []) {:groups groups})
        arcs (:arcs res)]
    (is (= 6 (count arcs)))
    (is (every? #(= :groups (:set %)) arcs))
    (is (= {:dark ["#2dd4bf" "#34d399"]
            :light ["#0d9488" "#059669"]}
           (:color (first arcs))))
    (is (= [59.44 24.75 58.38 26.72]
           [(:start-lat (first arcs)) (:start-lng (first arcs))
            (:end-lat (first arcs)) (:end-lng (first arcs))]))
    (is (= 5 (count (:groups res))))
    (is (= {:id 1 :lat 59.44 :lng 24.75 :member-count 50}
           (first (:groups res)))))
  (is (= [] (:arcs (result [] [] (atom [])
                           {:groups [{:id 1 :name "Solo" :latitude 59.44 :longitude 24.75 :member-count 5}]})))))

(deftest the-repository-is-asked-for-the-widest-window
  (let [windows (atom [])]
    (run-use-case [] [] windows)
    (is (= [{:from (days -14) :to (days 14)}] @windows))))

(deftest connection-arcs-limit-online-priority-to-top-10-users
  (let [online-at (into {} (map (fn [i] [i (* i 1000)])) (range 1 12))
        conns (concat
               (for [i (range 2 7)]
                 {:requester-id i :requester-lat (double i) :requester-lng 10.0
                  :addressee-id (+ i 100) :addressee-lat (+ 50.0 i) :addressee-lng 20.0
                  :updated-at 100})
               [{:requester-id 1 :requester-lat 1.0 :requester-lng 10.0
                 :addressee-id 11 :addressee-lat 61.0 :addressee-lng 20.0
                 :updated-at 100}])
        arcs (:arcs (result [] [] (atom []) {:connections conns :online-at online-at}))]
    (is (= 5 (count arcs)))
    (is (not-any? #(= 1.0 (:start-lat %)) arcs))))




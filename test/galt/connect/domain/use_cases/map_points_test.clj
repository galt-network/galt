(ns galt.connect.domain.use-cases.map-points-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.connect.domain.map-points-repository :as repo]
   [galt.connect.domain.use-cases.map-points :as map-points])
  (:import
   (java.time LocalDateTime)))

(def ^:private now
  (LocalDateTime/of 2026 12 8 12 0))

(defrecord MemoryMapPointsRepository [user-rows event-rows windows]
  repo/MapPointsRepository
  (user-locations [_] user-rows)
  (events-around [_ window]
    (swap! windows conj window)
    event-rows))

(defn- run-use-case
  ([user-rows event-rows]
   (run-use-case user-rows event-rows (atom [])))
  ([user-rows event-rows windows]
   (map-points/map-points-use-case
    {:map-points-repo (->MemoryMapPointsRepository user-rows event-rows windows)
     :clock (constantly now)})))

(defn- result
  ([user-rows event-rows]
   (second (run-use-case user-rows event-rows)))
  ([user-rows event-rows windows]
   (second (run-use-case user-rows event-rows windows))))

(deftest empty-database-yields-nothing
  (is (= [:ok {:cities [] :countries [] :events [] :arcs []}]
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
    (is (not (re-find #"Alice|Bob|Carol|Dave|Erin|Frank|Grace" (pr-str result))))))

(deftest users-without-a-city-or-country-are-not-plotted
  (let [lost {:city-id nil :city-name nil :city-latitude nil :city-longitude nil
              :country-code nil :country-name nil :country-latitude nil :country-longitude nil
              :latitude 12.34 :longitude 56.78 :name "Heidi"}
        result (result [lost] [])]
    (is (= [] (:cities result)))
    (is (= [] (:countries result)))))

(defn- rows-for-city
  [city-id city-name lat lng count]
  (repeat count (city-row city-id city-name lat lng)))

(deftest arcs-run-from-the-largest-city-to-up-to-four-others
  (let [rows (concat (rows-for-city 1 "Tartu" 58.38 26.72 4)
                     (rows-for-city 2 "Tallinn" 59.44 24.75 3)
                     (rows-for-city 3 "Riga" 56.95 24.11 2)
                     (rows-for-city 4 "Vilnius" 54.69 25.28 1)
                     (rows-for-city 5 "Helsinki" 60.17 24.94 1)
                     (rows-for-city 6 "Stockholm" 59.33 18.07 1))
        arcs (:arcs (result rows []))]
    (is (= 4 (count arcs)))
    (is (every? #(and (= 58.38 (:start-lat %))
                      (= 26.72 (:start-lng %)))
                arcs))
    (is (= [[59.44 24.75] [56.95 24.11] [60.17 24.94] [59.33 18.07]]
           (map (juxt :end-lat :end-lng) arcs)))))

(deftest arcs-need-at-least-two-cities
  (is (= [] (:arcs (result (rows-for-city 1 "Tartu" 58.38 26.72 3) []))))
  (is (= [] (:arcs (result [(country-row "EE" "Estonia" 58.6 25.0)
                            (country-row "LV" "Latvia" 56.9 24.6)]
                           [])))))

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

(deftest the-repository-is-asked-for-the-widest-window
  (let [windows (atom [])]
    (run-use-case [] [] windows)
    (is (= [{:from (days -14) :to (days 14)}] @windows))))




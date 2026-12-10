(ns galt.connect.domain.use-cases.search-test
  (:require
    [clojure.test :refer [deftest is]]
    [galt.connect.adapters.memory-search-repository :as memory]
    [galt.connect.domain.use-cases.search :as search]
    [java-time.api :as jt]))

(def ^:private now
  (jt/local-date-time 2026 12 8 12 0))

(defn- event-hit
  [id title & {:as extra}]
  (merge {:type :event
          :id id
          :title title
          :description "Monthly gathering"
          :activity-at id
          :location-label "Zurich, CH"
          :publish-at (jt/minus now (jt/days 2))
          :start-time (jt/plus now (jt/days 1))
          :format "live"}
         extra))

(def ^:private mixed-hits
  [{:type :user :id 1 :title "Ada" :description "Engineer" :activity-at 4
    :location-label "Zurich, CH"}
   {:type :group :id 2 :title "Builders" :description "Make things" :activity-at 3
    :location-label "Zurich, CH"}
   (event-hit 3 "Bitcoin Meetup" :activity-at 2)
   {:type :user :id 4 :title "Bob" :description "Writer" :activity-at 1
    :location-label "Austin, TX"}])

(defn- run-search
  [{:keys [hits command deps]}]
  (search/search (merge {:search-repo (memory/new-memory-search-repository hits)
                         :clock (constantly now)}
                        deps)
                 command))

(defn- search-hits
  [hits command]
  (:hits (second (run-search {:hits hits :command command}))))

(deftest search-reports-hits-total-and-type-counts
  (let [[status result] (run-search {:hits mixed-hits :command {}})]
    (is (= :ok status))
    (is (= 4 (:total result)))
    (is (= {:user 2 :group 1 :event 1} (:counts result)))
    (is (= [4 3 2 1] (map :activity-at (:hits result))))))

(deftest empty-command-returns-users-groups-and-events
  (is (= #{:user :group :event}
         (set (map :type (search-hits mixed-hits {}))))))

(deftest type-counts-ignore-the-type-selection
  (let [result (second (run-search {:hits mixed-hits :command {:types #{:event}}}))]
    (is (= 1 (:total result)))
    (is (= [3] (map :id (:hits result))))
    (is (= {:user 2 :group 1 :event 1} (:counts result))
        "counts cover every type, not only the selected one")))

(deftest counts-are-zero-for-types-without-hits
  (let [result (second (run-search {:hits [(event-hit 3 "Bitcoin Meetup")] :command {}}))]
    (is (= {:user 0 :group 0 :event 1} (:counts result)))))

(def ^:private text-hits
  [{:type :user :id 3 :title "Ada" :description "Builds robots"
    :location-label "Zurich, CH" :activity-at 3}
   {:type :event :id 1 :title "Bitcoin Meetup" :description "Monthly gathering"
    :location-label "Austin, TX" :activity-at 2
    :publish-at (jt/minus now (jt/days 1))
    :start-time (jt/plus now (jt/days 2))}
   {:type :group :id 2 :title "Weekly Notes" :description "Writers corner"
    :location-label "Zurich, CH" :activity-at 1}])

(deftest query-matches-whole-words-in-any-order
  (is (= ["Bitcoin Meetup"] (map :title (search-hits text-hits {:query "meetup bitcoin"}))))
  (is (= ["Bitcoin Meetup"] (map :title (search-hits text-hits {:query "monthly meetup"})))))

(deftest query-matches-the-location-label
  (is (= ["Bitcoin Meetup"] (map :title (search-hits text-hits {:query "austin"}))))
  (is (= ["Ada" "Weekly Notes"]
         (map :title (search-hits text-hits {:query "zurich"}))))
  (is (= ["Bitcoin Meetup"] (map :title (search-hits text-hits {:query "austin tx"})))))

(deftest a-location-match-counts-as-a-body-match
  (let [hits [{:type :user :id 1 :title "Ada" :description "Engineer"
               :location-label "Zurich, CH" :activity-at 9}
              (event-hit 2 "Zurich Salon" :activity-at 1)]]
    (is (= ["Zurich Salon" "Ada"]
           (map :title (search-hits hits {:query "zurich"}))))))

(deftest query-matching-ignores-case
  (is (= ["Bitcoin Meetup"] (map :title (search-hits text-hits {:query "BITCOIN MEETUP"})))))

(deftest a-word-does-not-match-inside-another-word
  (is (empty? (search-hits text-hits {:query "bit"}))))

(deftest every-word-is-required
  (is (empty? (search-hits text-hits {:query "bitcoin robots"}))))

(deftest an-english-stem-matches-the-typed-word
  (is (= ["Bitcoin Meetup"] (map :title (search-hits text-hits {:query "meetups"})))))

(deftest a-title-match-ranks-above-a-newer-body-mention
  (let [hits [{:type :user :id 1 :title "Ada" :description "Talks about bitcoin"
               :location-label "Austin, TX" :activity-at 9}
              (event-hit 2 "Bitcoin Meetup" :activity-at 1)]]
    (is (= ["Bitcoin Meetup" "Ada"] (map :title (search-hits hits {:query "bitcoin"}))))))

(deftest activity-at-breaks-ties-when-a-query-is-present
  (let [hits [(event-hit 1 "Bitcoin A" :activity-at 1)
              (event-hit 2 "Bitcoin B" :activity-at 5)]]
    (is (= ["Bitcoin B" "Bitcoin A"] (map :title (search-hits hits {:query "bitcoin"}))))))

(deftest pages-continue-the-match-order
  (let [hits [(event-hit 1 "Bitcoin" :activity-at 1)
              (event-hit 2 "Warm" :description "Bitcoin news" :activity-at 5)
              (event-hit 3 "Cold" :description "Bitcoin talk" :activity-at 4)]
        page (fn [offset] (map :title (search-hits hits {:query "bitcoin" :limit 2 :offset offset})))]
    (is (= ["Bitcoin" "Warm"] (page 0)))
    (is (= ["Cold"] (page 2)))))

(deftest a-blank-or-punctuation-only-query-is-the-activity-feed
  (is (= [3 2 1] (map :activity-at (search-hits text-hits {:query "   "}))))
  (is (= [3 2 1] (map :activity-at (search-hits text-hits {:query "?!."})))))

(deftest a-matched-hit-has-a-match-tier-and-no-snippet
  (let [hit (first (search-hits text-hits {:query "gathering"}))]
    (is (= "Bitcoin Meetup" (:title hit)))
    (is (= :body (:match hit)))
    (is (nil? (:snippet hit))))
  (is (every? #(nil? (:snippet %)) (search-hits text-hits {}))))

(deftest types-drop-other-kinds
  (is (= #{:event} (set (map :type (search-hits mixed-hits {:types #{:event}}))))))

(deftest unselected-types-show-every-type
  (is (= #{:user :group :event}
         (set (map :type (search-hits mixed-hits {:types #{}}))))))

(deftest ranks-by-activity-at-descending
  (is (= [4 3 2 1] (map :activity-at (search-hits (reverse mixed-hits) {})))))

(deftest pages-after-rank
  (is (= [3 2] (map :activity-at (search-hits (reverse mixed-hits) {:offset 1 :limit 2})))))

(deftest deleted-users-are-excluded
  (let [hits [{:type :user :id 1 :title "Visible" :activity-at 2
               :location-label "Austin, TX"}
              {:type :user :id 2 :title "Removed" :activity-at 1
               :location-label "Austin, TX" :deleted? true}
              {:type :group :id 3 :title "Keeper" :activity-at 0
               :location-label "Austin, TX" :deleted? true}]]
    (is (= ["Visible" "Keeper"] (map :title (search-hits hits {}))))))

(deftest hidden-events-are-excluded
  (let [hits [(event-hit 1 "Visible Event")
              (event-hit 2 "Hidden Event" :hidden? true)]]
    (is (= ["Visible Event"] (map :title (search-hits hits {}))))))

(deftest unpublished-events-are-excluded
  (let [hits [(event-hit 1 "Published")
              (event-hit 2 "Draft" :publish-at (jt/plus now (jt/days 1)))]]
    (is (= ["Published"] (map :title (search-hits hits {}))))))

(deftest ended-events-are-excluded
  (let [hits [(event-hit 1 "Upcoming")
              (event-hit 2 "Started" :start-time (jt/minus now (jt/days 1)))
              (event-hit 3 "Ended" :start-time (jt/minus now (jt/days 2))
               :end-time (jt/minus now (jt/days 1)))
              (event-hit 4 "Running" :start-time (jt/minus now (jt/days 1))
               :end-time (jt/plus now (jt/days 1)))]]
    (is (= ["Running" "Upcoming"] (map :title (search-hits hits {}))))))

(deftest a-mistyped-user-name-still-returns-that-user
  (let [hits [{:type :user :id 1 :title "Rustaceans" :description "We meet to talk about code"
               :location-label "Austin, TX" :activity-at 1}
              (event-hit 2 "Bitcoin Meetup")]]
    (is (= ["Rustaceans"] (map :title (search-hits hits {:query "rustaceons"}))))))

(deftest a-mistyped-group-or-event-name-still-returns-that-hit
  (let [hits [{:type :group :id 1 :title "Weekly Notes" :description "Writers corner"
               :location-label "Austin, TX" :activity-at 1}
              (event-hit 2 "Bitcoin Meetup")]]
    (is (= ["Weekly Notes"] (map :title (search-hits hits {:query "weekley"}))))
    (is (= ["Bitcoin Meetup"] (map :title (search-hits hits {:query "bitcoinn"}))))))

(deftest a-different-word-is-not-a-typo
  (is (empty? (search-hits text-hits {:query "meeting"}))))

(deftest a-typo-in-a-description-or-location-does-not-satisfy-the-query
  (let [hits [(event-hit 1 "Bitcoin Meetup" :description "Monthly gathering"
                        :location-label "Austin, TX")]]
    (is (empty? (search-hits hits {:query "gatherring"})))
    (is (empty? (search-hits hits {:query "austinn"})))))

(deftest a-typo-can-satisfy-one-word-of-a-multi-word-query
  (let [hits [(event-hit 1 "Bitcoin Meetup")
              {:type :group :id 2 :title "Weekly Notes" :description "Writers corner"
               :location-label "Austin, TX" :activity-at 1}]]
    (is (= ["Bitcoin Meetup"] (map :title (search-hits hits {:query "bitcoinn meetup"}))))))

(deftest an-exact-name-with-punctuation-is-found
  (let [hits [{:type :user :id 1 :title "Jean-Luc" :description "Cyclist"
               :location-label "Zurich, CH" :activity-at 1}
              {:type :user :id 2 :title "Ada" :description "Engineer"
               :location-label "Zurich, CH" :activity-at 2}]]
    (is (= ["Jean-Luc"] (map :title (search-hits hits {:query "Jean-Luc"}))))))

(deftest an-exact-title-match-ranks-above-a-fuzzy-one
  (let [hits [{:type :group :id 1 :title "Rustaceans" :description "Code group"
               :location-label "Austin, TX" :activity-at 1}
              (event-hit 2 "Rustaceons" :activity-at 9)]]
    (is (= ["Rustaceans" "Rustaceons"] (map :title (search-hits hits {:query "rustaceans"}))))))

(deftest later-pages-keep-the-same-total-and-counts
  (let [hits (mapv #(event-hit % (str "Bitcoin " %) :activity-at %) (range 1 13))
        result (second (run-search {:hits hits
                                    :command {:query "bitcoin" :offset 10 :limit 10}}))]
    (is (= ["Bitcoin 2" "Bitcoin 1"] (map :title (:hits result))))
    (is (= 12 (:total result)))
    (is (= {:user 0 :group 0 :event 12} (:counts result)))))

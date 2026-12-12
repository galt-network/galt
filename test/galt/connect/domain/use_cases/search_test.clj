(ns galt.connect.domain.use-cases.search-test
  (:require
    [clojure.test :refer [deftest is]]
    [galt.connect.adapters.memory-search-repository :as memory]
    [galt.connect.domain.use-cases.search :as search]
    [java-time.api :as jt]))

(def ^:private now
  (jt/local-date-time 2026 12 8 12 0))

(defn- user-hit
  [id title & {:as extra}]
  (merge {:type :user
          :id id
          :title title
          :description "Engineer"
          :activity-at id
          :location-label "Zurich, CH"}
         extra))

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

(defn- run-labels
  [hits]
  (search/location-labels
   {:search-repo (memory/new-memory-search-repository hits)
    :clock (constantly now)}))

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

(deftest a-user-handle-matches-with-or-without-a-leading-at
  (let [hits [{:type :user :id 1 :title "Ada" :handle "SpotlessSource"
               :description "Engineer" :location-label "Zurich, CH" :activity-at 1}
              {:type :group :id 2 :title "Builders" :description "A local circle"
               :location-label "Zurich, CH" :activity-at 2}]]
    (doseq [query ["@SpotlessSource" "spotlesssource" "SPOTLESSSOURCE"]]
      (is (= ["Ada"] (map :title (search-hits hits {:query query}))) query))))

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

(deftest event-format-narrows-events-only
  (let [hits [{:type :user :id 1 :title "Ada" :activity-at 9
               :location-label "Zurich, CH"}
              {:type :group :id 2 :title "Builders" :activity-at 8
               :location-label "Austin, TX"}
              (event-hit 3 "Live Talk" :activity-at 7)
              (event-hit 4 "Remote Talk" :format "online" :activity-at 6)]]
    (is (= ["Ada" "Builders" "Remote Talk"]
           (map :title (search-hits hits {:event-format :online}))))
    (is (= ["Ada" "Builders" "Live Talk"]
           (map :title (search-hits hits {:event-format :live}))))))

(deftest a-location-keeps-exactly-the-hits-with-that-label
  (let [hits [{:type :user :id 1 :title "Ada" :activity-at 4
               :location-label "Zurich, CH"}
              {:type :group :id 2 :title "Builders" :activity-at 3
               :location-label "Austin, TX"}
              (event-hit 3 "Live Talk" :activity-at 2 :location-label "Zurich, CH")
              (event-hit 4 "Remote Talk" :activity-at 1 :format "online"
                         :location-label "Zurich, CH")]]
    (is (= ["Ada" "Live Talk" "Remote Talk"]
           (map :title (search-hits hits {:location-label "Zurich, CH"}))))
    (is (= ["Builders"]
           (map :title (search-hits hits {:location-label "Austin, TX"}))))))

(deftest counts-follow-the-search-event-format-and-location
  (let [hits [{:type :user :id 1 :title "Ada" :activity-at 4
               :location-label "Zurich, CH"}
              {:type :group :id 2 :title "Builders" :activity-at 3
               :location-label "Austin, TX"}
              (event-hit 3 "Live Talk" :activity-at 2 :location-label "Austin, TX")
              (event-hit 4 "Remote Talk" :activity-at 1 :format "online"
                         :location-label "Zurich, CH")]
        result (fn [command] (second (run-search {:hits hits :command command})))]
    (is (= {:user 1 :group 1 :event 1} (:counts (result {:event-format :online}))))
    (is (= {:user 0 :group 1 :event 1} (:counts (result {:location-label "Austin, TX"}))))
    (is (= {:user 0 :group 0 :event 1}
           (:counts (result {:query "talk" :event-format :online})))
        "the search text narrows the counts too")
    (is (= {:user 0 :group 0 :event 1}
           (:counts (result {:query "talk" :location-label "Zurich, CH"})))
        "the location narrows the counts too")))

(deftest location-labels-are-unique-sorted-and-listable
  (let [hits [(event-hit 1 "Zurich Salon" :location-label "Zurich, CH")
              {:type :user :id 2 :title "Ada" :location-label "Zurich, CH"}
              {:type :group :id 3 :title "Builders" :location-label "Austin, TX"}
              {:type :user :id 4 :title "Gone" :deleted? true
               :location-label "Berlin, DE"}
              (event-hit 5 "Hidden" :hidden? true :location-label "Tokyo, JP")
              (event-hit 6 "Draft" :publish-at (jt/plus now (jt/days 1))
                         :location-label "Paris, FR")
              (event-hit 7 "Ended" :start-time (jt/minus now (jt/days 2))
                         :end-time (jt/minus now (jt/days 1))
                         :location-label "Rome, IT")
              (event-hit 8 "Remote" :format "online" :location-label "Online")
              (event-hit 9 "Online Talk" :format "online" :location-label "Bern, CH")
              {:type :user :id 10 :title "No Place" :location-label ""}]]
    (is (= ["Austin, TX" "Bern, CH" "Zurich, CH"] (:labels (second (run-labels hits)))))))

(deftest relevance-is-the-default-sort
  (is (= [4 3 2 1] (map :activity-at (search-hits (reverse mixed-hits) {}))))
  (is (= [4 3 2 1] (map :activity-at (search-hits (reverse mixed-hits) {:sort :relevance})))))

(deftest time-sort-shows-soonest-events-then-newest-groups-and-users
  (let [hits [{:type :user :id 1 :title "Old User"
               :created-at (jt/local-date-time 2024 1 1 0 0) :activity-at 1}
              {:type :group :id 2 :title "New Group"
               :created-at (jt/local-date-time 2025 1 1 0 0) :activity-at 2}
              (event-hit 3 "Later Event" :start-time (jt/plus now (jt/days 10))
                         :activity-at 3)
              (event-hit 4 "Sooner Event" :start-time (jt/plus now (jt/days 2))
                         :activity-at 4)
              {:type :user :id 5 :title "New User"
               :created-at (jt/local-date-time 2026 1 1 0 0) :activity-at 5}]]
    (is (= ["Sooner Event" "Later Event" "New User" "New Group" "Old User"]
           (map :title (search-hits hits {:sort :time}))))))

(deftest location-sort-groups-by-label-then-name-and-puts-unlocated-hits-last
  (let [hits [{:type :user :id 1 :title "Zed" :location-label "Zurich, CH"
               :activity-at 1}
              {:type :group :id 2 :title "Alpha" :location-label "Zurich, CH"
               :activity-at 2}
              (event-hit 3 "Austin Event" :location-label "Austin, TX" :activity-at 3)
              {:type :user :id 4 :title "No Place" :location-label nil :activity-at 4}
              {:type :user :id 5 :title "Also No Place" :location-label ""
               :activity-at 5}]]
    (is (= ["Austin Event" "Alpha" "Zed" "Also No Place" "No Place"]
           (map :title (search-hits hits {:sort :location}))))))

(deftest popularity-sort-lists-the-biggest-groups-and-events-then-newest-users
  (let [hits [{:type :user :id 1 :title "Old User"
               :created-at (jt/local-date-time 2024 1 1 0 0) :activity-at 1}
              {:type :user :id 2 :title "New User"
               :created-at (jt/local-date-time 2026 1 1 0 0) :activity-at 2}
              (event-hit 3 "Small Event" :going 5 :activity-at 3)
              (event-hit 4 "Big Event" :going 20 :activity-at 4)
              {:type :group :id 5 :title "Big Group" :members 20 :activity-at 5}
              {:type :group :id 6 :title "Mid Group" :members 10 :activity-at 6}]]
    (is (= ["Big Group" "Big Event" "Mid Group" "Small Event"
            "New User" "Old User"]
           (map :title (search-hits hits {:sort :popularity}))))))

(deftest later-pages-keep-the-same-total-and-counts
  (let [hits (mapv #(event-hit % (str "Bitcoin " %) :activity-at %) (range 1 13))
        result (second (run-search {:hits hits
                                    :command {:query "bitcoin" :offset 10 :limit 10}}))]
    (is (= ["Bitcoin 2" "Bitcoin 1"] (map :title (:hits result))))
    (is (= 12 (:total result)))
    (is (= {:user 0 :group 0 :event 12} (:counts result)))))

(defn- located
  [hit lat lng]
  (assoc hit :location-latitude lat :location-longitude lng))

(deftest the-globe-gets-every-located-hit-not-only-the-loaded-page
  (let [hits (mapv #(located (event-hit % (str "Event " %) :activity-at %)
                              (+ 10 (/ % 10)) (+ 20 (/ % 10)))
                   (range 1 16))
        result (second (run-search {:hits hits :command {:limit 10 :offset 0}}))]
    (is (= 10 (count (:hits result))))
    (is (= 15 (count (get-in result [:globe :hits]))))
    (is (= 15 (get-in result [:globe :mapped])))
    (is (= 0 (get-in result [:globe :unmapped])))))

(deftest the-globe-leaves-out-hits-without-a-location
  (let [hits [(located (user-hit 1 "Ada") 47.37 8.54)
              (user-hit 2 "No Place")
              (located (event-hit 3 "Salon") 30.26 -97.74)]
        result (second (run-search {:hits hits :command {}}))]
    (is (= [3 1] (map :id (get-in result [:globe :hits]))))
    (is (= 2 (get-in result [:globe :mapped])))
    (is (= 1 (get-in result [:globe :unmapped])))))

(deftest the-globe-follows-the-filters-and-the-sort
  (let [hits [(located (user-hit 1 "Ada" :location-label "Zurich, CH") 47.37 8.54)
              (located (event-hit 2 "Zurich Live" :location-label "Zurich, CH"
                                  :start-time (jt/plus now (jt/days 1)))
                       47.38 8.55)
              (located (event-hit 3 "Zurich Online" :format "online"
                                  :location-label "Zurich, CH") 47.39 8.56)
              (located (event-hit 4 "Austin Online" :format "online"
                                  :location-label "Austin, TX") 30.26 -97.74)]
        result (second (run-search
                        {:hits hits
                         :command {:types #{:event}
                                   :event-format :online
                                   :location-label "Zurich, CH"
                                   :limit 1}}))]
    (is (= [3] (map :id (:hits result))))
    (is (= [3] (map :id (get-in result [:globe :hits]))))
    (is (= 1 (get-in result [:globe :mapped])))
    (is (= 0 (get-in result [:globe :unmapped])))))

(deftest the-globe-keeps-the-same-order-as-the-list
  (let [hits [(located (event-hit 1 "Later Event"
                                  :start-time (jt/plus now (jt/days 5))) 10 20)
              (located (event-hit 2 "Sooner Event"
                                  :start-time (jt/plus now (jt/days 1))) 11 21)]
        result (second (run-search {:hits hits :command {:sort :time}}))]
    (is (= [2 1] (map :id (get-in result [:globe :hits]))))))

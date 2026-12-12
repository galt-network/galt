(ns galt.connect.adapters.db-search-repository-test
  (:require
    [clojure.test :refer [deftest is]]
    [galt.connect.adapters.db-search-repository :as db-repo]
    [galt.connect.domain.search-repository :as repo]
    [galt.core.adapters.db-access :as db]
    [honey.sql :as sql]))

(defn- fake-db [rows]
  (reify db/DbAccess
    (query [_ _] rows)
    (query-one [_ _] (first rows))
    (in-transaction [_ cb] (cb (fn [_] rows)))))

(defn- formatted
  [command]
  (first (sql/format (db-repo/candidates-sql command))))

(deftest maps-rows-to-hits
  (let [id #uuid "01900000-0000-7000-8000-000000000001"
        ts (java.sql.Timestamp/valueOf "2026-01-02 15:00:00")
        rows [{:id id
               :type "user"
               :title "Ada"
               :description "Engineer"
               :activity_at ts
               :created_at ts
               :location_label "Zurich, CH"
               :location_latitude (bigdec "47.3769")
               :location_longitude (bigdec "8.5417")
               :image_key "public/ada.png"}]
        hits (repo/candidates (db-repo/new-db-search-repository (fake-db rows)) {})]
    (is (= 1 (count hits)))
    (is (= {:type :user
            :id id
            :title "Ada"
            :description "Engineer"
            :location-label "Zurich, CH"
            :location-latitude 47.3769
            :location-longitude 8.5417
            :image-key "public/ada.png"}
           (select-keys (first hits) [:type :id :title :description :location-label
                                      :location-latitude :location-longitude :image-key])))
    (is (= (.toLocalDateTime ts) (:activity-at (first hits))))
    (is (= (.toLocalDateTime ts) (:created-at (first hits))))
    (is (nil? (:snippet (first hits))))))

(deftest maps-qualified-event-row-to-hit
  (let [id #uuid "01900000-0000-7000-8000-000000000002"
        ts (java.sql.Timestamp/valueOf "2026-01-02 15:00:00")
        rows [{:events/id id
               :events/type "event"
               :events/title "Meetup"
               :events/description "Talk"
               :activity_at ts
               :events/start_time ts
               :events/publish_at ts
               :events/hidden false
               :events/format "online"
               :events/going 3
               :locations/location_label "Austin, TX"}]
        hits (repo/candidates (db-repo/new-db-search-repository (fake-db rows)) {:types #{:event}})]
    (is (= {:type :event :id id :title "Meetup" :description "Talk"
            :format "online" :going 3 :location-label "Austin, TX"}
           (select-keys (first hits) [:type :id :title :description :format :going :location-label])))))

(deftest empty-command-sql-unions-the-three-types-without-posts
  (let [sql (formatted {})]
    (is (re-find #"(?i)union all" sql))
    (is (re-find #"users" sql))
    (is (re-find #"groups" sql))
    (is (re-find #"events" sql))
    (is (not (re-find #"posts\.title" sql)))
    (is (not (re-find #"posts\.content" sql)))
    (is (not (re-find #"'post'" sql)))))

(deftest empty-types-sql-unions-all-types
  (let [sql (formatted {:types #{}})]
    (is (re-find #"(?i)union all" sql))
    (is (re-find #"FROM users" sql))
    (is (re-find #"FROM groups" sql))
    (is (re-find #"FROM events" sql))
    (is (not (re-find #"posts\.title" sql)))
    (is (not (re-find #"posts\.content" sql)))
    (is (not (re-find #"'post'" sql)))))

(defn- branches
  [q]
  (or (:union-all q) [q]))

(deftest activity-at-is-aggregated-in-every-branch
  (doseq [branch (branches (db-repo/candidates-sql {}))]
    (let [expr (first (keep (fn [[expr alias]] (when (= alias :activity_at) expr))
                            (:select branch)))]
      (is (vector? expr))
      (is (= :greatest (first expr))))))

(deftest deleted-users-are-excluded-in-sql
  (let [sql (formatted {:types #{:user}})]
    (is (re-find #"users.deleted_at IS NULL" sql))))

(deftest soft-deleted-groups-are-excluded-in-sql
  (let [sql (formatted {:types #{:group}})]
    (is (re-find #"groups.deleted_at IS NULL" sql))))

(deftest event-visibility-is-in-sql
  (let [sql (formatted {:types #{:event}})]
    (is (re-find #"events.hidden IS NOT TRUE" sql))
    (is (re-find #"events.publish_at <=" sql))
    (is (re-find #"COALESCE\(events.end_time, events.start_time\) >" sql))))

(deftest text-search-covers-title-description-and-location-label
  (let [sql (formatted {:query "zurich"})]
    (is (re-find #"(?i)to_tsvector" sql))
    (is (re-find #"(?i)plainto_tsquery" sql))
    (is (re-find #"@@" sql))
    (is (re-find #"users.name" sql))
    (is (re-find #"users.handle" sql))
    (is (re-find #"users.description" sql))
    (is (re-find #"locations.name" sql))
    (is (re-find #"', '" sql))
    (is (not (re-find #"(?i)ilike" sql)))))

(deftest user-handle-search-strips-a-leading-at
  (let [with-at (formatted {:types #{:user} :query "@SpotlessSource"})
        bare (formatted {:types #{:user} :query "SpotlessSource"})]
    (is (re-find #"users\.handle" with-at))
    (is (not (re-find #"@SpotlessSource" with-at)))
    (is (= bare with-at))))

(deftest a-query-does-not-ask-for-snippets
  (let [sql (formatted {:query "bitcoin"})]
    (is (re-find #"title_match" sql))
    (is (not (re-find #"(?i)ts_headline" sql)))
    (is (not (re-find #"snippet" sql)))))

(deftest typo-matching-compares-titles-only
  (let [sql (formatted {:types #{:user :event} :query "bitcoinn"})]
    (is (seq (re-seq #"<%" sql)))
    (is (= (count (re-seq #"<%" sql))
           (count (re-seq #"<%\s+(?:\(COALESCE\(users\.name|(?:users|groups|events)\.name)" sql))))))

(deftest a-short-word-is-not-matched-as-a-typo
  (let [sql (formatted {:query "bit"})]
    (is (not (re-find #"<%" sql)))
    (is (not (re-find #"typo_match" sql)))))

(deftest a-long-word-asks-for-a-typo-match
  (is (re-find #"typo_match" (formatted {:query "bitcoinn"}))))

(deftest a-stopword-only-query-asks-for-no-lexemes
  (is (re-find #"<> ''" (formatted {:query "the"}))))

(deftest a-hyphenated-name-keeps-its-hyphen
  (is (re-find #"'Jean-Luc'" (formatted {:query "Jean-Luc"}))))

(deftest member-and-going-counts-are-computed-in-sql
  (let [sql (formatted {})]
    (is (re-find #"group_memberships" sql))
    (is (re-find #"(?i)count\(\*\)" sql))
    (is (re-find #"event_rsvps" sql))
    (is (re-find #"(?i)sum\(1 \+ rs\.companions\)" sql))))

(deftest event-format-and-location-predicates
  (let [event-sql (formatted {:event-format :online})
        location-sql (formatted {:location-label "Zurich, CH"})]
    (is (= 1 (count (re-seq #"events\.type = \?" event-sql))))
    (is (not (re-find #"users.type" event-sql)))
    (is (not (re-find #"groups.type" event-sql)))
    (is (= 3 (count (re-seq #"END = \?" location-sql))))))

(deftest no-geo-or-date-range-predicates
  (let [sql (formatted {:query "bitcoin" :from (java.time.LocalDateTime/of 2026 1 1 0 0)
                        :to (java.time.LocalDateTime/of 2027 1 1 0 0)
                        :location {:lat 1.0 :lng 2.0 :radius-km 10}})]
    (is (not (re-find #"(?i)earth_distance" sql)))
    (is (not (re-find #"(?i)ll_to_earth" sql)))
    (is (not (re-find #"events.start_time >=" sql)))
    (is (not (re-find #"events.start_time <" sql)))))

(deftest union-columns-have-matching-types
  (let [sql (formatted {})]
    (is (not (re-find #"NULL AS TIMESTAMP\) AS (members|going|hidden|format)" sql)))
    (is (re-find #"NULL AS INTEGER\) AS members" sql))
    (is (re-find #"NULL AS INTEGER\) AS going" sql))
    (is (re-find #"NULL AS BOOLEAN\) AS hidden" sql))
    (is (re-find #"NULL AS TEXT\) AS format" sql))))

(deftest no-candidate-cap-before-ranking
  (is (not (re-find #"(?i)limit" (formatted {}))))
  (is (not (re-find #"(?i)limit" (formatted {:types #{:user}})))))

(deftest maps-typo-match-to-the-fuzzy-tier
  (let [row {:id #uuid "01900000-0000-7000-8000-000000000004"
             :type "user"
             :title "Rustaceans"
             :description "We meet"
             :activity_at (java.sql.Timestamp/valueOf "2026-01-02 15:00:00")
             :title_match false
             :typo_match true}
        hit (first (repo/candidates (db-repo/new-db-search-repository (fake-db [row])) {:query "rustaceons"}))]
    (is (= :title-fuzzy (:match hit)))))

(deftest location-labels-query-uses-the-listable-hits-in-alphabetical-order
  (let [sql (first (sql/format (db-repo/location-labels-sql
                                {:now (java.time.LocalDateTime/of 2026 12 8 12 0)})))]
    (is (re-find #"(?i)union all" sql))
    (is (re-find #"FROM users" sql))
    (is (re-find #"FROM groups" sql))
    (is (re-find #"FROM events" sql))
    (is (re-find #"users.deleted_at IS NULL" sql))
    (is (re-find #"groups.deleted_at IS NULL" sql))
    (is (re-find #"events.hidden IS NOT TRUE" sql))
    (is (re-find #"events.publish_at <=" sql))
    (is (re-find #"COALESCE\(events.end_time, events.start_time\) >" sql))
    (is (not (re-find #"events.type IS DISTINCT FROM 'online'" sql)))
    (is (re-find #"label <> 'Online'" sql))
    (is (re-find #"GROUP BY label" sql))
    (is (re-find #"ORDER BY LOWER\(label\) ASC, label ASC" sql))
    (is (not (re-find #"posts" sql)))))

(deftest location-labels-maps-the-query-rows
  (let [repository (db-repo/new-db-search-repository
                    (fake-db [{:label "Austin, TX"} {:label "Zurich, CH"}]))]
    (is (= ["Austin, TX" "Zurich, CH"]
           (repo/location-labels repository {})))))

(deftest candidate-sql-carries-the-columns-the-sorts-need
  (let [sql (formatted {})]
    (doseq [column ["activity_at" "created_at" "start_time" "location_label"
                    "locations.latitude" "locations.longitude"
                    "members" "going"]]
      (is (re-find (re-pattern column) sql) column))
    (is (not (re-find #"(?i)order by" sql))
        "the use case ranks every candidate after the query")))

(deftest a-hit-without-a-location-has-no-coordinates
  (let [row {:id #uuid "01900000-0000-7000-8000-000000000005"
             :type "event"
             :title "Remote"
             :description "Online"
             :activity_at (java.sql.Timestamp/valueOf "2026-01-02 15:00:00")
             :location_label nil
             :location_latitude nil
             :location_longitude nil}
        hit (first (repo/candidates (db-repo/new-db-search-repository (fake-db [row]))
                                    {:types #{:event}}))]
    (is (nil? (:location-latitude hit)))
    (is (nil? (:location-longitude hit)))))

(deftest maps-title-match-to-a-hit
  (let [row {:id #uuid "01900000-0000-7000-8000-000000000003"
             :type "user"
             :title "Bitcoin Meetup"
             :description "Monthly"
             :activity_at (java.sql.Timestamp/valueOf "2026-01-02 15:00:00")}
        run (fn [row]
              (first (repo/candidates (db-repo/new-db-search-repository (fake-db [row]))
                                      {:query "bitcoin"})))]
    (is (= :title (:match (run (assoc row :title_match true)))))
    (is (= :body (:match (run (assoc row :title_match false)))))))

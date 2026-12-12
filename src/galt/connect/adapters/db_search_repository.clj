(ns galt.connect.adapters.db-search-repository
  (:require
   [clojure.string :as str]
   [galt.connect.domain.search-repository :as repo]
   [galt.core.adapters.db-access :as db]
   [galt.core.adapters.db-result-transformations :refer [->local-date-time without-namespace]]
   [galt.events.adapters.rsvp-sql :as rsvp-sql]
   [honey.sql :as sql]))

(def ^:private ts-match (keyword "@@"))
(def ^:private word-similar (keyword "<%"))

;; honey.sql has no built-in operator for Postgres text search @@ or trigram <% .
(sql/register-op! ts-match)
(sql/register-op! word-similar)

(def ^:private typo-min-length 5)

;; shortcut: a fixed minimum word length stands in for pg_trgm's word_similarity
;; threshold; align both if a real corpus shows them disagreeing.
(defn- typo-word?
  [word]
  (>= (count word) typo-min-length))

(def all-types #{:user :group :event})

(defn- ->ldt [v]
  (when v (->local-date-time v)))

(defn- row->hit
  [row]
  (let [row (update-keys row without-namespace)]
    (cond-> {:type (keyword (:type row))
             :id (:id row)
             :title (:title row)
             :description (:description row)
             :activity-at (or (->ldt (:activity_at row)) (:activity_at row))
             :created-at (->ldt (:created_at row))
             :start-time (->ldt (:start_time row))
             :end-time (->ldt (:end_time row))
             :publish-at (->ldt (:publish_at row))
             :hidden? (boolean (:hidden row))
             :format (:format row)
             :location-label (:location_label row)
             :location-latitude (some-> (:location_latitude row) double)
             :location-longitude (some-> (:location_longitude row) double)
             :image-key (:image_key row)
             :members (some-> (:members row) long)
             :going (some-> (:going row) long)}
      (some? (:title_match row)) (assoc :match (cond (:title_match row) :title
                                                      (:typo_match row) :title-fuzzy
                                                      :else :body)))))

(defn- doc-text
  [& cols]
  (into [:||] (interpose [:inline " "] (map #(vector :coalesce % [:inline ""]) cols))))

(defn- ts-doc
  [& cols]
  [:to_tsvector [:inline "english"] (apply doc-text cols)])

(defn- query-text
  [query]
  (str/replace (str query) #"^\s*@" ""))

(defn- ts-query
  [query]
  [:plainto_tsquery [:inline "english"] [:inline (query-text query)]])

(defn- query-words
  [query]
  (->> (str/split (query-text query) #"\s+")
       (remove str/blank?)))

(defn- word-where
  [title-col body-cols word]
  (cond-> [[ts-match (apply ts-doc body-cols) (ts-query word)]
           [:= [:cast (ts-query word) :text] [:inline ""]]]
    (typo-word? word) (conj [word-similar [:inline word] title-col])))

(defn- text-where
  [title-col body-cols query]
  (when-let [words (seq (query-words query))]
    (into [:and [:<> [:cast (ts-query (str/join " " words)) :text] [:inline ""]]]
          (map #(into [:or] (word-where title-col body-cols %)) words))))

(defn- query-selects
  [title-col query]
  (when-let [words (seq (query-words query))]
    (into [[[ts-match (ts-doc title-col) (ts-query (str/join " " words))] :title_match]]
          (when (some typo-word? words)
            [[(into [:or] (map #(vector word-similar [:inline %] title-col)
                               (filter typo-word? words)))
              :typo_match]]))))

(defn- location-label-expr
  []
  [:case [:is-not [:btrim :locations.country_code] nil]
   [:|| [:coalesce :locations.name [:inline ""]] [:inline ", "] [:btrim :locations.country_code]]
   :else [:coalesce :locations.name [:inline ""]]])

(defn- location-where
  [label]
  (when label [:= (location-label-expr) label]))

(defn- event-format-where
  [event-format]
  (when (contains? #{:live :online} event-format)
    [:= :events.type (name event-format)]))

(defn- group-members-count
  []
  {:select [[[:count :*] :members]]
   :from [[:group_memberships :gm]]
   :where [:= :gm.group_id :groups.id]})

(defn- event-going-count
  []
  {:select [[(rsvp-sql/going-count-expression :rs.companions) :going]]
   :from [[:event_rsvps :rs]]
   :where [:= :rs.event_id :events.id]})

(def nil-ts [:cast [:inline nil] :timestamp])
(def nil-bool [:cast [:inline nil] :boolean])
(def nil-text [:cast [:inline nil] :text])
(def nil-int [:cast [:inline nil] :integer])

(defn- with-where
  [q & clauses]
  (let [xs (remove nil? clauses)]
    (if (seq xs)
      (assoc q :where (into [:and] xs))
      q)))

(defn- greatest-of
  [created & extras]
  (into [:greatest created]
        (map (fn [expr] [:coalesce expr created]) extras)))

(defn- flat-joins
  [pairs]
  (vec (mapcat identity pairs)))

;; shortcut: activity_at is aggregated per search instead of stored, move to a
;; stored column if users/comments/events outgrow these grouped scans.
(defn- latest-created
  [{:keys [key created from joins where]}]
  (cond-> {:select [[key :key] [[:max created] :latest]]
           :from [from]
           :group-by [key]}
    (seq joins) (assoc :join (flat-joins joins))
    where (assoc :where where)))

(defn- with-joins
  [q & pairs]
  (assoc q :left-join (flat-joins pairs)))

(defn- user-title
  []
  (doc-text :users.name :users.handle))

(defn- user-q
  [{:keys [query location-label]}]
  (-> {:select (into [[:users.id :id]
                      [[:inline "user"] :type]
                      [:users.name :title]
                      [:users.description :description]
                      [(greatest-of
                        :users.created_at
                        :user_events.latest
                        :user_comments.latest)
                       :activity_at]
                      [:users.created_at :created_at]
                      [:users.avatar :image_key]
                      [(location-label-expr) :location_label]
                      [:locations.latitude :location_latitude]
                      [:locations.longitude :location_longitude]
                      [nil-ts :start_time]
                      [nil-ts :end_time]
                      [nil-ts :publish_at]
                      [nil-bool :hidden]
                      [nil-text :format]
                      [nil-int :members]
                      [nil-int :going]]
                     (query-selects (user-title) query))
       :from [:users]}
      (with-joins
        [:locations [:= :locations.id :users.location_id]]
        [[(latest-created {:key :author_id :created :created_at :from :events})
          :user_events]
         [:= :user_events.key :users.id]]
        [[(latest-created {:key :author_id :created :created_at :from :comments})
          :user_comments]
         [:= :user_comments.key :users.id]])
      (with-where
        [:is :users.deleted_at nil]
        (text-where (user-title) [:users.name :users.handle :users.description
                                  (location-label-expr)] query)
        (location-where location-label))))

(defn- group-q
  [{:keys [query location-label]}]
  (-> {:select (into [[:groups.id :id]
                      [[:inline "group"] :type]
                      [:groups.name :title]
                      [:groups.description :description]
                      [(greatest-of
                        :groups.created_at
                        :group_events.latest
                        :group_posts.latest
                        :group_event_comments.latest
                        :group_post_comments.latest)
                       :activity_at]
                      [:groups.created_at :created_at]
                      [:groups.avatar :image_key]
                      [(location-label-expr) :location_label]
                      [:locations.latitude :location_latitude]
                      [:locations.longitude :location_longitude]
                      [nil-ts :start_time]
                      [nil-ts :end_time]
                      [nil-ts :publish_at]
                      [nil-bool :hidden]
                      [nil-text :format]
                      [(group-members-count) :members]
                      [nil-int :going]]
                     (query-selects :groups.name query))
       :from [:groups]}
      (with-joins
        [:locations [:= :locations.id :groups.location_id]]
        [[(latest-created {:key :group_id :created :created_at :from :events})
          :group_events]
         [:= :group_events.key :groups.id]]
        [[(latest-created {:key :target_id :created :created_at :from :posts
                           :where [:= :target_type "group"]})
          :group_posts]
         [:= :group_posts.key :groups.id]]
        [[(latest-created {:key :events.group_id :created :comments.created_at
                           :from :event_comments
                           :joins [[:comments [:= :comments.id :event_comments.comment_id]]
                                   [:events [:= :events.id :event_comments.event_id]]]})
          :group_event_comments]
         [:= :group_event_comments.key :groups.id]]
        [[(latest-created {:key :posts.target_id :created :comments.created_at
                           :from :post_comments
                           :joins [[:comments [:= :comments.id :post_comments.comment_id]]
                                   [:posts [:= :posts.id :post_comments.post_id]]]
                           :where [:= :posts.target_type "group"]})
          :group_post_comments]
         [:= :group_post_comments.key :groups.id]])
      (with-where
        [:is :groups.deleted_at nil]
        (text-where :groups.name [:groups.name :groups.description (location-label-expr)] query)
        (location-where location-label))))

(defn- event-q
  [{:keys [query now event-format location-label]}]
  (-> {:select (into [[:events.id :id]
                      [[:inline "event"] :type]
                      [:events.name :title]
                      [:events.description :description]
                      [(greatest-of
                        :events.created_at
                        :event_comment_activity.latest)
                       :activity_at]
                      [:events.created_at :created_at]
                      [:events.picture :image_key]
                      [(location-label-expr) :location_label]
                      [:locations.latitude :location_latitude]
                      [:locations.longitude :location_longitude]
                      [:events.start_time :start_time]
                      [:events.end_time :end_time]
                      [:events.publish_at :publish_at]
                      [:events.hidden :hidden]
                      [:events.type :format]
                      [nil-int :members]
                      [(event-going-count) :going]]
                     (query-selects :events.name query))
       :from [:events]}
      (with-joins
        [:locations [:= :locations.id :events.location_id]]
        [[(latest-created {:key :event_comments.event_id :created :comments.created_at
                           :from :event_comments
                           :joins [[:comments [:= :comments.id :event_comments.comment_id]]]})
          :event_comment_activity]
         [:= :event_comment_activity.key :events.id]])
      (with-where
        [:is-not :events.hidden true]
        [:or [:<= :events.publish_at now] [:is :events.publish_at nil]]
        [:> [:coalesce :events.end_time :events.start_time] now]
        (text-where :events.name [:events.name :events.description (location-label-expr)] query)
        (event-format-where event-format)
        (location-where location-label))))

(defn- label-branch
  [table where]
  (cond-> {:select [[(location-label-expr) :label]]
           :from [table]
           :join [:locations [:= :locations.id
                              (keyword (str (name table) ".location_id"))]]}
    where (assoc :where where)))

(defn location-labels-sql
  [{:keys [now]}]
  (let [now (or now (java.time.LocalDateTime/now))]
    {:select [[:label :label]]
     :from [[{:union-all
              [(label-branch :users [:is :users.deleted_at nil])
               (label-branch :groups [:is :groups.deleted_at nil])
               (label-branch :events
                             [:and
                              [:is-not :events.hidden true]
                              [:or [:<= :events.publish_at now] [:is :events.publish_at nil]]
                              [:> [:coalesce :events.end_time :events.start_time] now]])]}
             :labels]]
     :where [:and
             [:<> :label [:inline ""]]
             [:<> :label [:inline "Online"]]]
     :group-by [:label]
     :order-by [[[:lower :label] :asc] [:label :asc]]}))

;; shortcut: every candidate comes back and is ranked in memory, so a broad
;; query scans the whole table; add a cap or a ranked index if these outgrow it.
(defn candidates-sql
  [{:keys [types now] :as command}]
  (let [wanted (if (seq types) types all-types)
        command (assoc command :now (or now (java.time.LocalDateTime/now)))
        branches (cond-> []
                   (wanted :user) (conj (user-q command))
                   (wanted :group) (conj (group-q command))
                   (wanted :event) (conj (event-q command)))]
    (if (= 1 (count branches))
      (first branches)
      {:union-all branches})))

(defrecord DbSearchRepository [db-access]
  repo/SearchRepository
  (candidates [_ command]
    (->> (candidates-sql command)
         (db/query db-access)
         (map row->hit)))
  (location-labels [_ command]
    (->> (location-labels-sql command)
         (db/query db-access)
         (map #(-> % (update-keys without-namespace) :label)))))

(defn new-db-search-repository
  [db-access]
  (DbSearchRepository. db-access))

(comment
  ; Output database connection parameters for the running system
  (require 'galt.main)
  (let [ds (get-in @galt.main/running-system
                   [:donut.system/instances :storage :db])]
    {:url      (.getJdbcUrl ds)
     :user     (.getUsername ds)
     :password (.getPassword ds)}))

(ns galt.events.adapters.db-event-repository
  (:require
    [galt.core.adapters.db-access :refer [query query-one]]
    [honey.sql.helpers :refer [where]]
    [galt.core.adapters.db-result-transformations :as db-transform :refer [transform-row defaults plain-row]]
    [galt.events.adapters.rsvp-sql :as rsvp-sql]
    [galt.events.domain.event-repository :as er :refer [EventRepository]]))

(def event-spec
  {:events/id defaults
   :events/name defaults
   :events/description defaults
   :events/author_id defaults
   :users/author defaults
   :users/author_avatar defaults
   :users/author_handle defaults
   :events/group_id defaults
   :events/location_id defaults
   :events/picture defaults
   :events/join_url defaults
   :events/comment_policy defaults
   :events/type defaults
   :events/hidden defaults
   :events/start_time db-transform/default-datetime
   :events/end_time db-transform/default-datetime
   :events/publish_at db-transform/default-datetime
   :events/created_at db-transform/default-datetime})

(def rsvp-spec
  {:id defaults
   :event-id defaults
   :user-id defaults
   :companions defaults
   :created-at db-transform/default-datetime
   :updated-at db-transform/default-datetime})

(defn- row->rsvp
  [row]
  (some->> row
           plain-row
           (transform-row rsvp-spec ,,,)))

(defn save-rsvp-sql
  [{:keys [event-id user-id companions]}]
  {:insert-into [:event_rsvps]
   :values [{:event-id event-id
             :user-id user-id
             :companions companions}]
   :on-conflict [:event-id :user-id]
   :do-update-set {:companions companions
                   :updated-at [:raw "current_timestamp"]}
   :returning [:*]})

(defn cancel-rsvp-sql
  [event-id user-id]
  {:delete-from [:event_rsvps]
   :where [:and
           [:= :event-id event-id]
           [:= :user-id user-id]]})

(defn find-rsvp-sql
  [event-id user-id]
  {:select [:*]
   :from [:event_rsvps]
   :where [:and
           [:= :event-id event-id]
           [:= :user-id user-id]]
   :limit 1})

(defn going-count-sql
  [event-id]
  {:select [[(rsvp-sql/going-count-expression :companions) :going]]
   :from [:event_rsvps]
   :where [:= :event-id event-id]})

(defn add-event-sql
  [event]
  {:insert-into [:events]
   :values [event]
   :returning [:*]})

(defn update-event-sql
  [event-id attrs]
  {:update [:events]
   :set attrs
   :where [:= :id event-id]
   :returning [:*]})

(defrecord DbEventRepository [db-access]
  EventRepository

  (add-event [_ event]
    (some->> (add-event-sql event)
             (query-one db-access ,,,)
             (transform-row event-spec ,,,)))

  (get-event [_ event-id]
    (some->> {:select [:*] :from [:events] :where [:= :id event-id]}
             (query-one db-access ,,,)
             (transform-row event-spec ,,,)))

  (update-event [_ event-id attrs]
    (some->> (update-event-sql event-id attrs)
             (query-one db-access ,,,)
             (transform-row event-spec ,,,)))

  (delete-event [_ _event-id])

  (save-rsvp [_ rsvp]
    (->> (save-rsvp-sql rsvp)
         (query-one db-access ,,,)
         row->rsvp))

  (cancel-rsvp [_ event-id user-id]
    (query-one db-access (cancel-rsvp-sql event-id user-id)))

  (find-rsvp [_ event-id user-id]
    (->> (find-rsvp-sql event-id user-id)
         (query-one db-access ,,,)
         row->rsvp))

  (count-going [_ event-id]
    (long (or (some-> (query-one db-access (going-count-sql event-id))
                      plain-row
                      :going)
              0)))

  (list-events [_ {:keys [group-id author-id from-date to-date offset limit type]
                      :or {limit 10 offset 0}}]
    (let [base-query {:select [:events.*
                              [:users.name :author]
                              [:users.avatar :author-avatar]
                              [:users.id :author-id]
                              [:users.handle :author-handle]]
                     :from [:events]
                     :join [:users [:= :users.id :events.author-id]]
                     :where [:and [:= 1 1]]
                     :order-by [:events.start-time]
                     :limit limit
                     :offset offset}
          final-query (cond-> base-query
                        type (where [:= :events.type type])
                        group-id (where [:= :group-id group-id])
                        author-id (where [:= :events.author-id author-id])
                        from-date (where [:>= :events.start-time from-date])
                        to-date (where [:<= :events.start-time to-date]))]
      (->> (query db-access final-query)
           (map #(transform-row event-spec %) ,,,)))))

(def dba (atom nil))
(defn new-db-event-repository
  [db-access]
  (reset! dba db-access)
  (DbEventRepository. db-access))

(comment
  (require '[galt.core.adapters.time-helpers :as th])
  (map :name (er/list-events (DbEventRepository. @dba) {:limit 20
                                                        :from-date (first (th/period-range :this-week))
                                                        :to-date (second (th/period-range :this-week))}))
  )

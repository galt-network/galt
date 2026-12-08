(ns galt.events.adapters.db-event-repository
  (:require
    [galt.core.adapters.db-access :refer [query query-one]]
    [honey.sql.helpers :refer [where limit]]
    [galt.core.adapters.db-result-transformations :as db-transform :refer [transform-row defaults]]
    [galt.events.domain.event-repository :as er :refer [EventRepository]]))

(def event-spec
  {:events/id defaults
   :events/name defaults
   :events/description defaults
   :events/author_id defaults
   :users/author defaults
   :users/author_avatar defaults
   :events/group_id defaults
   :events/location_id defaults
   :events/comment_policy defaults
   :events/type defaults
   :events/hidden defaults
   :events/start_time db-transform/default-datetime
   :events/end_time db-transform/default-datetime
   :events/publish_at db-transform/default-datetime
   :events/created_at db-transform/default-datetime})

(defrecord DbEventRepository [db-access]
  EventRepository

  (add-event [_ event]
    (->> {:insert-into [:events] :values [event]}
         (query-one db-access)))

  (get-event [_ event-id]
    (some->> {:select [:*] :from [:events] :where [:= :id event-id]}
             (query-one db-access ,,,)
             (transform-row event-spec ,,,)))

  (update-event [_ _event-id _attrs])

  (delete-event [_ _event-id])

  (rsvp-event [_ _event-id _user-id])

  (list-events [_ {:keys [group-id author-id from-date to-date offset limit type]
                      :or {limit 10 offset 0}}]
    (let [base-query {:select [:events.*
                              [:users.name :author]
                              [:users.avatar :author-avatar]
                              [:users.id :author-id]
                              [:users.slug :author-slug]]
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
           (map #(transform-row event-spec %) ,,,))))

  (count-events [_]
    (->> {:select [[:%count.*]] :from [:events]}
         (query db-access ,,,)
         (first ,,,)
         :count))

  (list-recent-events [_ {:keys [limit] :or {limit 5}}]
    (->> {:select [:events.*
                   [:users.name :author]
                   [:users.avatar :author-avatar]
                   [:users.id :author-id]
                   [:users.slug :author-slug]]
          :from [:events]
          :join [:users [:= :users.id :events.author-id]]
          :where [:= :events.hidden false]
          :order-by [[:events.created-at :desc]]
          :limit limit}
         (query db-access ,,,)
         (map #(transform-row event-spec %) ,,,))))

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

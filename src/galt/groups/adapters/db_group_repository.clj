(ns galt.groups.adapters.db-group-repository
  (:require
    [honey.sql.helpers :refer [where]]
    [galt.groups.domain.group-repository :as gr :refer [GroupRepository]]
    [galt.core.adapters.db-access :as db-access :refer [in-transaction]]
    [galt.groups.domain.entities.group :refer [map->Group]]
    [galt.users.adapters.db-user-repository :refer [row->user]]
    [galt.core.adapters.db-result-transformations :refer [transform-row defaults ->local-date-time]]
    [galt.groups.domain.entities.group-membership :refer [map->GroupMembership]])
  )


(def group-spec
  {:groups/id defaults
   :groups/name defaults
   :groups/description defaults
   :groups/avatar defaults
   :groups/created_at [(first defaults) ->local-date-time]
   :groups/location_id defaults})

(def group-membership-spec
  {:group_memberships/user_id defaults
   :group_memberships/group_id defaults
   :group_memberships/role [(first defaults) keyword]})

(defrecord DbGroupRepository [db-access]
  GroupRepository
  (add-group [_ founder-id group]
    (in-transaction
      db-access
      (fn [query]
        (query {:insert-into [:groups]
                :values [group]})
        (query {:insert-into [:group_memberships]
                :columns [:group_id :user_id :role]
                :values [[(:id group) founder-id "founder"]]})
        (->> {:select [:*] :from [:groups] :where [:= :id (:id group)]}
            query
            first
            (transform-row group-spec)
            map->Group))))

  (find-group-by-id [_ id]
    (->> {:select [:*] :from [:groups] :where [:= :id id] :limit 1}
         (db-access/query db-access ,,,)
         (first ,,,)
         (transform-row group-spec ,,,)
         (map->Group ,,,)))

  (update-group [_ group]
    (db-access/query db-access {:update [:groups]
                      :set group
                      :where [:= :id (:id group)]}))

  (add-user-to-group [_ group-id user-id role]
    (db-access/query db-access {:insert-into [:group-memberships]
                      :columns [:group_id :user_id :role]
                      :values [[group-id user-id role]]}))

  (find-groups-by-user [_ user-id]
    (->> {:select [:groups.*]
          :from [:groups]
          :join [:group_memberships [:= :groups.id :group_memberships.group_id]]
          :where [:= :group_memberships.user_id user-id]}
         (db-access/query db-access ,,,)
         (map #(transform-row group-spec %) ,,,)
         (map map->Group)))

  (list-users [_ group-id {:keys [limit]}]
    (let [sql {:select [:users.*]
               :from [:users]
               :join [:group_memberships [:and
                                          [:= :group_memberships/group_id group-id]
                                          [:= :users/id :group_memberships/user_id]]]}]
      (->> (db-access/query db-access
                  (cond-> sql
                    limit (assoc ,,, :limit limit)))
           (map row->user))))

  (list-groups [_ {:keys [query name founder-id user-id limit offset] :or {limit 10 offset 0}}]
    (let [base-q {:select-distinct-on [[:groups.id] :groups.*]
                  :from [:groups]
                  :join [:group_memberships [:= :group_memberships.group_id :groups.id]]
                  :where [:and [:= 1 1]]
                  :order-by [:groups.id :groups.created_at]
                  :limit limit
                  :offset offset}
          final-q (cond-> base-q
                    query (where [:ilike :groups.name (str "%" query "%")])
                    name (where [:= :groups.name name])
                    founder-id (where [:and [:= :user_id founder-id] [:= :role "founder"]])
                    user-id (where [:= :user_id user-id]))]
      (->> (db-access/query db-access final-q)
           (map #(transform-row group-spec %) ,,,)
           (map map->Group ,,,))))

  (find-membership-by-user [_ group-id user-id]
    (->> {:select [:group_memberships.*]
          :from [:group_memberships]
          :where [:and [:= :group_id group-id] [:= :user_id user-id]]}
         (db-access/query db-access ,,,)
         (first ,,,)
         (transform-row group-membership-spec ,,,)
         (map->GroupMembership ,,,)))

  (count-groups [_]
    (->> {:select [[:%count.*]] :from [:groups]}
         (db-access/query db-access ,,,)
         (first ,,,)
         :count))

  (list-recent-groups [_ {:keys [limit] :or {limit 5}}]
    (->> {:select [:*] :from [:groups]
          :order-by [[:created-at :desc]]
          :limit limit}
         (db-access/query db-access ,,,)
         (map #(transform-row group-spec %) ,,,)
         (map map->Group ,,,)))

  (delete-group [_ group-id]
    (db-access/query db-access {:delete-from [:groups]
                      :where [:= :id group-id]})))

(def last-db (atom nil))

(defn new-group-repository [db-access]
  (reset! last-db (DbGroupRepository. db-access))
  (DbGroupRepository. db-access))

(comment
  (gr/find-group-by-id @last-db (parse-uuid "0199020b-2203-70a6-a6fe-9975337fa679"))
  (gr/find-membership-by-user @last-db (parse-uuid "0199020b-2203-70a6-a6fe-9975337fa679") (parse-uuid "4f62d3a0-0690-496a-9c43-a3f2561e51f6")))

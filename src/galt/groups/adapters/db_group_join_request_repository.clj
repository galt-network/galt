(ns galt.groups.adapters.db-group-join-request-repository
  (:require
    [galt.core.adapters.db-access :as db-access]
    [galt.core.adapters.db-result-transformations :refer [defaults ->local-date-time
                                                          transform-row]]
    [galt.groups.domain.entities.group-join-request :refer [map->GroupJoinRequest]]
    [galt.groups.domain.group-join-request-repository :refer [GroupJoinRequestRepository]]))

(def join-request-spec
  {:group_join_requests/group_id defaults
   :group_join_requests/user_id defaults
   :group_join_requests/created_at [(first defaults) ->local-date-time]})

(defn- row->join-request
  [row]
  (some->> row
           (transform-row join-request-spec)
           map->GroupJoinRequest))

(defn- row->requester
  [row]
  {:id (:users/id row)
   :name (:users/name row)
   :handle (:users/handle row)
   :avatar (:users/avatar row)
   :requested-at (some-> (:requested_at row) ->local-date-time)})

(defrecord DbGroupJoinRequestRepository [db-access]
  GroupJoinRequestRepository
  (add-join-request [_ group-id user-id]
    (->> {:insert-into [:group_join_requests]
          :columns [:group_id :user_id]
          :values [[group-id user-id]]
          :on-conflict [:group_id :user_id]
          :do-nothing true
          :returning [:*]}
         (db-access/query-one db-access ,,,)
         row->join-request))

  (find-join-request [_ group-id user-id]
    (->> {:select [:*]
          :from [:group_join_requests]
          :where [:and
                  [:= :group_id group-id]
                  [:= :user_id user-id]]
          :limit 1}
         (db-access/query-one db-access ,,,)
         row->join-request))

  (delete-join-request [_ group-id user-id]
    (db-access/query db-access {:delete-from [:group_join_requests]
                                :where [:and
                                        [:= :group_id group-id]
                                        [:= :user_id user-id]]}))

  (list-join-requests [_ group-id]
    (->> {:select [[:users.id :id]
                   [:users.name :name]
                   [:users.handle :handle]
                   [:users.avatar :avatar]
                   [:group_join_requests.created_at :requested_at]]
          :from [[:group_join_requests :group_join_requests]]
          :join [[:users :users]
                 [:= :users.id :group_join_requests.user_id]]
          :where [:= :group_join_requests.group_id group-id]
          :order-by [[:group_join_requests.created_at :asc]
                     [:users.id :asc]]}
         (db-access/query db-access ,,,)
         (mapv row->requester))))

(defn new-group-join-request-repository
  [db-access]
  (DbGroupJoinRequestRepository. db-access))

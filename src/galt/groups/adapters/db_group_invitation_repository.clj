(ns galt.groups.adapters.db-group-invitation-repository
  (:require
    [galt.core.adapters.db-access :as db-access]
    [galt.core.adapters.db-result-transformations :refer [defaults ->local-date-time
                                                          transform-row]]
    [galt.groups.domain.entities.group-invitation :refer [map->GroupInvitation]]
    [galt.groups.domain.group-invitation-repository :refer [GroupInvitationRepository]]))

(def invitation-spec
  {:group_invitations/group_id defaults
   :group_invitations/user_id defaults
   :group_invitations/inviter_id defaults
   :group_invitations/created_at [(first defaults) ->local-date-time]})

(defn- row->invitation
  [row]
  (some->> row
           (transform-row invitation-spec)
           map->GroupInvitation))

(defn- row->invitee
  [row]
  {:id (:users/id row)
   :name (:users/name row)
   :handle (:users/handle row)
   :avatar (:users/avatar row)
   :invited-at (some-> (:invited_at row) ->local-date-time)})

(defn- find-invitation*
  [db-access group-id user-id]
  (->> {:select [:*]
        :from [:group_invitations]
        :where [:and
                [:= :group_id group-id]
                [:= :user_id user-id]]
        :limit 1}
       (db-access/query-one db-access ,,,)
       row->invitation))

(defrecord DbGroupInvitationRepository [db-access]
  GroupInvitationRepository
  (add-invitation [_ group-id user-id inviter-id]
    (let [invitation
          (->> {:insert-into [:group_invitations]
                :columns [:group_id :user_id :inviter_id]
                :values [[group-id user-id inviter-id]]
                :on-conflict [:group_id :user_id]
                :do-nothing true
                :returning [:*]}
               (db-access/query-one db-access ,,,)
               row->invitation)]
      (or invitation
          (find-invitation* db-access group-id user-id))))

  (find-invitation [_ group-id user-id]
    (find-invitation* db-access group-id user-id))

  (delete-invitation [_ group-id user-id]
    (db-access/query db-access {:delete-from [:group_invitations]
                                :where [:and
                                        [:= :group_id group-id]
                                        [:= :user_id user-id]]}))

  (list-invitations [_ group-id]
    (->> {:select [[:users.id :id]
                   [:users.name :name]
                   [:users.handle :handle]
                   [:users.avatar :avatar]
                   [:group_invitations.created_at :invited_at]]
          :from [[:group_invitations :group_invitations]]
          :join [[:users :users]
                 [:= :users.id :group_invitations.user_id]]
          :where [:= :group_invitations.group_id group-id]
          :order-by [[:group_invitations.created_at :asc]
                     [:users.id :asc]]}
         (db-access/query db-access ,,,)
         (mapv row->invitee))))

(defn new-group-invitation-repository
  [db-access]
  (DbGroupInvitationRepository. db-access))

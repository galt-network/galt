(ns galt.invitations.domain.use-cases.invitation-dashboard
  (:require
    [galt.core.adapters.db-result-transformations :refer [transform-row defaults ->local-date-time]]
    [java-time.api :refer [local-time with-zone]]
    ))

(defn active-invitations
  [user-id]
  {:select [:invitations.id
            :users.name
            :groups.name
            :invitations.created_at
            :invitations.expires_at
            :invitations.max_usages
            :invitations.current_usages]
   :from [:invitations]
   :join [:users [:= :users.id :invitations.inviting_user_id]]
   :left-join [:groups [:= :groups.id :invitations.target_group_id]]
   :where [:and
           [:= :invitations.inviting_user_id user-id]]})

(defn invitation-spec
  []
  {:invitations/id defaults
   :users/name [:inviting-user identity]
   :groups/name [(constantly :to-group) identity]
   :invitations/created_at [(first defaults) ->local-date-time]
   :invitations/expires_at [(first defaults) ->local-date-time]
   :invitations/max_usages defaults
   :invitations/current_usages defaults})

(defn invitation-dashboard-use-case
  [{:keys [query find-groups-by-user pub-key->name]} {:keys [user-id]}]
  (let [user-groups (find-groups-by-user user-id)
        active (query (update-in (active-invitations user-id)
                                             [:where] conj [:> :invitations.expires-at :%now]))
        inactive (query (update-in (active-invitations user-id)
                                             [:where] conj [:<= :invitations.expires-at :%now]))]
    [:ok {:active (map #(transform-row (invitation-spec) %) active)
          :inactive (map #(transform-row (invitation-spec) %) inactive)}]))

(ns galt.groups.domain.entities.group-membership)

(defrecord GroupMembership [user-id group-id role])

(defn new-group-membership [user-id group-id role]
  (->GroupMembership user-id group-id (keyword role)))

(def roles [:founder :admin :member])

(defn allowed-action?
  [membership action]
  (case action
        :edit (#{:admin :founder} (:role membership))
        :view true))

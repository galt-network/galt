(ns galt.groups.domain.use-cases.edit-group
  (:require
    [galt.groups.domain.entities.group-membership :refer [allowed-action?]]))

(defn edit-group-use-case
  [{:keys [find-group-by-id find-membership-by-user]}
   {:keys [group-id editor-id]}]
  (let [group (find-group-by-id group-id)
        membership (find-membership-by-user group-id editor-id)]
    (cond
      (nil? (:id group))
      [:error {:message "Group not found"}]

      (and (:deleted-at group)
           (not (allowed-action? membership :reestablish)))
      [:error {:message "Group not found"}]

      (allowed-action? membership :edit)
      [:ok group]

      :else
      [:error {:message "User is not allowed to edit this group"}])))

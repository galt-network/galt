(ns galt.groups.domain.use-cases.reestablish-group
  (:require
    [galt.groups.domain.entities.group-membership :refer [allowed-action?]]))

(defn reestablish-group-use-case
  "Clears a Group's soft-deletion time. Only its Founder may do so."
  [{:keys [find-group-by-id find-membership-by-user set-group-deleted-at]}
   {:keys [actor-id group-id]}]
  (let [group (find-group-by-id group-id)
        membership (find-membership-by-user group-id actor-id)]
    (cond
      (nil? (:id group))
      [:error nil {:not-found true}]

      (not (allowed-action? membership :reestablish))
      [:error nil {:forbidden true}]

      :else
      [:ok (set-group-deleted-at group-id nil) nil])))

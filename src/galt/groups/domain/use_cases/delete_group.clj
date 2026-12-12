(ns galt.groups.domain.use-cases.delete-group
  (:require
    [galt.groups.domain.entities.group-membership :refer [allowed-action?]]))

(defn delete-group-use-case
  "Soft-deletes a Group. Only its Founder may do so. `:now` becomes the
  Group's `deleted-at`; its Events and Memberships survive."
  [{:keys [find-group-by-id find-membership-by-user set-group-deleted-at]}
   {:keys [deletor-id group-id now]}]
  (let [group (find-group-by-id group-id)
        membership (find-membership-by-user group-id deletor-id)]
    (cond
      (nil? (:id group))
      [:error nil {:not-found true}]

      (not (allowed-action? membership :delete))
      [:error nil {:forbidden true}]

      :else
      [:ok (set-group-deleted-at group-id now) nil])))

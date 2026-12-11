(ns galt.groups.domain.use-cases.update-group
  (:require
    [galt.groups.domain.entities.group-membership :refer [allowed-action?]]))

(defn- saveable-location?
  [{:keys [latitude longitude]}]
  (and (number? latitude)
       (number? longitude)))

(defn- save-location
  [{:keys [add-location update-location]} location-id location]
  (when (saveable-location? location)
    (if location-id
      (do (update-location location-id location)
          location-id)
      (:id (add-location location)))))

(defn update-group-use-case
  [{:keys [find-group-by-id find-membership-by-user update-group] :as deps}
   {:keys [group location editor-id]}]
  (let [existing (find-group-by-id (:id group))]
    (cond
      (nil? (:id existing))
      [:error {:message "Group not found"}]

      (not (allowed-action? (find-membership-by-user (:id group) editor-id) :edit))
      [:error {:message "User is not allowed to edit this group"}]

      :else
      [:ok (update-group {:id (:id existing)
                          :name (:name group)
                          :description (:description group)
                          :avatar (:avatar group)
                          :location-id (save-location deps (:location-id existing) location)})])))

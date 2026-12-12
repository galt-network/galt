(ns galt.groups.domain.use-cases.update-group
  (:require
    [clojure.string :as str]
    [galt.groups.domain.entities.group :as group]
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

(defn- updated-attributes
  [existing group location-id]
  (let [normalized (group/normalize-group group)]
    {:id (:id existing)
     :name (:name normalized)
     :description (:description normalized)
     :avatar (if (str/blank? (:avatar group))
               (:avatar existing)
               (:avatar group))
     :location-id location-id}))

(defn update-group-use-case
  [{:keys [find-group-by-id find-membership-by-user update-group] :as deps}
   {:keys [group location editor-id]}]
  (let [existing (find-group-by-id (:id group))
        validation-errors (group/validation-errors (group/normalize-group group))]
    (cond
      (nil? (:id existing))
      [:error {:message "Group not found"}]

      (not (allowed-action? (find-membership-by-user (:id group) editor-id) :edit))
      [:error {:message "User is not allowed to edit this group"}]

      (seq validation-errors)
      [:error {:message (first validation-errors) :errors validation-errors}]

      :else
      [:ok (update-group
             (updated-attributes existing group
                                 (save-location deps (:location-id existing) location)))])))

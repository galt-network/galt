(ns galt.groups.domain.use-cases.update-group
  (:require
    [clojure.string :as str]
    [galt.groups.domain.entities.group :as group]
    [galt.groups.domain.entities.group-membership :refer [allowed-action?]]))

(defn- saveable-location?
  [{:keys [latitude longitude]}]
  (and (number? latitude)
       (number? longitude)))

(defn- unique-name?
  [{:keys [list-groups]} {:keys [id name]}]
  (or (nil? list-groups)
      (not-any? #(and (not= id (:id %)) (= name (:name %)))
                (list-groups {:name name}))))

(defn- save-location
  [{:keys [add-location update-location]} location-id location]
  (when (saveable-location? location)
    (if location-id
      (do (update-location location-id location)
          location-id)
      (:id (add-location location)))))

(defn- updated-attributes
  [existing {:keys [avatar] :as normalized} location-id]
  {:id (:id existing)
   :name (:name normalized)
   :description (:description normalized)
   :avatar (if (str/blank? avatar) (:avatar existing) avatar)
   :location-id location-id})

(defn update-group-use-case
  [{:keys [find-group-by-id find-membership-by-user update-group] :as deps}
   {:keys [group location editor-id]}]
  (let [existing (find-group-by-id (:id group))
        membership (find-membership-by-user (:id group) editor-id)
        normalized (-> group
                       group/normalize-group
                       (update :description #(or % "")))
        validation-errors (cond-> (group/validation-errors normalized)
                            (not (unique-name? deps normalized))
                            (conj group/duplicate-name-error))]
    (cond
      (nil? (:id existing))
      [:error {:message "Group not found"}]

      (and (:deleted-at existing)
           (not (allowed-action? membership :reestablish)))
      [:error {:message "Group not found"}]

      (not (allowed-action? membership :edit))
      [:error {:message "User is not allowed to edit this group"}]

      (seq validation-errors)
      [:error {:message (first validation-errors) :errors validation-errors}]

      :else
      [:ok (update-group
             (updated-attributes existing normalized
                                 (save-location deps (:location-id existing) location)))])))

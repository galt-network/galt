(ns galt.users.domain.use-cases.update-user)

;; If parameter value didn't change, do nothing with it
(defn update-user-use-case
  [{:keys [update-user find-user-by-id add-location update-location]}
   {:keys [user location] :as command}]
  (let [user-id (:id user)
        db-user (find-user-by-id user-id)
        location-id (:location-id db-user)
        user-params (select-keys user [:id :name :slug :avatar :description])
        location-params (select-keys location [:name :latitude :longitude :country-code :city-id])
        updated-location (if (nil? location-id)
                           (add-location location-params)
                           (update-location location-id location-params))
        updated-user (update-user user-id (assoc user-params :location-id (:id updated-location)))]
    (if updated-user
      [:ok updated-user]
      [:error "There was an error updating this user"])))

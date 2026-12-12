(ns galt.users.domain.use-cases.show-profile)

(defn show-profile-use-case
  [{:keys [find-user-by-id
           find-location-by-id]}
   {:keys [user-id]}]
  (if-let [user (find-user-by-id user-id)]
    [:ok {:user user
          :location (find-location-by-id (:location-id user))}]
    [:error "Profile not found"]))

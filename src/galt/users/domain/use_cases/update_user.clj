(ns galt.users.domain.use-cases.update-user
  "The full Profile editor save: Name, Handle, avatar, Description and Location.

  Validation is shared with Profile Completion through `galt.users.domain.profile`.
  A Location row is only created or updated when the submitted fields resolve to a
  real place; clearing the picker sets `users.location_id` to NULL instead of
  creating an empty Location row."
  (:require
   [clojure.string :as str]
   [galt.users.domain.profile :as profile]))

(defn- conflict?
  [exception]
  (boolean
   (re-find #"users_handle_lower_key|duplicate key"
            (str (ex-message exception)))))

(defn- update! [update-user user-id attributes]
  (try
    (update-user user-id attributes)
    (catch Exception exception
      (if (conflict? exception)
        ::handle-taken
        (throw exception)))))

(defn- validate [{:keys [name handle]}]
  (let [name (some-> name str/trim)
        handle (some-> handle str/trim)
        name-error (profile/name-error name)
        handle-error (profile/handle-error handle)
        errors (cond-> {}
                 name-error (assoc :name [name-error])
                 handle-error (assoc :handle [handle-error]))]
    {:name name :handle handle :errors (not-empty errors)}))

(defn- save-location
  [{:keys [add-location update-location resolve-location]} location-id location]
  (if-let [resolved (resolve-location location)]
    (if location-id
      (let [updated (update-location location-id resolved)]
        {:location-id (or (:id updated) location-id)})
      (let [created (add-location resolved)]
        {:location-id (:id created)}))
    {:location-id nil}))

(defn update-user-use-case
  [{:keys [find-user-by-id update-user handle-available?] :as deps}
   {:keys [user-id user location]}]
  (let [db-user (find-user-by-id user-id)
        {:keys [name handle errors]} (validate user)]
    (cond
      (nil? db-user)
      [:error nil {:user ["This profile could not be found."]}]

      errors
      [:error nil errors]

      (not (handle-available? handle user-id))
      [:error nil {:handle [profile/handle-taken-error]}]

      :else
      (let [location-result (save-location deps (:location-id db-user) location)
            attributes (cond-> {:name name
                                :handle handle
                                :location-id (:location-id location-result)}
                         (contains? user :description)
                         (assoc :description (some-> (:description user) str/trim))
                         (contains? user :avatar) (assoc :avatar (:avatar user)))
            result (update! update-user user-id attributes)]
        (cond
          (= ::handle-taken result)
          [:error nil {:handle [profile/handle-taken-error]}]

          result
          [:ok result nil]

          :else
          [:error nil {:user ["There was an error updating this user"]}])))))

(ns galt.users.domain.use-cases.complete-profile
  "Saves the three fields of the lightweight first-login Profile Completion step.
  The generated Handle and the Location stay untouched."
  (:require
   [clojure.string :as str]
   [galt.users.domain.profile :as profile]))

(defn complete-profile-use-case
  [{:keys [update-user]} {:keys [user-id name avatar description]}]
  (let [name (some-> name str/trim)]
    (if-let [error (profile/name-error name)]
      [:error nil {:name [error]}]
      (let [attributes (cond-> {:name name}
                         (some? avatar) (assoc :avatar avatar)
                         (some? description) (assoc :description (str/trim description)))]
        (if-let [user (update-user user-id attributes)]
          [:ok user nil]
          [:error nil {:name ["There was an error updating this user"]}])))))

(ns galt.groups.domain.use-cases.add-group
  (:require
    [clojure.spec.alpha :as s]))

(def max-groups-per-user 100)

(defn within-group-creation-limits?
  [{:keys [list-groups]} {:keys [founder-id]}]
  (>= max-groups-per-user (count (list-groups {:founder-id founder-id}))))

(defn active-membership?
  [{:keys [find-user-by-id]} {:keys [founder-id]}]
  (not (nil? (find-user-by-id founder-id))))

(defn unique-name?
  [{:keys [list-groups]} group-creation]
  (empty? (list-groups {:name (:name group-creation)})))

(def requirements
  [[active-membership? "User must have an active membership on GALT"]
   [within-group-creation-limits? "Maximum number of groups per user reached"]
   [unique-name? "There already is a group with that name"]])

(defn validate-all
  [deps requirements group-creation]
  (vec (keep (fn [[pred message]]
               (when-not (pred deps group-creation) message))
             requirements)))

(s/def ::founder-id uuid?)
(s/def ::name string?)
(s/def ::description string?)
(s/def ::location map?)
(s/def ::command (s/keys :req-un [::founder-id ::name ::description ::location]))

(defn- saveable-location?
  [{:keys [latitude longitude]}]
  (and (number? latitude)
       (number? longitude)))

(defn create-group
  [{:keys [gen-uuid add-location add-group]} command]
  (let [founder-id (:founder-id command)
        location-params (:location command)
        group-fields (-> command
                         (select-keys ,,, [:name :description :avatar])
                         (assoc ,,, :id (gen-uuid)))
        created-location (when (saveable-location? location-params)
                           (add-location location-params))]
    (add-group founder-id (assoc group-fields :location-id (:id created-location)))))

(defn add-group-use-case
  [deps command]
  (s/assert ::command command)
  (let [group-params (dissoc command :location)
        validation-errors (validate-all deps requirements group-params)]
    (if (empty? validation-errors)
      [:ok (create-group deps command) nil]
      [:error nil validation-errors])))

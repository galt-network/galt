(ns galt.groups.domain.use-cases.add-group
  (:require
    [clojure.spec.alpha :as s]
    [galt.groups.domain.entities.group :as group]))

(def max-groups-per-user 100)

(defn within-group-creation-limits?
  [{:keys [list-groups]} {:keys [founder-id]}]
  (< (count (list-groups {:founder-id founder-id
                          :include-deleted? true
                          :limit (inc max-groups-per-user)}))
     max-groups-per-user))

(defn active-membership?
  [{:keys [find-user-by-id]} {:keys [founder-id]}]
  (not (nil? (find-user-by-id founder-id))))

(defn unique-name?
  [{:keys [list-groups]} group-creation]
  (empty? (list-groups {:name (:name group-creation)
                        :include-deleted? true})))

(defn- normalize-command
  [command]
  (-> command
      group/normalize-group
      (update :description #(or % ""))))

(def requirements
  [[active-membership? "User must have an active membership on GALT"]
   [within-group-creation-limits? "Maximum number of groups per user reached"]
   [unique-name? group/duplicate-name-error]])

(defn validate-all
  "The dependency-backed validation messages for a Group creation command."
  [deps requirements group-creation]
  (vec (keep (fn [[pred message]]
               (when-not (pred deps group-creation) message))
             requirements)))

(s/def ::founder-id uuid?)
(s/def ::name (s/nilable string?))
(s/def ::description (s/nilable string?))
(s/def ::avatar (s/nilable string?))
(s/def ::location (s/nilable map?))
(s/def ::command (s/keys :req-un [::founder-id]
                         :opt-un [::name ::description ::avatar ::location]))

(defn- saveable-location?
  [{:keys [latitude longitude]}]
  (and (number? latitude)
       (number? longitude)))

(defn create-group
  [{:keys [gen-uuid add-location add-group]} command]
  (let [{:keys [founder-id location] :as normalized} (normalize-command command)
        group-fields (-> normalized
                         (select-keys ,,, [:name :description :avatar])
                         (assoc ,,, :id (gen-uuid)))
        created-location (when (saveable-location? location)
                           (add-location location))]
    (add-group founder-id (assoc group-fields :location-id (:id created-location)))))

(defn add-group-use-case
  [deps command]
  (s/assert ::command command)
  (let [group-params (-> command
                         normalize-command
                         (dissoc :location))
        validation-errors (into (group/validation-errors group-params)
                                (validate-all deps requirements group-params))]
    (if (empty? validation-errors)
      [:ok (create-group deps command) nil]
      [:error nil validation-errors])))

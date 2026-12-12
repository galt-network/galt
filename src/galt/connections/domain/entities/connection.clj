(ns galt.connections.domain.entities.connection
  (:require
   [clojure.spec.alpha :as s]))

(s/def ::requester-id uuid?)
(s/def ::addressee-id uuid?)
(s/def ::status #{:pending :accepted})
(s/def ::created-at (s/nilable some?))
(s/def ::updated-at (s/nilable some?))

(s/def ::connection
  (s/and (s/keys :req-un [::requester-id ::addressee-id ::status]
                 :opt-un [::created-at ::updated-at])
         (fn [{:keys [requester-id addressee-id]}]
           (not= requester-id addressee-id))))

(defrecord Connection [requester-id addressee-id status created-at updated-at])

(defn state-for
  "How the banner should present the Connection between `viewer-id` and
  `profile-user-id`: :anonymous, :self, :none, :pending-outgoing,
  :pending-incoming or :connected."
  [viewer-id profile-user-id connection]
  (cond
    (nil? viewer-id) :anonymous
    (= viewer-id profile-user-id) :self
    (nil? connection) :none
    (= :accepted (:status connection)) :connected
    (= viewer-id (:requester-id connection)) :pending-outgoing
    (= viewer-id (:addressee-id connection)) :pending-incoming
    :else :none))

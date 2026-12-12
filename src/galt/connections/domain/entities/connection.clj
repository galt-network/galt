(ns galt.connections.domain.entities.connection
  (:require
   [clojure.spec.alpha :as s]
   [clojure.string :as str]))

(def min-note-length 10)
(def max-note-length 256)
(def default-note "Hello. I would like to connect with you")

(defn normalize-note
  [note]
  (when (string? note)
    (str/trim note)))

(defn validate-note
  [note]
  (let [trimmed (normalize-note note)]
    (cond
      (str/blank? trimmed) :note-required
      (< (count trimmed) min-note-length) :note-too-short
      (> (count trimmed) max-note-length) :note-too-long
      :else nil)))

(s/def ::requester-id uuid?)
(s/def ::addressee-id uuid?)
(s/def ::status #{:pending :accepted})
(s/def ::note (s/nilable (s/and string? #(<= min-note-length (count %) max-note-length))))
(s/def ::created-at (s/nilable some?))
(s/def ::updated-at (s/nilable some?))

(s/def ::connection
  (s/and (s/keys :req-un [::requester-id ::addressee-id ::status]
                 :opt-un [::note ::created-at ::updated-at])
         (fn [{:keys [requester-id addressee-id]}]
           (not= requester-id addressee-id))))

(defrecord Connection [requester-id addressee-id status note created-at updated-at])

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

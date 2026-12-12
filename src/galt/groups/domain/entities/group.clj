(ns galt.groups.domain.entities.group
  "The Group entity and its pure field rules. A Group name is 3 to 64
  characters after trimming; its Markdown description is optional."
  (:require
    [clojure.spec.alpha :as s]
    [clojure.string :as str])
  (:import
    [java.time LocalDateTime]))

(def name-min-length 3)
(def name-max-length 64)

(def name-length-error
  (str "Group name must be " name-min-length " to " name-max-length
       " characters."))

(def description-type-error
  "Group description must be text.")

(def duplicate-name-error
  "There already is a group with that name")

(s/def ::id uuid?)
(s/def ::name (s/and string? #(<= name-min-length (count %) name-max-length)))
(s/def ::avatar (s/nilable string?))
(s/def ::description (s/nilable string?))
(s/def ::created-at (s/nilable #(instance? LocalDateTime %)))
(s/def ::deleted-at (s/nilable #(instance? LocalDateTime %)))
(s/def ::location-id (s/nilable integer?))

(s/def ::group
  (s/keys :req-un [::id ::name]
          :opt-un [::avatar ::description ::created-at ::deleted-at ::location-id]))

(defrecord Group [id name description avatar created-at deleted-at location-id])

(defn normalize-name
  "The stored form of a Group name: surrounding whitespace removed."
  [name]
  (str/trim (str name)))

(defn valid-name?
  "A Group name is 3 to 64 characters after trimming."
  [name]
  (let [name (normalize-name name)]
    (<= name-min-length (count name) name-max-length)))

(defn valid-description?
  "A Group description is optional Markdown text."
  [description]
  (or (nil? description) (string? description)))

(defn normalize-description
  "The stored form of a Group description: trimmed, with missing or blank text
  stored as an empty string."
  [description]
  (if (string? description)
    (str/trim description)
    ""))

(defn normalize-group
  "Trims the editable text fields that are present on a Group before validation
  or storage."
  [group]
  (cond-> group
    (contains? group :name) (update :name normalize-name)
    (contains? group :description)
    (update :description normalize-description)))

(defn validation-errors
  "The pure field errors for a Group: a vector of human-readable messages."
  [{:keys [name description]}]
  (cond-> []
    (not (valid-name? name)) (conj name-length-error)
    (not (valid-description? description)) (conj description-type-error)))

(defn new-group
  [{:keys [id name description avatar created-at deleted-at location-id]}]
  {:post [#(s/assert ::group %)]}
  (map->Group {:id id
               :name (normalize-name name)
               :description (normalize-description description)
               :avatar avatar
               :created-at created-at
               :deleted-at deleted-at
               :location-id location-id}))

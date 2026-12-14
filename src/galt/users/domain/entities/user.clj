(ns galt.users.domain.entities.user
  (:require
   [clojure.spec.alpha :as s]
   [galt.users.domain.profile :as profile]))

(s/def ::id uuid?)
(s/def ::name (s/nilable profile/valid-name?))
(s/def ::handle (s/nilable profile/valid-handle?))
(s/def ::avatar (s/nilable string?))
(s/def ::description (s/nilable string?))
(s/def ::location-id (s/nilable integer?))
(s/def ::locale (s/nilable string?))
(s/def ::admin boolean?)
(s/def ::created-at some?)

(s/def ::user
  (s/keys :req-un [::id]
          :opt-un [::name ::handle ::avatar ::description ::location-id ::locale
                   ::admin ::created-at]))

(defrecord User [id name handle avatar description location-id locale admin created-at])

(ns galt.learn.domain.entities.topic-suggestion
  (:require [clojure.spec.alpha :as s]))

(def title-max-length 120)
(def description-max-length 2000)

(def title-error "Topic title must be 1 to 120 characters.")
(def description-error "What it should be about must be 1 to 2000 characters.")

(s/def ::id uuid?)
(s/def ::user-id uuid?)
(s/def ::title (s/and string? #(<= 1 (count %) title-max-length)))
(s/def ::description (s/and string? #(<= 1 (count %) description-max-length)))
(s/def ::created-at some?)

(s/def ::topic-suggestion
  (s/keys :req-un [::user-id ::title ::description]
          :opt-un [::id ::created-at]))

(defn errors
  [{:keys [user-id title description]}]
  (cond-> {}
    (not (s/valid? ::user-id user-id)) (assoc :user-id "You must be logged in to suggest a topic.")
    (not (s/valid? ::title title)) (assoc :title title-error)
    (not (s/valid? ::description description)) (assoc :description description-error)))

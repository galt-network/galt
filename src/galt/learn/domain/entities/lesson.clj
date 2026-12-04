(ns galt.learn.domain.entities.lesson
  (:require [clojure.spec.alpha :as s]))

(s/def ::id uuid?)
(s/def ::title (s/and string? #(<= 1 (count %) 120)))
(s/def ::slug (s/and string?
                     #(re-matches #"[a-z0-9]+(-[a-z0-9]+)*" %)
                     #(<= (count %) 80)))
(s/def ::summary (s/nilable #(<= (count %) 320)))
(s/def ::topic (s/and string? #(<= 1 (count %) 30)))
(s/def ::topics (s/coll-of ::topic :max-count 12))
(s/def ::content (s/nilable #(<= (count %) 200000)))
(s/def ::thumbnail-key (s/nilable string?))
(s/def ::video-url (s/nilable #(<= (count %) 2000)))
(s/def ::video-key (s/nilable string?))
(s/def ::publish-at (s/nilable some?))
(s/def ::reward-obj (s/and int? #(<= 0 %)))

(s/def ::lesson
  (s/keys :req-un [::title ::slug ::topics ::content ::reward-obj]
          :opt-un [::id ::summary ::thumbnail-key ::video-url ::video-key ::publish-at]))

(ns galt.learn.domain.entities.lesson
  (:require [clojure.spec.alpha :as s]
            [galt.learn.domain.topics :as topics]))

(s/def ::id uuid?)
(s/def ::title (s/and string? #(<= 1 (count %) 120)))
(s/def ::slug (s/and string?
                     #(re-matches #"[a-z0-9]+(-[a-z0-9]+)*" %)
                     #(<= (count %) 80)))
(s/def ::summary (s/nilable #(<= (count %) 320)))
(s/def ::topic (s/and string? #(<= 1 (count %) topics/max-topic-length)))
(s/def ::topics (s/coll-of ::topic :max-count topics/max-topics))
(s/def ::content (s/nilable #(<= (count %) 200000)))
(s/def ::thumbnail-key (s/nilable string?))
(s/def ::video-url (s/nilable #(<= (count %) 2000)))
(s/def ::video-key (s/nilable string?))
(s/def ::markdown-images (s/map-of string? string?))
(s/def ::publish-at (s/nilable some?))
(s/def ::reward-obj (s/and int? #(<= 0 %)))
(s/def ::is-free boolean?)

(def min-quiz-questions 1)
(def max-quiz-questions 5)
(def min-quiz-answers 2)
(def max-quiz-answers 5)
(def max-quiz-prompt-length 500)
(def max-quiz-answer-length 300)

(s/def ::disabled boolean?)
(s/def ::prompt (s/and string? #(<= 1 (count %) max-quiz-prompt-length)))
(s/def ::body (s/and string? #(<= 1 (count %) max-quiz-answer-length)))
(s/def ::correct? boolean?)
(s/def ::answer (s/keys :req-un [::body ::correct?] :opt-un [::id]))
(s/def ::answers (s/coll-of ::answer :min-count min-quiz-answers :max-count max-quiz-answers))
(s/def ::question (s/keys :req-un [::prompt ::answers] :opt-un [::id]))
(s/def ::questions (s/coll-of ::question :max-count max-quiz-questions))
(s/def ::quiz (s/nilable (s/keys :req-un [::disabled ::questions] :opt-un [::id])))

(s/def ::lesson
  (s/keys :req-un [::title ::slug ::topics ::content ::reward-obj]
          :opt-un [::id ::summary ::thumbnail-key ::video-url ::video-key ::markdown-images
                   ::publish-at ::is-free ::quiz]))

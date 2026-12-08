(ns galt.learn.domain.topic-suggestion-repository)

(defprotocol TopicSuggestionRepository
  (add-topic-suggestion [this suggestion])
  (list-topic-suggestions [this])
  (dismiss-topic-suggestion [this id]))

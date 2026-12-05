(ns galt.learn.domain.topic-repository)

(defprotocol TopicRepository
  (search-topics [this text chosen]
    "Returns at most the maximum number of lower-case Topic names containing the
    trimmed, lower-cased text, excluding the chosen names, in alphabetical order.
    Blank text yields no matches."))

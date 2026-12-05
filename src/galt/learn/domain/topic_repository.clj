(ns galt.learn.domain.topic-repository)

(defprotocol TopicRepository
  (search-topics [this text chosen]
    "Returns up to 8 lower-case Topic names containing text, ignoring case and
    excluding the chosen names, in alphabetical order. Blank text yields no matches."))

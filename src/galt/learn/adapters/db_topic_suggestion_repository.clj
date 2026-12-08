(ns galt.learn.adapters.db-topic-suggestion-repository
  (:require [galt.core.adapters.db-access :refer [query query-one]]
            [galt.core.adapters.db-result-transformations :refer [default-datetime
                                                                  defaults
                                                                  plain-row
                                                                  transform-row]]
            [galt.learn.domain.topic-suggestion-repository :refer [TopicSuggestionRepository]]))

(def ^:private suggestion-spec
  {:id defaults
   :user-id defaults
   :title defaults
   :description defaults
   :author-name defaults
   :created-at default-datetime})

(defn- row->suggestion
  [row]
  (when row
    (transform-row suggestion-spec (plain-row row))))

(defrecord DbTopicSuggestionRepository [db-access]
  TopicSuggestionRepository
  (add-topic-suggestion [_ suggestion]
    (-> (query-one db-access {:insert-into [:learn_topic_suggestions]
                              :values [(select-keys suggestion [:id :user-id :title :description])]
                              :returning [:*]})
        row->suggestion))

  (list-topic-suggestions [_]
    (->> {:select [:s.id :s.user_id :s.title :s.description :s.created_at
                   [:u.name :author_name]]
          :from [[:learn_topic_suggestions :s]]
          :join [[:users :u] [:= :u.id :s.user_id]]
          :order-by [[:s.created_at :desc] [:s.id :desc]]}
         (query db-access)
         (mapv row->suggestion)))

  (dismiss-topic-suggestion [_ id]
    (query-one db-access {:delete-from [:learn_topic_suggestions]
                          :where [:= :id id]
                          :returning [:id]})))

(defn new-db-topic-suggestion-repository
  [db-access]
  (->DbTopicSuggestionRepository db-access))

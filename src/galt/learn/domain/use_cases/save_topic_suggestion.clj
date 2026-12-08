(ns galt.learn.domain.use-cases.save-topic-suggestion
  (:require [clojure.string :as str]
            [galt.learn.domain.entities.topic-suggestion :as suggestion]
            [galt.learn.domain.topic-suggestion-repository :as repo]))

(defn- clean
  [value]
  (str/trim (str value)))

(defn save-topic-suggestion-use-case
  [{:keys [topic-suggestion-repo gen-uuid]} {:keys [title description user-id]}]
  (let [topic-suggestion {:id (gen-uuid)
                          :user-id user-id
                          :title (clean title)
                          :description (clean description)}
        errors (suggestion/errors topic-suggestion)]
    (if (seq errors)
      [:error nil errors]
      [:ok (repo/add-topic-suggestion topic-suggestion-repo topic-suggestion) nil])))

(ns galt.learn.domain.ordering)

(defn newest-first
  ([items]
   (newest-first [:created-at :id] items))
  ([keys items]
   (sort-by (apply juxt keys)
            (fn [a b] (compare b a))
            items)))

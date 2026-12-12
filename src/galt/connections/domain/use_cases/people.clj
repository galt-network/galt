(ns galt.connections.domain.use-cases.people
  (:require
   [clojure.string :as str]))

(def ^:private default-limit 6)
(def ^:private max-limit 50)

(defn normalize-query
  "People search accepts a Handle with or without its leading @."
  [query]
  (some-> query str/trim not-empty (str/replace #"^@" "") str/trim not-empty))

(defn- bounded-limit
  [limit]
  (-> (or limit default-limit)
      (max 1)
      (min max-limit)))

(defn people-use-case
  [{:keys [list-people count-people]}
   {:keys [profile-user-id viewer-id query offset limit common-only?]}]
  (if (nil? profile-user-id)
    [:error nil {:error :not-found}]
    (let [query (normalize-query query)
          offset (max 0 (or offset 0))
          limit (bounded-limit limit)
          common-only? (boolean (and common-only?
                                     viewer-id
                                     (not= viewer-id profile-user-id)))
          params {:user-id profile-user-id
                  :viewer-id viewer-id
                  :query query
                  :common-only? common-only?}
          people (vec (list-people (assoc params :offset offset :limit limit)))
          total (count-people params)
          next-offset (+ offset (count people))]
      [:ok {:people people
            :total total
            :offset offset
            :limit limit
            :next-offset next-offset
            :query query
            :common-only? common-only?
            :exhausted? (>= next-offset total)}
       nil])))

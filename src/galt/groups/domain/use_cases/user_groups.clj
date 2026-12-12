(ns galt.groups.domain.use-cases.user-groups
  (:require
   [clojure.string :as str]))

(def default-limit 6)
(def max-limit 50)

(defn normalize-query
  "Group search trims the typed filter; it matches Group names and the User's
  membership role."
  [query]
  (some-> query str/trim not-empty))

(defn- bounded-limit
  [limit]
  (-> (or limit default-limit)
      (max 1)
      (min max-limit)))

(defn user-groups-use-case
  [{:keys [list-user-groups count-user-groups]}
   {:keys [user-id viewer-id query offset limit common-only?]}]
  (if (nil? user-id)
    [:error nil {:error :not-found}]
    (let [query (normalize-query query)
          offset (max 0 (or offset 0))
          limit (bounded-limit limit)
          common-only? (boolean (and common-only?
                                     viewer-id
                                     (not= viewer-id user-id)))
          params {:user-id user-id
                  :viewer-id viewer-id
                  :query query
                  :common-only? common-only?}
          groups (vec (list-user-groups (assoc params :offset offset :limit limit)))
          total (count-user-groups params)
          next-offset (+ offset (count groups))]
      [:ok {:groups groups
            :total total
            :offset offset
            :limit limit
            :next-offset next-offset
            :query query
            :common-only? common-only?
            :exhausted? (>= next-offset total)}
       nil])))

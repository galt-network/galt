(ns galt.auth.adapters.db-identity-repository
  (:require [galt.auth.domain.identity :as id]
            [galt.auth.domain.identity-repository :refer [IdentityRepository]]
            [galt.core.adapters.db-access :refer [query query-one]]
            [galt.core.adapters.db-result-transformations :refer [map-without-nils plain-row]]))

(defn- row->identity
  [row]
  (some-> row
          plain-row
          (update :method keyword)
           id/map->Identity))

(defrecord DbIdentityRepository [db-access]
  IdentityRepository

  (find-identity [_ method pub-key]
    (->> {:select [:*] :from [:identities]
          :where [:and [:= :method (name method)] [:= :pub_key pub-key]]}
         (query-one db-access ,,,)
         row->identity))

  (identities-by-user [_ user-id]
    (->> {:select [:*] :from [:identities] :where [:= :user_id user-id]}
         (query db-access ,,,)
         (map row->identity)))

  (add-identity! [_ {:keys [user-id method pub-key last-used-at]}]
    (->> {:insert-into [:identities]
          :values [{:user-id user-id
                    :method (name method)
                    :pub-key pub-key
                    :last-used-at (or last-used-at 0)}]
          :returning [:*]}
         (query-one db-access ,,,)
         row->identity))

  (touch-identity! [_ method pub-key used-at]
    (query-one db-access {:update :identities
                          :set {:last_used_at used-at}
                          :where [:and [:= :method (name method)] [:= :pub_key pub-key]]})
    nil)

  (remove-identity! [_ user-id method]
    (query-one db-access {:delete-from :identities
                          :where [:and [:= :user_id user-id] [:= :method (name method)]]})
    nil))

(defn new-db-identity-repository
  [db-access]
  (->DbIdentityRepository db-access))

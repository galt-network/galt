(ns galt.users.adapters.db-user-repository
  (:require
   [clojure.string :as str]
   [galt.core.adapters.db-access :as db :refer [query query-one]]
   [galt.core.adapters.db-result-transformations :refer [transform-row
                                                         defaults
                                                         ->local-date-time
                                                         map-without-nils]]
   [galt.core.infrastructure.name-generator :as name-generator]
   [galt.users.domain.entities.user :as user]
   [galt.users.domain.user-repository :as ur :refer [UserRepository]]
   [honey.sql.helpers :refer [where limit]]))

(def user-spec
  {:users/id defaults
   :users/pub_key defaults
   :users/name defaults
   :users/description defaults
   :users/slug defaults
   :users/avatar defaults
   :users/location_id defaults
   :users/admin defaults
   :users/created_at [(first defaults) ->local-date-time]})

(defn- with-generated-name
  [user]
  (if (str/blank? (:name user))
    (assoc user :name (name-generator/generate (:id user)))
    user))

(defn row->user
  [row]
  (some->> row
           (transform-row user-spec)
           with-generated-name
           user/map->User))

(defrecord DbUserRepository [db-access]
  UserRepository

  (add-user [_ user]
    (->> {:insert-into [:users] :values [(map-without-nils user)] :returning [:*]}
         (query-one db-access ,,,)
         row->user))

  (update-user [_ user-id attributes]
    (->> {:update [:users]
          :set (map-without-nils attributes)
          :where [:= :id user-id]
          :returning [:*]}
         (query-one db-access ,,,)
         row->user))

  (find-user-by-id [_ id]
    (->> {:select [:*] :from [:users] :where [:= :id id] :limit 1}
         (query-one db-access ,,,)
         row->user))

  (find-user-by-pub-key [_ pub-key]
    (->> {:select [:*] :from [:users] :where [:= :pub_key pub-key] :limit 1}
         (query-one db-access ,,,)
         row->user))

  (find-users-by-name [_ s]
    (ur/find-users-by-name _ s nil))

  (find-users-by-name [_ s group-id]
    (some->> {:select-distinct-on [[:users.id] :users.*]
              :from [:users]
              :left-join [:group-memberships [:= :group_memberships.user_id :users.id]]
              :where [:and
                      (if (nil? group-id) [:= 1 1] [:= :group_memberships.group_id group-id])
                      [:ilike :name (str "%" s "%")]]
              :limit 10}
             (query db-access ,,,)
             (map row->user)))

  (list-users [_]
    (ur/list-users _ {:limit 10}))

  (list-users [_ {:keys [query group-id limit order offset] :or {limit 10 offset 0 order :name}}]
    (let [inner-query (cond-> {:select-distinct-on [[:users.id] :users.*]
                               :from [:users]
                               :left-join [[:group-memberships :gm] [:= :gm.user_id :users.id]]
                               :order-by [:users.id]
                               :limit limit
                               :offset offset}
                        (seq query) (where [:ilike :name (str "%" query "%")])
                        group-id (where [:= :gm.group_id group-id]))]
      (some->> {:select [:*] :from inner-query :order-by order}
               (query db-access ,,,)
               (map row->user))))

  (fuzzy-find-user [_ s]
    (ur/fuzzy-find-user _ s nil))

  (fuzzy-find-user [_ s group-id]
    (let [limit 10
          similarity-threshold 0.3]
      (->> {:select [:users.*]
            :from [:users]
            :where [:or
                    [:% [:lower :name] [:lower s]]
                    [:> [:word_similarity [:lower s] [:lower :name]] similarity-threshold]]
            :order-by [[[:word_similarity [:lower s] [:lower :name]] :desc]]
            :limit limit}
           (query db-access ,,,)
           (map row->user))))

  (count-users [_]
    (->> {:select [[:%count.*]] :from [:users]}
         (query db-access ,,,)
         (first ,,,)
         :count)))

(defn new-db-user-repository [db-access]
  (DbUserRepository. db-access))

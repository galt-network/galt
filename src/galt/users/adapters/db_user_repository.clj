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
   [galt.users.domain.user-repository :as users :refer [UserRepository]]
   [honey.sql.helpers :refer [where]])
  (:import [java.sql SQLException]))

(def user-spec
  {:users/id defaults
   :users/name defaults
   :users/description defaults
   :users/handle defaults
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

(defn- find-users-by-name*
  [db-access s group-id]
  (some->> {:select-distinct-on [[:users.id] :users.*]
            :from [:users]
            :left-join [:group-memberships [:= :group_memberships.user_id :users.id]]
            :where [:and
                    (if (nil? group-id) [:= 1 1] [:= :group_memberships.group_id group-id])
                    [:ilike :name (str "%" s "%")]]
            :limit 10}
           (query db-access ,,,)
           (map row->user)))

(defn- invitation-search-pattern
  [s]
  (let [term (str/replace-first (str/trim (or s "")) #"^@" "")]
    (when-not (str/blank? term)
      (str "%" term "%"))))

(defn- search-users-for-invitation*
  [db-access group-id s]
  (when-let [pattern (invitation-search-pattern s)]
    (some->> {:select [:users.*]
              :from [:users]
              :where [:and
                      [:is :users.deleted_at nil]
                      [:or
                       [:ilike :users.name pattern]
                       [:ilike :users.handle pattern]]
                      [:not [:exists {:select [[[:inline 1]]]
                                      :from [[:group_memberships :memberships]]
                                      :where [:and
                                              [:= :memberships.group_id group-id]
                                              [:= :memberships.user_id :users.id]]}]]]
              :order-by [[[:lower :users.name] :asc] [:users.id :asc]]
              :limit 10}
             (query db-access ,,,)
             (map row->user))))

(defn- list-users*
  [db-access {search-query :query
              :keys [group-id limit order offset]
              :or {limit 10 offset 0 order :name}}]
  (let [inner-query (cond-> {:select-distinct-on [[:users.id] :users.*]
                             :from [:users]
                             :left-join [[:group-memberships :gm] [:= :gm.user_id :users.id]]
                             :order-by [:users.id]
                             :limit limit
                             :offset offset}
                      (seq search-query) (where [:ilike :name (str "%" search-query "%")])
                      group-id (where [:= :gm.group_id group-id]))]
    (some->> {:select [:*] :from inner-query :order-by order}
             (query db-access ,,,)
             (map row->user))))

(defn- fuzzy-find-user*
  [db-access s _group-id]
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

(defn- find-user-by-handle*
  [db-access handle exclude-user-id]
  (->> (cond-> {:select [:*]
                :from [:users]
                :where [:and
                        [:is :deleted_at nil]
                        [:is-not :handle nil]
                        [:= [:lower :handle] [:lower handle]]]
                :limit 1}
         exclude-user-id (where [:<> :id exclude-user-id]))
       (query-one db-access ,,,)
       row->user))

(defn- handle-available?*
  [db-access handle exclude-user-id]
  (nil? (query-one db-access
                   (cond-> {:select [[:id :id]]
                            :from [:users]
                            :where [:and
                                    [:is :deleted_at nil]
                                    [:is-not :handle nil]
                                    [:= [:lower :handle] [:lower handle]]]
                            :limit 1}
                     exclude-user-id (where [:<> :id exclude-user-id])))))

(defn- handle-conflict?
  [exception]
  (loop [error exception]
    (cond
      (nil? error)
      false

      (and (instance? SQLException error)
           (= "23505" (.getSQLState ^SQLException error))
           (str/includes? (str (ex-message error)) "users_handle_lower_key"))
      true

      :else
      (recur (ex-cause error)))))

(defn- write-user
  [operation]
  (try
    (operation)
    (catch Exception exception
      (if (handle-conflict? exception)
        users/handle-conflict
        (throw exception)))))

(defrecord DbUserRepository [db-access]
  UserRepository

  (add-user [_ user]
    (write-user
     #(->> {:insert-into [:users] :values [(map-without-nils user)] :returning [:*]}
           (query-one db-access ,,,)
           row->user)))

  (update-user [_ user-id attributes]
    (write-user
     #(->> {:update [:users]
            :set (dissoc attributes :id)
            :where [:= :id user-id]
            :returning [:*]}
           (query-one db-access ,,,)
           row->user)))

  (find-user-by-id [_ id]
    (->> {:select [:*]
          :from [:users]
          :where [:and
                  [:= :id id]
                  [:is :deleted_at nil]]
          :limit 1}
         (query-one db-access ,,,)
         row->user))

  (find-user-by-handle [_ handle]
    (find-user-by-handle* db-access handle nil))

  (find-user-by-handle [_ handle exclude-user-id]
    (find-user-by-handle* db-access handle exclude-user-id))

  (handle-available? [_ handle]
    (handle-available?* db-access handle nil))

  (handle-available? [_ handle exclude-user-id]
    (handle-available?* db-access handle exclude-user-id))

  (find-users-by-name [_ s]
    (find-users-by-name* db-access s nil))

  (find-users-by-name [_ s group-id]
    (find-users-by-name* db-access s group-id))

  (search-users-for-invitation [_ group-id query]
    (search-users-for-invitation* db-access group-id query))

  (list-users [_]
    (list-users* db-access nil))

  (list-users [_ params]
    (list-users* db-access params))

  (fuzzy-find-user [_ s]
    (fuzzy-find-user* db-access s nil))

  (fuzzy-find-user [_ s group-id]
    (fuzzy-find-user* db-access s group-id)))

(defn new-db-user-repository [db-access]
  (DbUserRepository. db-access))

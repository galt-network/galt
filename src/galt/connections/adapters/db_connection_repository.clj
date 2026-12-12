(ns galt.connections.adapters.db-connection-repository
  (:require
   [galt.connections.domain.connection-repository :refer [ConnectionRepository]]
   [galt.connections.domain.entities.connection :as connection]
   [galt.core.adapters.db-access :as db-access]
   [galt.core.adapters.db-result-transformations :refer [defaults ->local-date-time
                                                         transform-row]]))

(def connection-spec
  {:user_connections/requester_id defaults
   :user_connections/addressee_id defaults
   :user_connections/status [(first defaults) keyword]
   :user_connections/note defaults
   :user_connections/created_at [(first defaults) ->local-date-time]
   :user_connections/updated_at [(first defaults) ->local-date-time]})

(defn row->connection
  [row]
  (some->> row
           (transform-row connection-spec)
           connection/map->Connection))

(defn- request-connection-query
  [requester-id addressee-id note]
  (let [promote-condition [:and
                           [:= :user_connections.status "pending"]
                           [:= :user_connections.requester_id :excluded.addressee_id]
                           [:= :user_connections.addressee_id :excluded.requester_id]]]
    {:insert-into [:user_connections]
     :columns [:requester_id :addressee_id :status :note]
     :values [[requester-id addressee-id "pending" note]]
     :on-conflict [[:least :requester_id :addressee_id]
                   [:greatest :requester_id :addressee_id]]
     :do-update-set {:status [:case promote-condition "accepted" :else :user_connections.status]
                     :updated_at [:case promote-condition :current_timestamp
                                  :else :user_connections.updated_at]}
     :returning [:*]}))

(defn- mutual-expr
  [viewer-id]
  [:exists {:select [[[:inline 1]]]
            :from [[:user_connections :viewer_connections]]
            :where [:and
                    [:= :viewer_connections.status "accepted"]
                    [:or
                     [:and [:= :viewer_connections.requester_id viewer-id]
                      [:= :viewer_connections.addressee_id :users.id]]
                     [:and [:= :viewer_connections.addressee_id viewer-id]
                      [:= :viewer_connections.requester_id :users.id]]]]}])

(defn- mutual-viewer?
  [{:keys [user-id viewer-id]}]
  (boolean (and viewer-id (not= viewer-id user-id))))

(defn- people-from-where
  [{:keys [user-id viewer-id query common-only?]}]
  (let [search-pattern (when query (str "%" query "%"))
        conditions (cond-> [:and
                            [:= :connections.status "accepted"]
                            [:or
                             [:= :connections.requester_id user-id]
                             [:= :connections.addressee_id user-id]]]
                     search-pattern
                     (conj [:or
                            [:ilike :users.name search-pattern]
                            [:ilike :users.handle search-pattern]])

                     (and common-only? (mutual-viewer? {:user-id user-id
                                                        :viewer-id viewer-id}))
                     (conj (mutual-expr viewer-id)))]
    {:from [[:user_connections :connections]]
     :join [[:users :users]
            [:or
             [:and [:= :connections.requester_id user-id]
              [:= :users.id :connections.addressee_id]]
             [:and [:= :connections.addressee_id user-id]
              [:= :users.id :connections.requester_id]]]]
     :where conditions}))

(defn- list-people-query
  [{:keys [user-id viewer-id offset limit]
    :or {offset 0 limit 6}
    :as params}]
  (cond-> (assoc (people-from-where params)
                 :select (cond-> [[:users.id :id]
                                  [:users.name :name]
                                  [:users.handle :handle]
                                  [:users.avatar :avatar]]
                           (mutual-viewer? params)
                           (conj [(mutual-expr viewer-id) :mutual]))
                 :order-by [[[:lower :users.name] :asc] [:users.id :asc]]
                 :limit limit
                 :offset offset)))

(defn- count-people-query
  [params]
  (assoc (people-from-where params)
         :select [[[:count :*] :total]]))

(defn- row->person
  [row]
  {:id (:users/id row)
   :name (:users/name row)
   :handle (:users/handle row)
   :avatar (:users/avatar row)
   :mutual? (boolean (:mutual row))})

(defn- incoming-requests-query
  [{:keys [addressee-id offset limit]
    :or {offset 0 limit 6}}]
  {:select [[:users.id :id]
            [:users.name :name]
            [:users.handle :handle]
            [:users.avatar :avatar]
            [:user_connections.requester_id :requester_id]
            [:user_connections.addressee_id :addressee_id]
            [:user_connections.status :status]
            [:user_connections.note :note]
            [:user_connections.created_at :created_at]]
   :from [[:user_connections :user_connections]]
   :join [[:users :users] [:= :users.id :user_connections.requester_id]]
   :where [:and
           [:= :user_connections.addressee_id addressee-id]
           [:= :user_connections.status "pending"]]
   :order-by [[:user_connections.created_at :desc]
              :user_connections.requester_id]
   :limit limit
   :offset offset})

(defn- row->incoming-request
  [row]
  (let [created-at (:user_connections/created_at row)]
    {:id (:users/id row)
     :name (:users/name row)
     :handle (:users/handle row)
     :avatar (:users/avatar row)
     :requester-id (:user_connections/requester_id row)
     :addressee-id (:user_connections/addressee_id row)
     :status (some-> (:user_connections/status row) keyword)
     :note (:user_connections/note row)
     :created-at (when created-at (->local-date-time created-at))}))

(defrecord DbConnectionRepository [db-access]
  ConnectionRepository

  (find-connection [_ user-id other-user-id]
    (->> {:select [:*]
          :from [:user_connections]
          :where [:and
                  [:= [:least :requester_id :addressee_id]
                   [:least user-id other-user-id]]
                  [:= [:greatest :requester_id :addressee_id]
                   [:greatest user-id other-user-id]]]
          :limit 1}
         (db-access/query-one db-access ,,,)
         row->connection))

  (request-connection [_ requester-id addressee-id]
    (->> (request-connection-query requester-id addressee-id nil)
         (db-access/query-one db-access ,,,)
         row->connection))

  (request-connection [_ requester-id addressee-id note]
    (->> (request-connection-query requester-id addressee-id note)
         (db-access/query-one db-access ,,,)
         row->connection))

  (accept-connection [_ requester-id addressee-id]
    (->> {:update [:user_connections]
          :set {:status "accepted" :updated_at :current_timestamp}
          :where [:and
                  [:= :requester_id requester-id]
                  [:= :addressee_id addressee-id]
                  [:= :status "pending"]]
          :returning [:*]}
         (db-access/query-one db-access ,,,)
         row->connection))

  (deny-connection [_ requester-id addressee-id]
    (->> {:delete-from [:user_connections]
          :where [:and
                  [:= :requester_id requester-id]
                  [:= :addressee_id addressee-id]
                  [:= :status "pending"]]
          :returning [:*]}
         (db-access/query-one db-access ,,,)
         row->connection))

  (accept-all-incoming [_ addressee-id]
    (->> {:update [:user_connections]
          :set {:status "accepted" :updated_at :current_timestamp}
          :where [:and
                  [:= :addressee_id addressee-id]
                  [:= :status "pending"]]
          :returning [:*]}
         (db-access/query db-access ,,,)
         (map row->connection)))

  (deny-all-incoming [_ addressee-id]
    (->> {:delete-from [:user_connections]
          :where [:and
                  [:= :addressee_id addressee-id]
                  [:= :status "pending"]]
          :returning [:*]}
         (db-access/query db-access ,,,)
         (map row->connection)))

  (list-people [_ params]
    (->> (list-people-query params)
         (db-access/query db-access ,,,)
         (map row->person)
         vec))

  (count-people [_ params]
    (->> (count-people-query params)
         (db-access/query-one db-access ,,,)
         :total
         long))

  (list-incoming-requests [_ params]
    (->> (incoming-requests-query params)
         (db-access/query db-access ,,,)
         (map row->incoming-request)
         vec))

  (count-incoming-requests [_ addressee-id]
    (->> {:select [[[:count :*] :total]]
          :from [[:user_connections :user_connections]]
          :where [:and
                  [:= :user_connections.addressee_id addressee-id]
                  [:= :user_connections.status "pending"]]}
         (db-access/query-one db-access ,,,)
         :total
         long)))

(defn new-db-connection-repository
  [db-access]
  (DbConnectionRepository. db-access))

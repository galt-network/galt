(ns galt.groups.adapters.db-group-repository
  (:require
    [clojure.string :as str]
    [honey.sql.helpers :refer [where]]
    [galt.groups.domain.group-repository :as gr :refer [GroupRepository]]
    [galt.core.adapters.db-access :as db-access :refer [in-transaction]]
    [galt.groups.domain.entities.group :refer [map->Group]]
    [galt.users.adapters.db-user-repository :refer [row->user]]
    [galt.core.adapters.db-result-transformations :refer [transform-row defaults ->local-date-time]]
    [galt.groups.domain.entities.group-membership :refer [map->GroupMembership]])
  )


(def group-spec
  {:groups/id defaults
   :groups/name defaults
   :groups/description defaults
   :groups/avatar defaults
   :groups/created_at [(first defaults) ->local-date-time]
   :groups/deleted_at [(first defaults) ->local-date-time]
   :groups/location_id defaults})

(def group-membership-spec
  {:group_memberships/user_id defaults
   :group_memberships/group_id defaults
   :group_memberships/role [(first defaults) keyword]})

(defn- row->group
  [row]
  (some->> row
           (transform-row group-spec)
           map->Group))

(defn- row->membership
  [row]
  (some->> row
           (transform-row group-membership-spec)
           map->GroupMembership))

(defn- group-members-count
  []
  {:select [[[:count :*] :members]]
   :from [[:group_memberships :all_memberships]]
   :where [:= :all_memberships.group_id :groups.id]})

(defn- viewer-membership-expr
  [viewer-id]
  [:exists {:select [[[:inline 1]]]
            :from [[:group_memberships :viewer_memberships]]
            :where [:and
                    [:= :viewer_memberships.group_id :groups.id]
                    [:= :viewer_memberships.user_id viewer-id]]}])

(defn- viewer-can-see-mutual?
  [{:keys [user-id viewer-id]}]
  (boolean (and viewer-id (not= viewer-id user-id))))

(defn- user-groups-from-where
  [{:keys [user-id viewer-id query common-only?]}]
  (let [search-pattern (when query (str "%" query "%"))
        conditions (cond-> [:and
                            [:= :group_memberships.user_id user-id]
                            [:is :groups.deleted_at nil]]
                     search-pattern
                     (conj [:or
                            [:ilike :groups.name search-pattern]
                            [:ilike :group_memberships.role search-pattern]])

                     (and common-only? (viewer-can-see-mutual?
                                        {:user-id user-id :viewer-id viewer-id}))
                     (conj (viewer-membership-expr viewer-id)))]
    {:from [[:groups :groups]]
     :join [[:group_memberships :group_memberships]
            [:= :group_memberships.group_id :groups.id]]
     :where conditions}))

(defn- list-user-groups-query
  [{:keys [viewer-id offset limit] :or {offset 0 limit 6} :as params}]
  (cond-> (assoc (user-groups-from-where params)
                 :select (cond-> [[:groups.id :id]
                                  [:groups.name :name]
                                  [:groups.avatar :avatar]
                                  [:group_memberships.role :role]
                                  [(group-members-count) :members]]
                           (viewer-can-see-mutual? params)
                           (conj [(viewer-membership-expr viewer-id) :mutual]))
                 :order-by [[[:lower :groups.name] :asc] [:groups.id :asc]]
                 :limit limit
                 :offset offset)))

(defn- count-user-groups-query
  [params]
  (assoc (user-groups-from-where params)
         :select [[[:count :*] :total]]))

(defn- row->user-group
  [row]
  {:id (:groups/id row)
   :name (:groups/name row)
   :avatar (:groups/avatar row)
   :role (some-> (:group_memberships/role row) keyword)
   :members (long (or (:members row) 0))
   :mutual? (boolean (:mutual row))})

(def ^:private member-role-order
  {:founder 0 :admin 1 :member 2})

(defn- row->member
  [row]
  (assoc (row->user row)
         :role (some-> (or (:group_memberships/role row) (:role row)) keyword)))

(defn- member-order
  [{:keys [role name]}]
  [(get member-role-order role 3) (str/lower-case (or name ""))])

(defrecord DbGroupRepository [db-access]
  GroupRepository
  (add-group [_ founder-id group]
    (in-transaction
      db-access
      (fn [query]
        (query {:insert-into [:groups]
                :values [group]})
        (query {:insert-into [:group_memberships]
                :columns [:group_id :user_id :role]
                :values [[(:id group) founder-id "founder"]]})
        (->> {:select [:*] :from [:groups] :where [:= :id (:id group)]}
            query
            first
            row->group))))

  (find-group-by-id [_ id]
    (->> {:select [:*] :from [:groups] :where [:= :id id] :limit 1}
         (db-access/query db-access ,,,)
         (first ,,,)
         (row->group ,,,)))

  (update-group [_ group]
    (->> {:update [:groups]
          :set (dissoc group :id :created-at)
          :where [:= :id (:id group)]
          :returning [:*]}
         (db-access/query-one db-access ,,,)
         (row->group ,,,)))

  (add-user-to-group [_ group-id user-id role]
    (db-access/query db-access {:insert-into [:group-memberships]
                                :columns [:group_id :user_id :role]
                                :values [[group-id user-id (if (keyword? role)
                                                             (name role)
                                                             role)]]
                                :on-conflict [:group_id :user_id]
                                :do-nothing true}))

  (remove-user-from-group [_ group-id user-id]
    (db-access/query db-access {:delete-from [:group_memberships]
                                :where [:and
                                        [:= :group_id group-id]
                                        [:= :user_id user-id]]}))

  (find-groups-by-user [_ user-id]
    (->> {:select [:groups.*]
          :from [:groups]
          :join [:group_memberships [:= :groups.id :group_memberships.group_id]]
          :where [:and
                  [:= :group_memberships.user_id user-id]
                  [:is :groups.deleted_at nil]]}
         (db-access/query db-access ,,,)
         (map row->group ,,,)))

  (list-user-groups [_ params]
    (->> (list-user-groups-query params)
         (db-access/query db-access ,,,)
         (map row->user-group)
         vec))

  (count-user-groups [_ params]
    (->> (count-user-groups-query params)
         (db-access/query-one db-access ,,,)
         :total
         long))

  (list-members [_ group-id]
    (->> {:select [:users.*
                   [:group_memberships.role :role]]
          :from [[:users :users]]
          :join [[:group_memberships :group_memberships]
                 [:= :users.id :group_memberships.user_id]]
          :where [:= :group_memberships.group_id group-id]}
         (db-access/query db-access ,,,)
         (map row->member ,,,)
         (sort-by member-order ,,,)
         vec))

  (list-users [_ group-id {:keys [limit]}]
    (let [sql {:select [:users.*]
               :from [:users]
               :join [:group_memberships [:and
                                          [:= :group_memberships/group_id group-id]
                                          [:= :users/id :group_memberships/user_id]]]}]
      (->> (db-access/query db-access
                  (cond-> sql
                    limit (assoc ,,, :limit limit)))
           (map row->user))))

  (list-groups [_ {:keys [query name founder-id user-id limit offset include-deleted?]
                   :or {limit 10 offset 0}}]
    (let [base-q (cond-> {:select-distinct-on [[:groups.id] :groups.*]
                          :from [:groups]
                          :join [:group_memberships [:= :group_memberships.group_id :groups.id]]
                          :where [:and [:= 1 1]]
                          :order-by [:groups.id :groups.created_at]
                          :limit limit
                          :offset offset}
                    (not include-deleted?) (update :where conj [:is :groups.deleted_at nil]))
          final-q (cond-> base-q
                    query (where [:ilike :groups.name (str "%" query "%")])
                    name (where [:= :groups.name name])
                    founder-id (where [:and [:= :user_id founder-id] [:= :role "founder"]])
                    user-id (where [:= :user_id user-id]))]
      (->> (db-access/query db-access final-q)
           (map row->group ,,,))))

  (find-membership-by-user [_ group-id user-id]
    (->> {:select [:group_memberships.*]
          :from [:group_memberships]
          :where [:and [:= :group_id group-id] [:= :user_id user-id]]}
         (db-access/query db-access ,,,)
         (first ,,,)
         (row->membership ,,,)))

  (set-group-deleted-at [_ group-id deleted-at]
    (->> {:update [:groups]
          :set {:deleted_at deleted-at}
          :where [:= :id group-id]
          :returning [:*]}
         (db-access/query-one db-access ,,,)
         (row->group ,,,))))

(def last-db (atom nil))

(defn new-group-repository [db-access]
  (reset! last-db (DbGroupRepository. db-access))
  (DbGroupRepository. db-access))

(comment
  (gr/find-group-by-id @last-db (parse-uuid "0199020b-2203-70a6-a6fe-9975337fa679"))
  (gr/find-membership-by-user @last-db (parse-uuid "0199020b-2203-70a6-a6fe-9975337fa679") (parse-uuid "4f62d3a0-0690-496a-9c43-a3f2561e51f6")))

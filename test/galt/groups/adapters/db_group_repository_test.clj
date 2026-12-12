(ns galt.groups.adapters.db-group-repository-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.core.adapters.db-access :as db]
   [galt.groups.adapters.db-group-repository :as db-repo]
   [galt.groups.domain.group-repository :as repo]
   [honey.sql :as sql]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")
(def carol #uuid "01900000-0000-7000-8000-000000000103")
(def group-id #uuid "01900000-0000-7000-8000-000000000201")

(defn- fake-db
  ([rows] (fake-db rows (atom [])))
  ([rows queries]
   (reify db/DbAccess
     (query [_ q]
       (swap! queries conj q)
       rows)
     (query-one [_ q]
       (swap! queries conj q)
       (first rows))
     (in-transaction [_ callback] (callback (fn [_] rows))))))

(defn- executed-sql
  [queries]
  (sql/format (last @queries)))

(defn- formatted
  [queries]
  (first (executed-sql queries)))

(defn- group-row
  [overrides]
  (merge {:groups/id group-id
          :groups/name "Austin Bitcoin"
          :groups/description "A group"
          :groups/avatar "groups/avatar.png"
          :groups/location_id 5}
         overrides))

(deftest adding-a-group-returns-the-stored-group-with-its-avatar
  (let [queries (atom [])
        repository (db-repo/new-group-repository (fake-db [(group-row nil)] queries))
        created (repo/add-group repository alice {:id group-id
                                                  :name "Austin Bitcoin"
                                                  :description "A group"
                                                  :avatar "groups/avatar.png"})]
    (is (= "groups/avatar.png" (:avatar created)))
    (is (= "Austin Bitcoin" (:name created)))
    (is (= 5 (:location-id created)))
    (is (record? created))))

(deftest finding-a-group-by-id-keeps-its-avatar
  (let [repository (db-repo/new-group-repository (fake-db [(group-row nil)] (atom [])))
        found (repo/find-group-by-id repository group-id)]
    (is (= "groups/avatar.png" (:avatar found)))
    (is (= group-id (:id found)))
    (is (nil? (:deleted-at found)))
    (is (record? found))))

(deftest a-missing-group-is-nil
  (let [repository (db-repo/new-group-repository (fake-db [] (atom [])))]
    (is (nil? (repo/find-group-by-id repository group-id)))))

(deftest a-missing-membership-is-nil
  (let [repository (db-repo/new-group-repository (fake-db [] (atom [])))]
    (is (nil? (repo/find-membership-by-user repository group-id alice)))))

(deftest updating-a-missing-group-is-nil
  (let [repository (db-repo/new-group-repository (fake-db [] (atom [])))]
    (is (nil? (repo/update-group repository {:id group-id
                                            :name "Missing"
                                            :description "A group"})))))

(deftest reading-a-soft-deleted-group-maps-its-deletion-time
  (let [deleted-at (java.sql.Timestamp/valueOf "2026-12-12 15:00:00")
        repository (db-repo/new-group-repository
                    (fake-db [(group-row {:groups/deleted_at deleted-at})] (atom [])))
        found (repo/find-group-by-id repository group-id)]
    (is (= (.toLocalDateTime deleted-at) (:deleted-at found)))
    (is (record? found))))

(deftest listing-groups-keeps-their-avatars
  (let [queries (atom [])
        repository (db-repo/new-group-repository (fake-db [(group-row nil)] queries))
        groups (repo/list-groups repository {:limit 10 :offset 0})]
    (is (= ["groups/avatar.png"] (mapv :avatar groups)))
    (is (every? record? groups))
    (is (re-find #"groups.deleted_at IS NULL" (formatted queries)))))

(deftest validation-listings-can-include-soft-deleted-groups
  (testing "the default hides soft-deleted Groups"
    (let [queries (atom [])
          repository (db-repo/new-group-repository (fake-db [(group-row nil)] queries))]
      (repo/list-groups repository {:name "Austin Bitcoin"})
      (is (re-find #"groups.deleted_at IS NULL" (formatted queries)))))
  (testing "create and update validation includes soft-deleted Groups"
    (let [queries (atom [])
          repository (db-repo/new-group-repository (fake-db [(group-row nil)] queries))]
      (repo/list-groups repository {:name "Austin Bitcoin" :include-deleted? true})
      (is (not (re-find #"groups.deleted_at IS NULL" (formatted queries))))
      (is (re-find #"(?i)groups\.name = \?" (formatted queries))))))

(deftest listing-a-users-groups-keeps-their-avatars-and-hides-deleted-groups
  (let [queries (atom [])
        repository (db-repo/new-group-repository (fake-db [(group-row nil)] queries))
        groups (repo/find-groups-by-user repository alice)]
    (is (= ["groups/avatar.png"] (mapv :avatar groups)))
    (is (every? record? groups))
    (is (re-find #"groups.deleted_at IS NULL" (formatted queries)))))

(deftest setting-the-deletion-time-returns-the-reread-group
  (let [deleted-at (java.time.LocalDateTime/of 2026 12 12 15 0)
        queries (atom [])
        repository (db-repo/new-group-repository
                    (fake-db [(group-row {:groups/deleted_at
                                          (java.sql.Timestamp/valueOf
                                           "2026-12-12 15:00:00")})]
                             queries))
        deleted (repo/set-group-deleted-at repository group-id deleted-at)
        statement (formatted queries)]
    (is (= deleted-at (:deleted-at deleted)))
    (is (record? deleted))
    (testing "the deletion time is stored and the row read back"
      (is (re-find #"(?i)update groups" statement))
      (is (re-find #"(?i)deleted_at = \?" statement))
      (is (re-find #"(?i)returning \*" statement)))))

(deftest clearing-the-deletion-time-reestablishes-the-group
  (let [queries (atom [])
        repository (db-repo/new-group-repository
                    (fake-db [(group-row {:groups/deleted_at nil})] queries))
        reestablished (repo/set-group-deleted-at repository group-id nil)
        statement (formatted queries)]
    (is (nil? (:deleted-at reestablished)))
    (is (record? reestablished))
    (is (re-find #"(?i)update groups" statement))
    (is (re-find #"(?i)deleted_at = (NULL|\?)" statement))))

(deftest updating-a-group-returns-the-reread-record
  (let [queries (atom [])
        repository (db-repo/new-group-repository
                     (fake-db [(group-row {:groups/name "Updated"
                                           :groups/avatar "groups/new.png"})]
                              queries))
        updated (repo/update-group repository {:id group-id
                                               :name "Updated"
                                               :description "A group"
                                               :avatar "groups/new.png"
                                               :location-id 5})
        statement (formatted queries)]
    (is (= "groups/new.png" (:avatar updated)))
    (is (= "Updated" (:name updated)))
    (is (record? updated))
    (testing "the update reads the stored row back"
      (is (re-find #"(?i)update groups" statement))
      (is (re-find #"(?i)returning \*" statement)))))

(deftest listing-group-members-carries-each-role
  (let [queries (atom [])
        repository (db-repo/new-group-repository
                    (fake-db [{:users/id alice
                               :users/name "Alan"
                               :users/handle "Alan"
                               :role "member"}
                              {:users/id bob
                               :users/name "Grace"
                               :users/handle "Grace"
                               :role "founder"}]
                             queries))
        members (repo/list-members repository group-id)
        statement (formatted queries)]
    (testing "Founders come first and every Member keeps their role"
      (is (= [[bob :founder] [alice :member]]
             (mapv (juxt :id :role) members))))
    (testing "the membership role is selected and joined for the Group"
      (is (re-find #"(?i)join group_memberships" statement))
      (is (re-find #"(?i)group_memberships\.role" statement))
      (is (re-find #"(?i)group_memberships\.group_id = \?" statement)))))

(deftest group-members-read-the-namespaced-membership-role
  (let [queries (atom [])
        repository (db-repo/new-group-repository
                    (fake-db [{:users/id alice
                               :users/name "Alan"
                               :users/handle "Alan"
                               :group_memberships/role "founder"}
                              {:users/id bob
                               :users/name "Grace"
                               :users/handle "Grace"
                               :group_memberships/role "admin"}
                              {:users/id carol
                               :users/name "Linus"
                               :users/handle "Linus"
                               :group_memberships/role "member"}]
                              queries))
        members (repo/list-members repository group-id)]
    (is (= [[alice :founder] [bob :admin] [carol :member]]
           (mapv (juxt :id :role) members)))
    (testing "the aliased membership role is selected for the Group"
      (is (re-find #"(?i)group_memberships\.role" (formatted queries))))))

(deftest user-groups-carry-role-member-count-and-mutual-flags
  (let [queries (atom [])
        repository (db-repo/new-group-repository
                    (fake-db [{:groups/id group-id
                               :groups/name "Austin Bitcoin"
                               :groups/avatar "public/group.png"
                               :group_memberships/role "founder"
                               :members 148
                               :mutual 1}]
                             queries))
        groups (repo/list-user-groups repository
                                      {:user-id alice
                                       :viewer-id bob
                                       :query "Founder"
                                       :offset 6
                                       :limit 6
                                       :common-only? true})
        statement (formatted queries)
        params (rest (executed-sql queries))]
    (is (= [{:id group-id
             :name "Austin Bitcoin"
             :avatar "public/group.png"
             :role :founder
             :members 148
             :mutual? true}]
           groups))
    (testing "the membership role and the group details are selected"
      (is (re-find #"(?i)from groups" statement))
      (is (re-find #"(?i)join group_memberships" statement))
      (is (re-find #"(?i)group_memberships\.role" statement))
      (is (re-find #"(?i)group_memberships\.user_id = \?" statement)))
    (testing "member counts are computed in SQL"
      (is (re-find #"(?i)count\(\*\)" statement))
      (is (re-find #"(?i)all_memberships\.group_id = groups\.id" statement)))
    (testing "search matches the Group name or the owner's role"
      (is (re-find #"(?i)groups\.name ilike \?" statement))
      (is (re-find #"(?i)group_memberships\.role ilike \?" statement)))
    (testing "soft-deleted Groups are not listed"
      (is (re-find #"groups.deleted_at IS NULL" statement)))
    (testing "the common filter requires the viewer's own membership"
      (is (re-find #"(?i)exists" statement))
      (is (re-find #"(?i)viewer_memberships\.user_id = \?" statement)))
    (testing "paging is pushed into SQL"
      (is (re-find #"(?i)limit \?" statement))
      (is (re-find #"(?i)offset \?" statement))
      (is (some #{6} params))
      (is (re-find #"(?i)order by lower\(groups\.name\)" statement)))))

(deftest counting-user-groups-applies-the-same-filters
  (let [queries (atom [])
        repository (db-repo/new-group-repository
                    (fake-db [{:total 8}] queries))
        total (repo/count-user-groups repository
                                      {:user-id alice
                                       :viewer-id bob
                                       :query "admin"
                                       :common-only? true})
        statement (formatted queries)]
    (is (= 8 total))
    (is (re-find #"(?i)count\(\*\) as total" statement))
    (is (re-find #"(?i)group_memberships\.role ilike \?" statement))
    (is (re-find #"(?i)viewer_memberships" statement))
    (is (re-find #"(?i)group_memberships\.user_id = \?" statement))
    (is (re-find #"groups.deleted_at IS NULL" statement))
    (is (not (re-find #"(?i)limit" statement)))))

(deftest own-profile-groups-do-not-compute-mutual-membership
  (let [queries (atom [])
        repository (db-repo/new-group-repository (fake-db [] queries))]
    (repo/list-user-groups repository {:user-id alice :limit 6})
    (let [statement (formatted queries)]
      (is (not (re-find #"(?i)viewer_memberships" statement)))
      (is (not (re-find #"(?i)mutual" statement))))))

(deftest adding-a-member-is-safe-to-repeat-and-stores-the-role-as-text
  (let [queries (atom [])
        repository (db-repo/new-group-repository (fake-db [] queries))]
    (repo/add-user-to-group repository group-id alice :member)
    (let [statement (formatted queries)
          params (rest (executed-sql queries))]
      (testing "approving an existing Member never changes their role"
        (is (re-find #"(?i)insert into group_memberships" statement))
        (is (re-find #"(?i)on conflict \(group_id, user_id\)" statement))
        (is (re-find #"(?i)do nothing" statement)))
      (testing "a keyword role is written as the database stores it"
        (is (some #{"member"} params))))))

(deftest removing-a-member-targets-the-group-and-user
  (let [queries (atom [])
        repository (db-repo/new-group-repository (fake-db [] queries))]
    (repo/remove-user-from-group repository group-id bob)
    (let [statement (formatted queries)
          params (rest (executed-sql queries))]
      (is (re-find #"(?i)delete from group_memberships" statement))
      (is (some #{group-id} params))
      (is (some #{bob} params)))))

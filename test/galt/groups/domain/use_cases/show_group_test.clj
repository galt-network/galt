(ns galt.groups.domain.use-cases.show-group-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.groups.domain.entities.group-membership :as membership]
   [galt.groups.domain.use-cases.show-group :as show-group]
   [java-time.api :as jt]))

(def ^:private group-id #uuid "01900000-0000-7000-8000-000000000201")
(def ^:private founder-id #uuid "01900000-0000-7000-8000-000000000301")
(def ^:private admin-id #uuid "01900000-0000-7000-8000-000000000302")
(def ^:private member-id #uuid "01900000-0000-7000-8000-000000000303")
(def ^:private outsider-id #uuid "01900000-0000-7000-8000-000000000304")
(def ^:private target-id #uuid "01900000-0000-7000-8000-000000000305")
(def ^:private now (jt/local-date-time 2026 12 12 15 0))
(def ^:private deleted-at (jt/local-date-time 2026 12 12 14 0))

(def ^:private group
  {:id group-id :name "Austin Bitcoin" :description "A group" :location-id nil})

(defn- membership-of
  [user-id]
  (cond
    (= user-id founder-id) (membership/new-group-membership user-id group-id :founder)
    (= user-id admin-id) (membership/new-group-membership user-id group-id :admin)
    (= user-id member-id) (membership/new-group-membership user-id group-id :member)))

(defn- deps
  [& {:as overrides}]
  (merge {:find-group-by-id (fn [id] (when (= id group-id) group))
          :find-location-by-id (constantly nil)
          :find-country-by-code (constantly nil)
          :find-membership-by-user (fn [_ user-id] (membership-of user-id))
          :list-members (constantly [{:id founder-id :name "Ada" :role :founder}])
          :list-events (constantly [])
          :locations-by-id (constantly [])
          :find-join-request (constantly nil)
          :list-join-requests (constantly [])
          :find-invitation (constantly nil)
          :list-invitations (constantly [])
          :search-users-for-invitation (constantly [])}
         overrides))

(defn- show
  [deps user-id]
  (show-group/show-group-use-case deps
                                  {:group-id group-id
                                   :viewing-user-id user-id
                                   :invite-query (:invite-query deps)
                                   :now now}))

(deftest founders-and-admins-see-the-pending-join-requests
  (doseq [user-id [founder-id admin-id]]
    (let [requests [{:id target-id :name "Kurt Godel" :handle "KurtGodel"}]
          [status result errors] (show (deps :list-join-requests (constantly requests))
                                       user-id)]
      (is (= :ok status) (pr-str user-id))
      (is (nil? errors))
      (is (= requests (:join-requests result))))))

(deftest members-and-non-members-do-not-load-join-requests
  (doseq [user-id [member-id outsider-id nil]]
    (let [called? (atom false)
          [status result _] (show (deps :list-join-requests (fn [_]
                                                              (reset! called? true)
                                                              []))
                                  user-id)]
      (is (= :ok status) (pr-str user-id))
      (is (empty? (:join-requests result)))
      (is (false? @called?) (pr-str user-id)))))

(deftest a-non-member-sees-their-own-pending-request
  (let [request {:group-id group-id :user-id outsider-id}
        [status result _] (show (deps :find-join-request (fn [_ user-id]
                                                           (when (= user-id outsider-id)
                                                             request)))
                                outsider-id)]
    (is (= :ok status))
    (is (= request (:join-request result)))))

(deftest members-do-not-load-a-join-request
  (doseq [user-id [founder-id admin-id member-id]]
    (let [called? (atom false)
          [_ result _] (show (deps :find-join-request (fn [& _]
                                                        (reset! called? true)
                                                        nil))
                             user-id)]
      (is (nil? (:join-request result)) (pr-str user-id))
      (is (false? @called?) (pr-str user-id)))))

(deftest the-founder-may-open-a-soft-deleted-group
  (let [deleted-group (assoc group :deleted-at deleted-at)
        [status result error] (show (deps :find-group-by-id
                                          (constantly deleted-group))
                                    founder-id)]
    (is (= :ok status))
    (is (nil? error))
    (is (= deleted-group (:group result)))))

(deftest everyone-else-gets-not-found-for-a-soft-deleted-group
  (let [deleted-group (assoc group :deleted-at deleted-at)]
    (doseq [user-id [nil admin-id member-id outsider-id]]
      (let [[status result error] (show (deps :find-group-by-id
                                              (constantly deleted-group))
                                        user-id)]
        (is (= :error status) (pr-str user-id))
        (is (nil? result))
        (is (= {:not-found true} error))))))

(deftest an-active-group-still-renders-for-everyone
  (doseq [user-id [nil founder-id admin-id member-id outsider-id]]
    (let [[status result error] (show (deps) user-id)]
      (is (= :ok status) (pr-str user-id))
      (is (= group (:group result)))
      (is (nil? error)))))

(deftest a-missing-group-is-not-found
  (let [[status result errors] (show (deps :find-group-by-id (constantly nil)) nil)]
    (is (= :error status))
    (is (nil? result))
    (is (= {:not-found true} errors))))

(deftest a-non-member-sees-their-own-pending-invitation
  (let [invitation {:group-id group-id :user-id outsider-id :inviter-id founder-id}
        [status result _] (show (deps :find-invitation (fn [_ user-id]
                                                         (when (= user-id outsider-id)
                                                           invitation)))
                                outsider-id)]
    (is (= :ok status))
    (is (= invitation (:invitation result)))))

(deftest members-do-not-load-an-invitation
  (doseq [user-id [founder-id admin-id member-id]]
    (let [called? (atom false)
          [_ result _] (show (deps :find-invitation (fn [& _]
                                                      (reset! called? true)
                                                      nil))
                             user-id)]
      (is (nil? (:invitation result)) (pr-str user-id))
      (is (false? @called?) (pr-str user-id)))))

(deftest founders-and-admins-see-the-pending-invitations
  (doseq [user-id [founder-id admin-id]]
    (let [invitations [{:id target-id :name "Kurt Godel" :handle "KurtGodel"}]
          [status result errors] (show (deps :list-invitations (constantly invitations))
                                       user-id)]
      (is (= :ok status) (pr-str user-id))
      (is (nil? errors))
      (is (= invitations (:invitations result))))))

(deftest members-and-non-members-do-not-load-invitations
  (doseq [user-id [member-id outsider-id nil]]
    (let [called? (atom false)
          [status result _] (show (deps :list-invitations (fn [_]
                                                            (reset! called? true)
                                                            []))
                                  user-id)]
      (is (= :ok status) (pr-str user-id))
      (is (empty? (:invitations result)))
      (is (false? @called?) (pr-str user-id)))))

(deftest managers-search-invite-candidates-and-mark-invited-users
  (let [invited {:id target-id :name "Kurt Godel" :handle "KurtGodel"}
        outsider {:id outsider-id :name "Alan Turing" :handle "AlanTuring"}
        [status result _] (show (deps :invite-query "Kurt"
                                      :list-invitations (constantly [invited])
                                      :search-users-for-invitation
                                      (fn [gid query]
                                        (is (= group-id gid))
                                        (is (= "Kurt" query))
                                        [invited outsider]))
                            founder-id)]
    (is (= :ok status))
    (is (= "Kurt" (:invite-query result)))
    (is (= [{:id target-id :name "Kurt Godel" :handle "KurtGodel" :invited? true}
            {:id outsider-id :name "Alan Turing" :handle "AlanTuring" :invited? false}]
           (:invite-candidates result)))))

(deftest members-and-non-members-do-not-search-invite-candidates
  (doseq [user-id [member-id outsider-id nil]]
    (let [called? (atom false)
          [_ result _] (show (deps :invite-query "Kurt"
                                   :search-users-for-invitation
                                   (fn [& _]
                                     (reset! called? true)
                                     []))
                             user-id)]
      (is (empty? (:invite-candidates result)) (pr-str user-id))
      (is (false? @called?) (pr-str user-id)))))

(deftest a-blank-invite-query-does-not-search-invite-candidates
  (let [called? (atom false)
        [_ result _] (show (deps :invite-query "  "
                                 :search-users-for-invitation
                                 (fn [& _]
                                   (reset! called? true)
                                   []))
                           founder-id)]
    (is (empty? (:invite-candidates result)))
    (is (false? @called?))))

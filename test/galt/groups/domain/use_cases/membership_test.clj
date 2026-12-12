(ns galt.groups.domain.use-cases.membership-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.groups.domain.entities.group-membership :as group-membership]
   [galt.groups.domain.use-cases.membership :as membership]))

(def ^:private group-id #uuid "01900000-0000-7000-8000-000000000201")
(def ^:private founder-id #uuid "01900000-0000-7000-8000-000000000301")
(def ^:private admin-id #uuid "01900000-0000-7000-8000-000000000302")
(def ^:private member-id #uuid "01900000-0000-7000-8000-000000000303")
(def ^:private outsider-id #uuid "01900000-0000-7000-8000-000000000304")
(def ^:private target-id #uuid "01900000-0000-7000-8000-000000000305")

(defn- membership
  [user-id role]
  (group-membership/new-group-membership user-id group-id role))

(defn- members
  []
  (atom [(membership founder-id :founder)
         (membership admin-id :admin)
         (membership member-id :member)]))

(defn- requests
  []
  (atom {}))

(defn- deps
  [members requests & {:keys [invitations] :as overrides}]
  (let [invitations (or invitations (atom {}))]
    (merge {:find-group-by-id (fn [id] (when (= id group-id) {:id group-id}))
            :find-membership-by-user (fn [gid user-id]
                                       (when (= gid group-id)
                                         (some #(when (= user-id (:user-id %)) %) @members)))
            :find-user-by-id (fn [user-id] {:id user-id :name "Target"})
            :find-join-request (fn [gid user-id]
                                 (when (= gid group-id)
                                   (get @requests [gid user-id])))
            :add-join-request (fn [gid user-id]
                                (let [request {:group-id gid :user-id user-id}]
                                  (swap! requests #(if (contains? % [gid user-id])
                                                     %
                                                     (assoc % [gid user-id] request)))
                                  request))
            :delete-join-request (fn [gid user-id]
                                   (swap! requests dissoc [gid user-id]))
            :find-invitation (fn [gid user-id]
                               (when (= gid group-id)
                                 (get @invitations [gid user-id])))
            :add-invitation (fn [gid user-id inviter-id]
                              (let [invitation {:group-id gid
                                                :user-id user-id
                                                :inviter-id inviter-id}]
                                (swap! invitations #(if (contains? % [gid user-id])
                                                      %
                                                      (assoc % [gid user-id] invitation)))
                                invitation))
            :delete-invitation (fn [gid user-id]
                                 (swap! invitations dissoc [gid user-id]))
            :add-user-to-group (fn [_gid user-id role]
                                 (swap! members
                                        (fn [rows]
                                          (if (some #(= user-id (:user-id %)) rows)
                                            rows
                                            (conj rows (membership user-id role))))))
            :remove-user-from-group (fn [gid user-id]
                                      (swap! members #(vec (remove (fn [m] (= user-id (:user-id m))) %))))}
           (dissoc overrides :invitations))))

(deftest a-non-member-may-request-to-join
  (let [members (members)
        requests (requests)
        [status result errors] (membership/request-to-join-use-case
                                (deps members requests)
                                {:group-id group-id :user-id outsider-id})]
    (is (= :ok status))
    (is (= outsider-id (:user-id result)))
    (is (nil? errors))
    (is (= [[group-id outsider-id]] (keys @requests)))))

(deftest a-member-cannot-request-to-join
  (doseq [user-id [founder-id admin-id member-id]]
    (let [members (members)
          requests (requests)
          [status _ errors] (membership/request-to-join-use-case
                             (deps members requests)
                             {:group-id group-id :user-id user-id})]
      (is (= :error status) (pr-str user-id))
      (is (:forbidden errors))
      (is (empty? @requests)))))

(deftest a-repeated-request-keeps-one-pending-request
  (let [members (members)
        requests (requests)
        deps (deps members requests)]
    (membership/request-to-join-use-case deps {:group-id group-id :user-id outsider-id})
    (let [[status _ errors] (membership/request-to-join-use-case
                             deps {:group-id group-id :user-id outsider-id})]
      (is (= :ok status))
      (is (nil? errors))
      (is (= 1 (count @requests))))))

(deftest a-request-needs-an-existing-group
  (let [members (members)
        requests (requests)
        [status _ errors] (membership/request-to-join-use-case
                           (deps members requests :find-group-by-id (constantly nil))
                           {:group-id group-id :user-id outsider-id})]
    (is (= :error status))
    (is (:not-found errors))
    (is (empty? @requests))))

(deftest founders-and-admins-approve-a-pending-request
  (doseq [actor-id [founder-id admin-id]]
    (let [members (members)
          requests (atom {[group-id target-id] {:group-id group-id :user-id target-id}})
          [status _ errors] (membership/approve-join-request-use-case
                             (deps members requests)
                             {:group-id group-id :actor-id actor-id :user-id target-id})
          target (some #(when (= target-id (:user-id %)) %) @members)]
      (is (= :ok status) (pr-str actor-id))
      (is (nil? errors))
      (is (= :member (:role target)))
      (is (empty? @requests)))))

(deftest a-member-cannot-approve-a-request
  (let [members (members)
        requests (atom {[group-id target-id] {:group-id group-id :user-id target-id}})
        [status _ errors] (membership/approve-join-request-use-case
                           (deps members requests)
                           {:group-id group-id :actor-id member-id :user-id target-id})]
    (is (= :error status))
    (is (:forbidden errors))
    (is (contains? @requests [group-id target-id]))
    (is (not-any? #(= target-id (:user-id %)) @members))))

(deftest approving-an-existing-member-is-rejected
  (let [members (atom [(membership founder-id :founder)
                       (membership member-id :member)])
        requests (atom {[group-id member-id] {:group-id group-id :user-id member-id}})
        [status _ errors] (membership/approve-join-request-use-case
                           (deps members requests)
                           {:group-id group-id :actor-id founder-id :user-id member-id})]
    (is (= :error status))
    (is (= :already-member (:conflict errors)))
    (is (= [:founder :member] (mapv :role @members)))
    (is (contains? @requests [group-id member-id]))))

(deftest approving-without-a-pending-request-is-not-found
  (let [members (members)
        requests (requests)
        [status _ errors] (membership/approve-join-request-use-case
                           (deps members requests)
                           {:group-id group-id :actor-id founder-id :user-id target-id})]
    (is (= :error status))
    (is (:not-found errors))
    (is (not-any? #(= target-id (:user-id %)) @members))))

(deftest founders-and-admins-decline-a-pending-request
  (doseq [actor-id [founder-id admin-id]]
    (let [members (members)
          requests (atom {[group-id target-id] {:group-id group-id :user-id target-id}})
          [status _ errors] (membership/decline-join-request-use-case
                             (deps members requests)
                             {:group-id group-id :actor-id actor-id :user-id target-id})]
      (is (= :ok status) (pr-str actor-id))
      (is (nil? errors))
      (is (empty? @requests))
      (is (not-any? #(= target-id (:user-id %)) @members)))))

(deftest a-member-cannot-decline-a-request
  (let [members (members)
        requests (atom {[group-id target-id] {:group-id group-id :user-id target-id}})
        [status _ errors] (membership/decline-join-request-use-case
                           (deps members requests)
                           {:group-id group-id :actor-id member-id :user-id target-id})]
    (is (= :error status))
    (is (:forbidden errors))
    (is (contains? @requests [group-id target-id]))))

(deftest members-and-admins-may-leave-the-group
  (doseq [user-id [admin-id member-id]]
    (let [members (members)
          [status _ errors] (membership/leave-group-use-case
                             (deps members (requests))
                             {:group-id group-id :user-id user-id})]
      (is (= :ok status) (pr-str user-id))
      (is (nil? errors))
      (is (not-any? #(= user-id (:user-id %)) @members)))))

(deftest a-founder-cannot-leave-the-group
  (let [members (members)
        [status _ errors] (membership/leave-group-use-case
                           (deps members (requests))
                           {:group-id group-id :user-id founder-id})]
    (is (= :error status))
    (is (:forbidden errors))
    (is (some #(= founder-id (:user-id %)) @members))))

(deftest a-non-member-cannot-leave-the-group
  (let [members (members)
        [status _ errors] (membership/leave-group-use-case
                           (deps members (requests))
                           {:group-id group-id :user-id outsider-id})]
    (is (= :error status))
    (is (:forbidden errors))))

(deftest a-founder-removes-admins-and-members
  (doseq [user-id [admin-id member-id]]
    (let [members (members)
          [status _ errors] (membership/remove-member-use-case
                             (deps members (requests))
                             {:group-id group-id :actor-id founder-id :user-id user-id})]
      (is (= :ok status) (pr-str user-id))
      (is (nil? errors))
      (is (not-any? #(= user-id (:user-id %)) @members)))))

(deftest an-admin-removes-a-member-only
  (let [members (members)
        [status _ errors] (membership/remove-member-use-case
                           (deps members (requests))
                           {:group-id group-id :actor-id admin-id :user-id member-id})]
    (is (= :ok status))
    (is (nil? errors))
    (is (not-any? #(= member-id (:user-id %)) @members)))
  (doseq [user-id [founder-id admin-id]]
    (let [members (members)
          [status _ errors] (membership/remove-member-use-case
                             (deps members (requests))
                             {:group-id group-id :actor-id admin-id :user-id user-id})]
      (is (= :error status) (pr-str user-id))
      (is (:forbidden errors))
      (is (some #(= user-id (:user-id %)) @members)))))

(deftest members-and-non-members-cannot-remove-members
  (doseq [actor-id [member-id outsider-id]]
    (let [members (members)
          [status _ errors] (membership/remove-member-use-case
                             (deps members (requests))
                             {:group-id group-id :actor-id actor-id :user-id member-id})]
      (is (= :error status) (pr-str actor-id))
      (is (:forbidden errors))
      (is (some #(= member-id (:user-id %)) @members)))))

(deftest a-founder-cannot-remove-the-founder
  (let [members (members)
        [status _ errors] (membership/remove-member-use-case
                           (deps members (requests))
                           {:group-id group-id :actor-id founder-id :user-id founder-id})]
    (is (= :error status))
    (is (:forbidden errors))
    (is (some #(= founder-id (:user-id %)) @members))))

(deftest membership-changes-need-an-existing-group
  (doseq [action [membership/leave-group-use-case
                  membership/remove-member-use-case]]
    (let [members (members)
          [status _ errors] (action (deps members (requests)
                                             :find-group-by-id (constantly nil))
                                    {:group-id group-id
                                     :actor-id founder-id
                                     :user-id member-id})]
      (is (= :error status))
      (is (:not-found errors)))))

(defn- invitation
  [inviter-id user-id]
  {:group-id group-id :user-id user-id :inviter-id inviter-id})

(deftest founders-and-admins-invite-a-user
  (doseq [actor-id [founder-id admin-id]]
    (let [members (members)
          requests (requests)
          invitations (atom {})
          deps (deps members requests :invitations invitations)
          [status result errors] (membership/invite-user-use-case
                                  deps
                                  {:group-id group-id
                                   :actor-id actor-id
                                   :user-id outsider-id})]
      (is (= :ok status) (pr-str actor-id))
      (is (nil? errors))
      (is (= outsider-id (:user-id result)))
      (is (= actor-id (get-in @invitations [[group-id outsider-id] :inviter-id]))
          (pr-str actor-id)))))

(deftest a-repeated-invitation-keeps-one-pending-invitation
  (let [members (members)
        requests (requests)
        invitations (atom {})
        deps (deps members requests :invitations invitations)]
    (membership/invite-user-use-case deps {:group-id group-id
                                           :actor-id founder-id
                                           :user-id outsider-id})
    (let [[status _ errors] (membership/invite-user-use-case
                             deps {:group-id group-id
                                   :actor-id admin-id
                                   :user-id outsider-id})]
      (is (= :ok status))
      (is (nil? errors))
      (is (= 1 (count @invitations)))
      (testing "the first inviter is kept"
        (is (= founder-id (get-in @invitations [[group-id outsider-id] :inviter-id])))))))

(deftest members-and-outsiders-cannot-invite
  (doseq [actor-id [member-id outsider-id]]
    (let [members (members)
          requests (requests)
          invitations (atom {})
          [status _ errors] (membership/invite-user-use-case
                             (deps members requests :invitations invitations)
                             {:group-id group-id
                              :actor-id actor-id
                              :user-id outsider-id})]
      (is (= :error status) (pr-str actor-id))
      (is (:forbidden errors))
      (is (empty? @invitations)))))

(deftest inviting-an-existing-member-is-rejected
  (let [members (members)
        requests (requests)
        invitations (atom {})
        [status _ errors] (membership/invite-user-use-case
                           (deps members requests :invitations invitations)
                           {:group-id group-id
                            :actor-id founder-id
                            :user-id member-id})]
    (is (= :error status))
    (is (= :already-member (:conflict errors)))
    (is (empty? @invitations))))

(deftest inviting-an-unknown-user-is-not-found
  (let [members (members)
        requests (requests)
        invitations (atom {})
        [status _ errors] (membership/invite-user-use-case
                           (deps members requests
                                 :invitations invitations
                                 :find-user-by-id (constantly nil))
                           {:group-id group-id
                            :actor-id founder-id
                            :user-id target-id})]
    (is (= :error status))
    (is (:not-found errors))
    (is (empty? @invitations))))

(deftest the-invited-user-accepts-and-joins-as-a-member
  (let [members (members)
        requests (atom {[group-id target-id] {:group-id group-id :user-id target-id}})
        invitations (atom {[group-id target-id] (invitation founder-id target-id)})
        [status _ errors] (membership/accept-invitation-use-case
                           (deps members requests :invitations invitations)
                           {:group-id group-id :user-id target-id})
        target (some #(when (= target-id (:user-id %)) %) @members)]
    (is (= :ok status))
    (is (nil? errors))
    (is (= :member (:role target)))
    (is (empty? @invitations))
    (is (empty? @requests))))

(deftest accepting-clears-the-invitation-of-an-existing-member
  (let [members (atom [(membership founder-id :founder)
                       (membership target-id :member)])
        requests (atom {[group-id target-id] {:group-id group-id :user-id target-id}})
        invitations (atom {[group-id target-id] (invitation founder-id target-id)})
        [status _ errors] (membership/accept-invitation-use-case
                           (deps members requests :invitations invitations)
                           {:group-id group-id :user-id target-id})]
    (is (= :ok status))
    (is (nil? errors))
    (is (= [:founder :member] (mapv :role @members)))
    (is (empty? @invitations))
    (is (empty? @requests))))

(deftest accepting-without-an-invitation-is-not-found
  (let [members (members)
        requests (requests)
        invitations (atom {})
        [status _ errors] (membership/accept-invitation-use-case
                           (deps members requests :invitations invitations)
                           {:group-id group-id :user-id target-id})]
    (is (= :error status))
    (is (:not-found errors))
    (is (not-any? #(= target-id (:user-id %)) @members))
    (is (empty? @invitations))))

(deftest only-the-invited-user-can-accept
  (let [members (members)
        requests (requests)
        invitations (atom {[group-id target-id] (invitation founder-id target-id)})
        [status _ errors] (membership/accept-invitation-use-case
                           (deps members requests :invitations invitations)
                           {:group-id group-id :user-id outsider-id})]
    (is (= :error status))
    (is (:not-found errors))
    (is (contains? @invitations [group-id target-id]))
    (is (not-any? #(= outsider-id (:user-id %)) @members))))

(deftest the-invited-user-declines
  (let [members (members)
        requests (requests)
        invitations (atom {[group-id target-id] (invitation founder-id target-id)})
        [status _ errors] (membership/decline-invitation-use-case
                           (deps members requests :invitations invitations)
                           {:group-id group-id :user-id target-id})]
    (is (= :ok status))
    (is (nil? errors))
    (is (empty? @invitations))
    (is (not-any? #(= target-id (:user-id %)) @members))))

(deftest declining-without-an-invitation-is-not-found
  (let [members (members)
        requests (requests)
        invitations (atom {})
        [status _ errors] (membership/decline-invitation-use-case
                           (deps members requests :invitations invitations)
                           {:group-id group-id :user-id target-id})]
    (is (= :error status))
    (is (:not-found errors))))

(deftest approving-a-join-request-clears-an-overlapping-invitation
  (let [members (members)
        requests (atom {[group-id target-id] {:group-id group-id :user-id target-id}})
        invitations (atom {[group-id target-id] (invitation founder-id target-id)})
        [status _ errors] (membership/approve-join-request-use-case
                           (deps members requests :invitations invitations)
                           {:group-id group-id
                            :actor-id founder-id
                            :user-id target-id})]
    (is (= :ok status))
    (is (nil? errors))
    (is (empty? @requests))
    (is (empty? @invitations))
    (is (= :member (:role (some #(when (= target-id (:user-id %)) %) @members))))))

(deftest invitations-do-not-bypass-a-soft-deleted-group
  (let [deleted-group {:id group-id
                       :deleted-at (java.time.LocalDateTime/of 2026 12 12 14 0)}]
    (testing "an Admin cannot invite"
      (let [invitations (atom {})
            [status _ errors] (membership/invite-user-use-case
                               (deps (members) (requests)
                                     :invitations invitations
                                     :find-group-by-id (constantly deleted-group))
                               {:group-id group-id
                                :actor-id admin-id
                                :user-id outsider-id})]
        (is (= :error status))
        (is (:not-found errors))
        (is (empty? @invitations))))
    (testing "an invited User cannot accept or decline"
      (doseq [action [membership/accept-invitation-use-case
                      membership/decline-invitation-use-case]]
        (let [invitations (atom {[group-id target-id] (invitation founder-id target-id)})
              members (members)
              [status _ errors] (action (deps members (requests)
                                                :invitations invitations
                                                :find-group-by-id (constantly deleted-group))
                                        {:group-id group-id :user-id target-id})]
          (is (= :error status))
          (is (:not-found errors))
          (is (contains? @invitations [group-id target-id]))
          (is (not-any? #(= target-id (:user-id %)) @members)))))))

(deftest invitation-changes-need-an-existing-group
  (doseq [action [membership/invite-user-use-case
                  membership/accept-invitation-use-case
                  membership/decline-invitation-use-case]]
    (let [members (members)
          invitations (atom {[group-id target-id] (invitation founder-id target-id)})
          [status _ errors] (action (deps members (requests)
                                             :invitations invitations
                                             :find-group-by-id (constantly nil))
                                    {:group-id group-id
                                     :actor-id founder-id
                                     :user-id target-id})]
      (is (= :error status))
      (is (:not-found errors))
      (is (contains? @invitations [group-id target-id])))))

(def ^:private deleted-group
  {:id group-id
   :deleted-at (java.time.LocalDateTime/of 2026 12 12 14 0)})

(defn- deleted-deps
  [members requests]
  (deps members requests :find-group-by-id (constantly deleted-group)))

(deftest membership-actions-hide-a-soft-deleted-group-from-non-founders
  (testing "a non-member cannot request to join"
    (let [members (members)
          requests (requests)
          [status _ errors] (membership/request-to-join-use-case
                             (deleted-deps members requests)
                             {:group-id group-id :user-id outsider-id})]
      (is (= :error status))
      (is (:not-found errors))
      (is (empty? @requests))))
  (testing "an Admin cannot approve or decline a request"
    (doseq [action [membership/approve-join-request-use-case
                    membership/decline-join-request-use-case]]
      (let [members (members)
            requests (atom {[group-id target-id] {:group-id group-id :user-id target-id}})
            [status _ errors] (action (deleted-deps members requests)
                                      {:group-id group-id
                                       :actor-id admin-id
                                       :user-id target-id})]
        (is (= :error status))
        (is (:not-found errors))
        (is (contains? @requests [group-id target-id]))
        (is (not-any? #(= target-id (:user-id %)) @members)))))
  (testing "an Admin or Member cannot leave"
    (doseq [user-id [admin-id member-id]]
      (let [members (members)
            [status _ errors] (membership/leave-group-use-case
                               (deleted-deps members (requests))
                               {:group-id group-id :user-id user-id})]
        (is (= :error status) (pr-str user-id))
        (is (:not-found errors))
        (is (some #(= user-id (:user-id %)) @members)))))
  (testing "an Admin cannot remove a Member"
    (let [members (members)
          [status _ errors] (membership/remove-member-use-case
                             (deleted-deps members (requests))
                             {:group-id group-id :actor-id admin-id :user-id member-id})]
      (is (= :error status))
      (is (:not-found errors))
      (is (some #(= member-id (:user-id %)) @members)))))

(deftest the-founder-can-still-manage-a-soft-deleted-group
  (let [members (members)
        requests (atom {[group-id target-id] {:group-id group-id :user-id target-id}})
        [status _ errors] (membership/approve-join-request-use-case
                           (deleted-deps members requests)
                           {:group-id group-id
                            :actor-id founder-id
                            :user-id target-id})]
    (is (= :ok status))
    (is (nil? errors))
    (is (= :member (:role (some #(when (= target-id (:user-id %)) %) @members))))))

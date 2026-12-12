(ns galt.groups.domain.entities.group-membership-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.groups.domain.entities.group-membership :as membership]))

(def user-id #uuid "01900000-0000-7000-8000-000000000101")
(def group-id #uuid "01900000-0000-7000-8000-000000000201")

(defn- member
  [role]
  (membership/new-group-membership user-id group-id role))

(deftest everyone-may-view-a-group
  (doseq [membership [nil (member :founder) (member :admin) (member :member)]]
    (is (true? (membership/allowed-action? membership :view)))))

(deftest founders-and-admins-may-edit-invite-and-manage-join-requests
  (doseq [action [:edit :invite :manage-join-requests]]
    (testing (name action)
      (is (true? (membership/allowed-action? (member :founder) action)))
      (is (true? (membership/allowed-action? (member :admin) action)))
      (is (false? (membership/allowed-action? (member :member) action)))
      (is (false? (membership/allowed-action? nil action))))))

(deftest only-founders-may-delete-or-reestablish-a-group
  (doseq [action [:delete :reestablish]]
    (testing (name action)
      (is (true? (membership/allowed-action? (member :founder) action)))
      (is (false? (membership/allowed-action? (member :admin) action)))
      (is (false? (membership/allowed-action? (member :member) action)))
      (is (false? (membership/allowed-action? nil action))))))

(deftest admins-and-members-may-leave-but-founders-may-not
  (is (true? (membership/allowed-action? (member :admin) :leave)))
  (is (true? (membership/allowed-action? (member :member) :leave)))
  (is (false? (membership/allowed-action? (member :founder) :leave)))
  (is (false? (membership/allowed-action? nil :leave))))

(deftest only-non-members-may-request-to-join
  (is (true? (membership/allowed-action? nil :request-join)))
  (doseq [role [:founder :admin :member]]
    (is (false? (membership/allowed-action? (member role) :request-join)))))

(deftest a-founder-may-remove-admins-and-members
  (is (true? (membership/allowed-action? (member :founder) :remove-member
                                         (member :admin))))
  (is (true? (membership/allowed-action? (member :founder) :remove-member
                                         (member :member))))
  (is (true? (membership/allowed-action? (member :founder) :remove-member :admin)))
  (is (false? (membership/allowed-action? (member :founder) :remove-member
                                          (member :founder))))
  (is (false? (membership/allowed-action? (member :founder) :remove-member nil))))

(deftest an-admin-may-remove-members-only
  (is (true? (membership/allowed-action? (member :admin) :remove-member
                                         (member :member))))
  (is (false? (membership/allowed-action? (member :admin) :remove-member
                                          (member :admin))))
  (is (false? (membership/allowed-action? (member :admin) :remove-member
                                          (member :founder)))))

(deftest members-and-non-members-may-not-remove-members
  (is (false? (membership/allowed-action? (member :member) :remove-member
                                          (member :member))))
  (is (false? (membership/allowed-action? nil :remove-member
                                          (member :member)))))

(deftest unknown-actions-are-not-allowed
  (is (false? (membership/allowed-action? (member :founder) :promote))))

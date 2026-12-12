(ns galt.groups.domain.use-cases.edit-group-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.groups.domain.use-cases.edit-group :refer [edit-group-use-case]]))

(def ^:private group-id #uuid "01a40000-0000-7000-8000-000000000011")
(def ^:private founder-id #uuid "01a40000-0000-7000-8000-000000000012")
(def ^:private admin-id #uuid "01a40000-0000-7000-8000-000000000013")
(def ^:private member-id #uuid "01a40000-0000-7000-8000-000000000014")
(def ^:private deleted-at (java.time.LocalDateTime/of 2026 12 12 14 0))

(defn- edit
  [group membership editor-id]
  (edit-group-use-case
   {:find-group-by-id (fn [_] group)
    :find-membership-by-user (fn [_ _] membership)}
   {:group-id group-id :editor-id editor-id}))

(deftest the-founder-may-open-the-edit-page-of-a-soft-deleted-group
  (let [group {:id group-id :name "Circle" :deleted-at deleted-at}
        [status result errors] (edit group
                                     {:user-id founder-id :group-id group-id :role :founder}
                                     founder-id)]
    (is (= :ok status))
    (is (= group result))
    (is (nil? errors))))

(deftest everyone-else-gets-not-found-for-a-soft-deleted-group
  (let [group {:id group-id :name "Circle" :deleted-at deleted-at}]
    (doseq [[membership editor-id]
            [[nil nil]
             [{:user-id admin-id :group-id group-id :role :admin} admin-id]
             [{:user-id member-id :group-id group-id :role :member} member-id]]]
      (let [[status result errors] (edit group membership editor-id)]
        (is (= :error status) (pr-str membership))
        (is (nil? result))
        (is (:not-found errors))))))

(deftest active-groups-keep-the-existing-edit-permissions
  (let [group {:id group-id :name "Circle"}]
    (doseq [[membership editor-id status]
            [[{:user-id founder-id :group-id group-id :role :founder}
              founder-id :ok]
             [{:user-id admin-id :group-id group-id :role :admin}
              admin-id :ok]
             [{:user-id member-id :group-id group-id :role :member}
              member-id :error]
             [nil nil :error]]]
      (let [[actual _] (edit group membership editor-id)]
        (is (= status actual) (pr-str membership))))))

(deftest a-missing-group-is-not-found
  (let [[status result errors] (edit nil nil founder-id)]
    (is (= :error status))
    (is (nil? result))
    (is (:not-found errors))))

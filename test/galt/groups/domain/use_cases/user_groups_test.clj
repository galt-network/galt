(ns galt.groups.domain.use-cases.user-groups-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.groups.domain.use-cases.user-groups :as user-groups]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")

(defn- deps
  [groups total calls]
  {:list-user-groups (fn [params]
                       (swap! calls conj params)
                       groups)
   :count-user-groups (fn [params]
                        (swap! calls conj params)
                        total)})

(deftest a-user-groups-page-defaults-to-six-per-page
  (let [calls (atom [])
        [status result] (user-groups/user-groups-use-case
                         (deps [{:id alice :name "Group"}] 7 calls)
                         {:user-id alice})]
    (is (= :ok status))
    (is (= 6 (:limit result)))
    (is (= 0 (:offset result)))
    (is (= 1 (:next-offset result)))
    (is (= 7 (:total result)))
    (is (false? (:exhausted? result)))
    (is (= 6 (:limit (first @calls))))))

(deftest a-user-groups-page-normalizes-search-and-paging
  (let [calls (atom [])
        [status result] (user-groups/user-groups-use-case
                         (deps [] 0 calls)
                         {:user-id alice
                          :query "  Founder  "
                          :offset 12
                          :limit 100})]
    (is (= :ok status))
    (is (= "Founder" (:query result)))
    (is (= 50 (:limit result)))
    (is (= 12 (:offset result)))
    (is (= 12 (:next-offset result)))
    (is (true? (:exhausted? result)))
    (is (= "Founder" (:query (first @calls))))))

(deftest common-filtering-needs-a-signed-in-viewer-of-another-profile
  (testing "another signed-in User can filter to shared Groups"
    (let [calls (atom [])
          [_ result] (user-groups/user-groups-use-case
                      (deps [] 0 calls)
                      {:user-id alice :viewer-id bob :common-only? true})]
      (is (true? (:common-only? result)))
      (is (true? (:common-only? (first @calls))))))
  (testing "the owner viewing their own Profile cannot"
    (let [calls (atom [])
          [_ result] (user-groups/user-groups-use-case
                      (deps [] 0 calls)
                      {:user-id alice :viewer-id alice :common-only? true})]
      (is (false? (:common-only? result)))
      (is (false? (:common-only? (first @calls))))))
  (testing "an anonymous visitor cannot"
    (let [calls (atom [])
          [_ result] (user-groups/user-groups-use-case
                      (deps [] 0 calls)
                      {:user-id alice :common-only? true})]
      (is (false? (:common-only? result)))
      (is (false? (:common-only? (first @calls)))))))

(deftest a-missing-profile-is-an-error
  (let [calls (atom [])
        [status _ errors] (user-groups/user-groups-use-case
                           (deps [] 0 calls)
                           {:user-id nil})]
    (is (= :error status))
    (is (= :not-found (:error errors)))
    (is (empty? @calls))))

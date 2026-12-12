(ns galt.connections.domain.use-cases-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.connections.adapters.memory-connection-repository :as memory]
   [galt.connections.domain.connection-repository :as repo]
   [galt.connections.domain.use-cases.accept :as accept]
   [galt.connections.domain.use-cases.bulk :as bulk]
   [galt.connections.domain.use-cases.connect :as connect]
   [galt.connections.domain.use-cases.deny :as deny]
   [galt.connections.domain.use-cases.people :as people]
   [galt.connections.domain.use-cases.show-connection :as show-connection]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")
(def carol #uuid "01900000-0000-7000-8000-000000000103")
(def dave #uuid "01900000-0000-7000-8000-000000000104")

(def users
  {alice {:id alice :name "Alice Adams" :handle "alice" :avatar nil}
   bob {:id bob :name "Bob Brown" :handle "bob" :avatar nil}
   carol {:id carol :name "Carol Clark" :handle "carol" :avatar nil}
   dave {:id dave :name "Dave Davis" :handle "dave" :avatar nil}})

(defn- repository []
  (memory/new-memory-connection-repository
   {:users-by-id users
    :clock (constantly #inst "2026-12-12T12:00:00")}))

(defn- connect-deps [repository]
  {:request-connection (partial repo/request-connection repository)})

(defn- accept-deps [repository]
  {:accept-connection (partial repo/accept-connection repository)})

(defn- deny-deps [repository]
  {:deny-connection (partial repo/deny-connection repository)})

(defn- bulk-deps [repository]
  {:accept-all-incoming (partial repo/accept-all-incoming repository)
   :deny-all-incoming (partial repo/deny-all-incoming repository)})

(defn- people-deps [repository]
  {:list-people (partial repo/list-people repository)
   :count-people (partial repo/count-people repository)})

(defn- show-deps [repository]
  {:find-connection (partial repo/find-connection repository)})

(deftest connect-rejects-unauthenticated-and-self-connections
  (let [repository (repository)]
    (is (= [:error nil {:error :unauthenticated}]
           (connect/connect-use-case (connect-deps repository)
                                     {:requester-id nil :addressee-id bob})))
    (is (= [:error nil {:error :self-connection}]
           (connect/connect-use-case (connect-deps repository)
                                     {:requester-id alice :addressee-id alice})))
    (is (nil? (repo/find-connection repository alice bob)))))

(deftest connect-creates-a-pending-request
  (let [repository (repository)
        [status result errors] (connect/connect-use-case (connect-deps repository)
                                                         {:requester-id alice
                                                          :addressee-id bob})]
    (is (= :ok status))
    (is (nil? errors))
    (is (= :pending-outgoing (get-in result [:state])))
    (is (= :pending (get-in result [:connection :status])))))

(deftest simultaneous-mutual-connect-promotes-the-pair-to-accepted
  (let [repository (repository)]
    (connect/connect-use-case (connect-deps repository) {:requester-id alice :addressee-id bob})
    (let [[status result] (connect/connect-use-case (connect-deps repository)
                                                    {:requester-id bob :addressee-id alice})]
      (is (= :ok status))
      (is (= :connected (:state result)))
      (is (= :accepted (get-in result [:connection :status]))))))

(deftest only-the-addressee-can-accept-a-request
  (let [repository (repository)]
    (repo/request-connection repository alice bob)
    (testing "the requester cannot accept"
      (is (= [:error nil {:error :not-addressee}]
             (accept/accept-connection-use-case (accept-deps repository)
                                                {:viewer-id alice :requester-id bob}))))
    (testing "an unrelated User cannot accept"
      (is (= [:error nil {:error :not-addressee}]
             (accept/accept-connection-use-case (accept-deps repository)
                                                {:viewer-id carol :requester-id alice}))))
    (testing "the addressee accepts"
      (let [[status result] (accept/accept-connection-use-case
                             (accept-deps repository)
                             {:viewer-id bob :requester-id alice})]
        (is (= :ok status))
        (is (= :connected (:state result)))
        (is (= :accepted (get-in result [:connection :status])))))))

(deftest accept-rejects-unauthenticated-and-self-requests
  (let [repository (repository)]
    (is (= [:error nil {:error :unauthenticated}]
           (accept/accept-connection-use-case (accept-deps repository)
                                              {:viewer-id nil :requester-id alice})))
    (is (= [:error nil {:error :self-connection}]
           (accept/accept-connection-use-case (accept-deps repository)
                                              {:viewer-id alice :requester-id alice})))))

(deftest deny-deletes-only-when-the-viewer-is-the-addressee
  (let [repository (repository)]
    (repo/request-connection repository alice bob)
    (is (= [:error nil {:error :not-addressee}]
           (deny/deny-connection-use-case (deny-deps repository)
                                          {:viewer-id alice :requester-id bob})))
    (is (= [:error nil {:error :unauthenticated}]
           (deny/deny-connection-use-case (deny-deps repository)
                                          {:viewer-id nil :requester-id alice})))
    (let [[status result] (deny/deny-connection-use-case (deny-deps repository)
                                                         {:viewer-id bob :requester-id alice})]
      (is (= :ok status))
      (is (= :pending (get-in result [:denied :status])))
      (is (nil? (repo/find-connection repository alice bob))))))

(deftest bulk-actions-resolve-only-the-viewers-incoming-requests
  (let [repository (repository)]
    (repo/request-connection repository alice bob)
    (repo/request-connection repository carol bob)
    (repo/request-connection repository bob dave)
    (repo/request-connection repository dave carol)
    (let [[status result] (bulk/accept-all-use-case (bulk-deps repository)
                                                    {:addressee-id bob})]
      (is (= :ok status))
      (is (= 2 (:count result)))
      (is (= :accepted (:status (repo/find-connection repository alice bob))))
      (is (= :accepted (:status (repo/find-connection repository carol bob))))
      (is (= :pending (:status (repo/find-connection repository bob dave)))))
    (is (= [:error nil {:error :unauthenticated}]
           (bulk/deny-all-use-case (bulk-deps repository) {:addressee-id nil})))
    (let [[status result] (bulk/deny-all-use-case (bulk-deps repository)
                                                  {:addressee-id carol})]
      (is (= :ok status))
      (is (= 1 (:count result)))
      (is (nil? (repo/find-connection repository dave carol))))))

(deftest people-normalizes-the-query-and-paginates
  (let [repository (repository)]
    (doseq [other [bob carol]]
      (repo/request-connection repository other alice)
      (repo/accept-connection repository other alice))
    (let [[status result] (people/people-use-case (people-deps repository)
                                                  {:profile-user-id alice
                                                   :viewer-id nil
                                                   :query "  @BOB  "
                                                   :offset 0
                                                   :limit 6})]
      (is (= :ok status))
      (is (= "BOB" (:query result)))
      (is (= [bob] (mapv :id (:people result))))
      (is (= 1 (:total result))))
    (let [[status result] (people/people-use-case (people-deps repository)
                                                  {:profile-user-id alice
                                                   :viewer-id nil
                                                   :offset 0
                                                   :limit 1})]
      (is (= :ok status))
      (is (= 1 (count (:people result))))
      (is (= 2 (:total result)))
      (is (= 1 (:next-offset result)))
      (is (false? (:exhausted? result))))
    (testing "common-only is ignored for anonymous viewers and the owner"
      (is (false? (:common-only? (second (people/people-use-case
                                          (people-deps repository)
                                          {:profile-user-id alice
                                           :viewer-id alice
                                           :common-only? true}))))))))

(deftest viewing-the-owners-profile-shows-the-right-connection-state
  (let [repository (repository)]
    (is (= :anonymous (:state (second (show-connection/show-connection-use-case
                                       (show-deps repository)
                                       {:viewer-id nil :profile-user-id alice})))))
    (is (= :self (:state (second (show-connection/show-connection-use-case
                                  (show-deps repository)
                                  {:viewer-id alice :profile-user-id alice})))))
    (is (= :none (:state (second (show-connection/show-connection-use-case
                                  (show-deps repository)
                                  {:viewer-id bob :profile-user-id alice})))))
    (repo/request-connection repository alice bob)
    (is (= :pending-incoming (:state (second (show-connection/show-connection-use-case
                                              (show-deps repository)
                                              {:viewer-id bob :profile-user-id alice})))))
    (repo/accept-connection repository alice bob)
    (is (= :connected (:state (second (show-connection/show-connection-use-case
                                        (show-deps repository)
                                        {:viewer-id bob :profile-user-id alice})))))))

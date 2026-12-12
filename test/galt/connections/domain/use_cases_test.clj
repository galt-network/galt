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
   [galt.connections.domain.use-cases.requests :as requests]
   [galt.connections.domain.use-cases.show-connection :as show-connection]
   [java-time.api :as jt]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")
(def carol #uuid "01900000-0000-7000-8000-000000000103")
(def dave #uuid "01900000-0000-7000-8000-000000000104")
(def eve #uuid "01900000-0000-7000-8000-000000000105")
(def frank #uuid "01900000-0000-7000-8000-000000000106")

(def users
  {alice {:id alice :name "Alice Adams" :handle "alice" :avatar nil}
   bob {:id bob :name "Bob Brown" :handle "bob" :avatar nil}
   carol {:id carol :name "Carol Clark" :handle "carol" :avatar nil}
   dave {:id dave :name "Dave Davis" :handle "dave" :avatar nil}
   eve {:id eve :name "Eve Evans" :handle "eve" :avatar nil}
   frank {:id frank :name "Frank Foster" :handle "frank" :avatar nil}})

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

(defn- requests-deps [repository]
  {:list-incoming-requests (partial repo/list-incoming-requests repository)
   :count-incoming-requests (partial repo/count-incoming-requests repository)})

(def sample-note "Hello. I would like to connect with you")

(deftest connect-rejects-unauthenticated-and-self-connections
  (let [repository (repository)]
    (is (= [:error nil {:error :unauthenticated}]
           (connect/connect-use-case (connect-deps repository)
                                     {:requester-id nil :addressee-id bob :note sample-note})))
    (is (= [:error nil {:error :self-connection}]
           (connect/connect-use-case (connect-deps repository)
                                     {:requester-id alice :addressee-id alice :note sample-note})))
    (is (nil? (repo/find-connection repository alice bob)))))

(deftest connect-validates-the-personal-note
  (let [repository (repository)]
    (is (= [:error nil {:error :note-required}]
           (connect/connect-use-case (connect-deps repository)
                                     {:requester-id alice :addressee-id bob :note "   "})))
    (is (= [:error nil {:error :note-too-short}]
           (connect/connect-use-case (connect-deps repository)
                                     {:requester-id alice :addressee-id bob :note "Too short"})))
    (is (= [:error nil {:error :note-too-long}]
           (connect/connect-use-case (connect-deps repository)
                                     {:requester-id alice
                                      :addressee-id bob
                                      :note (apply str (repeat 257 "x"))})))
    (is (nil? (repo/find-connection repository alice bob)))))

(deftest connect-creates-a-pending-request-with-a-trimmed-note
  (let [repository (repository)
        [status result errors] (connect/connect-use-case (connect-deps repository)
                                                         {:requester-id alice
                                                          :addressee-id bob
                                                          :note (str "  " sample-note "  ")})]
    (is (= :ok status))
    (is (nil? errors))
    (is (= :pending-outgoing (get-in result [:state])))
    (is (= :pending (get-in result [:connection :status])))
    (is (= sample-note (get-in result [:connection :note])))))

(deftest simultaneous-mutual-connect-promotes-the-pair-to-accepted
  (let [repository (repository)]
    (connect/connect-use-case (connect-deps repository)
                              {:requester-id alice :addressee-id bob :note sample-note})
    (let [[status result] (connect/connect-use-case (connect-deps repository)
                                                    {:requester-id bob
                                                     :addressee-id alice
                                                     :note "Second note from Bob"})]
      (is (= :ok status))
      (is (= :connected (:state result)))
      (is (= :accepted (get-in result [:connection :status])))
      (is (= sample-note (get-in result [:connection :note]))))))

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

(defn- pending
  [requester addressee-time addressee]
  {:requester-id requester
   :addressee-id addressee
   :status :pending
   :created-at addressee-time})

(defn- requests-repository
  []
  (memory/new-memory-connection-repository
   {:users-by-id users
    :clock (constantly (jt/local-date-time 2026 12 12 12 0))
    :connections [(pending alice (jt/local-date-time 2026 12 12 9 0) bob)
                  (pending carol (jt/local-date-time 2026 12 12 9 30) bob)
                  (pending dave (jt/local-date-time 2026 12 12 10 0) bob)
                  (pending eve (jt/local-date-time 2026 12 12 10 30) bob)
                  (pending frank (jt/local-date-time 2026 12 12 11 0) bob)
                  (pending bob (jt/local-date-time 2026 12 12 11 30) alice)
                  {:requester-id alice :addressee-id carol :status :accepted
                   :created-at (jt/local-date-time 2026 12 12 8 0)}]}))

(deftest incoming-requests-normalize-paging-and-count-the-addressee
  (let [[status result errors]
        (requests/incoming-requests-use-case
         (requests-deps (requests-repository))
         {:addressee-id bob :offset 0})]
    (is (= :ok status))
    (is (nil? errors))
    (is (= 5 (:total result)))
    (is (= 3 (:limit result)))
    (is (= 3 (count (:requests result))))
    (is (= [frank eve dave] (mapv :id (:requests result)))
        "newest request comes first")
    (is (false? (:exhausted? result)))
    (testing "the requester's profile details are attached"
      (is (= "Frank Foster" (:name (first (:requests result)))))
      (is (= "frank" (:handle (first (:requests result))))))))

(deftest incoming-requests-page-three-at-a-time-and-reject-anonymous-reads
  (let [repository (requests-repository)
        use-case (requests-deps repository)
        first-page (second (requests/incoming-requests-use-case
                            use-case {:addressee-id bob :offset 0}))
        second-page (second (requests/incoming-requests-use-case
                             use-case {:addressee-id bob :offset 3}))]
    (is (= 3 (:next-offset first-page)))
    (is (= 3 (count (:requests first-page))))
    (is (= 5 (:next-offset second-page)))
    (is (true? (:exhausted? second-page)))
    (is (= [:error nil {:error :unauthenticated}]
           (requests/incoming-requests-use-case use-case {:addressee-id nil}))))
  (testing "only pending requests addressed to that User are listed"
    (let [result (second (requests/incoming-requests-use-case
                          (requests-deps (requests-repository))
                          {:addressee-id alice :offset 0}))]
      (is (= [bob] (mapv :id (:requests result))))
      (is (= 1 (:total result))))))

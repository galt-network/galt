(ns galt.connections.adapters.memory-connection-repository-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.connections.adapters.memory-connection-repository :as memory]
   [galt.connections.domain.connection-repository :as repo]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")
(def carol #uuid "01900000-0000-7000-8000-000000000103")
(def dave #uuid "01900000-0000-7000-8000-000000000104")

(def users
  {alice {:id alice :name "Alice Adams" :handle "alice" :avatar "alice.png"}
   bob {:id bob :name "Bob Brown" :handle "bob" :avatar nil}
   carol {:id carol :name "Carol Clark" :handle "carol" :avatar "carol.png"}
   dave {:id dave :name "Dave Davis" :handle "dave" :avatar nil}})

(defn- new-repo []
  (memory/new-memory-connection-repository
   {:users-by-id users
    :clock (constantly #inst "2026-12-12T12:00:00")}))

(defn- rows [repository]
  @(:connections repository))

(deftest connecting-creates-a-single-pending-request
  (let [repository (new-repo)
        connection (repo/request-connection repository alice bob "Hello Bob! Let us connect.")]
    (is (= alice (:requester-id connection)))
    (is (= bob (:addressee-id connection)))
    (is (= :pending (:status connection)))
    (is (= "Hello Bob! Let us connect." (:note connection)))
    (is (= 1 (count (rows repository))))
    (is (= "Hello Bob! Let us connect."
           (:note (first (repo/list-incoming-requests repository {:addressee-id bob :limit 3 :offset 0})))))
    (testing "asking again is idempotent and keeps the original note"
      (repo/request-connection repository alice bob "Different note")
      (is (= 1 (count (rows repository))))
      (is (= :pending (:status (repo/find-connection repository bob alice))))
      (is (= "Hello Bob! Let us connect." (:note (repo/find-connection repository bob alice)))))))

(deftest simultaneous-reverse-requests-promote-the-existing-pair
  (let [repository (new-repo)]
    (repo/request-connection repository alice bob "First note from Alice")
    (let [connection (repo/request-connection repository bob alice "Second note from Bob")]
      (is (= :accepted (:status connection)))
      (is (= "First note from Alice" (:note connection)))
      (is (= 1 (count (rows repository))))
      (is (= :accepted (:status (repo/find-connection repository alice bob))))
      (is (= :accepted (:status (repo/find-connection repository bob alice)))))))

(deftest only-the-addressee-can-accept
  (let [repository (new-repo)]
    (repo/request-connection repository alice bob)
    (testing "the requester cannot accept their own request"
      (is (nil? (repo/accept-connection repository bob alice)))
      (is (= :pending (:status (repo/find-connection repository alice bob)))))
    (testing "an unrelated User cannot accept"
      (is (nil? (repo/accept-connection repository carol bob))))
    (testing "the addressee accepts"
      (let [connection (repo/accept-connection repository alice bob)]
        (is (= :accepted (:status connection)))
        (is (= :accepted (:status (repo/find-connection repository alice bob))))))))

(deftest declining-deletes-the-request-so-the-requester-can-ask-again
  (let [repository (new-repo)]
    (repo/request-connection repository alice bob)
    (is (nil? (repo/deny-connection repository bob alice)))
    (let [declined (repo/deny-connection repository alice bob)]
      (is (= :pending (:status declined)))
      (is (empty? (rows repository))))
    (is (= :pending (:status (repo/request-connection repository alice bob))))))

(deftest bulk-actions-only-touch-pending-incoming-requests
  (let [repository (new-repo)]
    (repo/request-connection repository alice bob)
    (repo/request-connection repository carol bob)
    (repo/request-connection repository bob dave)
    (is (= 2 (count (repo/accept-all-incoming repository bob))))
    (is (= :accepted (:status (repo/find-connection repository alice bob))))
    (is (= :accepted (:status (repo/find-connection repository carol bob))))
    (is (= :pending (:status (repo/find-connection repository bob dave))))
    (is (= 0 (count (repo/deny-all-incoming repository carol))))
    (testing "a fresh request can be denied in bulk"
      (repo/request-connection repository alice carol)
      (is (= 1 (count (repo/deny-all-incoming repository carol))))
      (is (nil? (repo/find-connection repository alice carol))))))

(deftest people-lists-accepted-connections-with-search-and-pagination
  (let [repository (new-repo)]
    (doseq [other [bob carol dave]]
      (repo/request-connection repository other alice)
      (repo/accept-connection repository other alice))
    (testing "both directions are accepted Connections"
      (repo/request-connection repository alice dave)
      (is (= :accepted (:status (repo/find-connection repository alice dave)))))
    (testing "the first page is alphabetical and bounded"
      (let [people (repo/list-people repository {:user-id alice :limit 2 :offset 0})]
        (is (= [bob carol] (mapv :id people)))
        (is (= 3 (repo/count-people repository {:user-id alice})))))
    (testing "a bare Handle and an @Handle both match case-insensitively"
      (is (= [bob] (mapv :id (repo/list-people repository {:user-id alice
                                                          :query "@BOB"
                                                          :limit 6 :offset 0}))))
      (is (= [carol] (mapv :id (repo/list-people repository {:user-id alice
                                                            :query "Carol"
                                                            :limit 6 :offset 0})))))
    (testing "mutual Connections are flagged for a viewing User"
      (repo/request-connection repository carol bob)
      (repo/accept-connection repository carol bob)
      (let [people (repo/list-people repository {:user-id alice :viewer-id bob
                                                :limit 6 :offset 0})]
        (is (= [false true false] (mapv :mutual? people)))))
    (testing "Common connections filters People to mutual Connections"
      (let [people (repo/list-people repository {:user-id alice :viewer-id bob
                                                :common-only? true
                                                :limit 6 :offset 0})]
        (is (= [carol] (mapv :id people)))
        (is (= 1 (repo/count-people repository {:user-id alice :viewer-id bob
                                               :common-only? true})))))))

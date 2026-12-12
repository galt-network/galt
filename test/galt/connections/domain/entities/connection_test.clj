(ns galt.connections.domain.entities.connection-test
  (:require
   [clojure.spec.alpha :as s]
   [clojure.test :refer [deftest is testing]]
   [galt.connections.domain.entities.connection :as connection]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")

(defn- row
  [status]
  (connection/map->Connection {:requester-id alice
                               :addressee-id bob
                               :status status}))

(deftest a-connection-has-a-requester-an-addressee-and-a-status
  (is (s/valid? ::connection/connection (row :pending)))
  (is (s/valid? ::connection/connection (row :accepted)))
  (is (s/valid? ::connection/connection
                (assoc (row :pending) :note connection/default-note)))
  (is (not (s/valid? ::connection/connection (row :blocked))))
  (is (not (s/valid? ::connection/connection
                     (connection/map->Connection {:requester-id alice
                                                  :addressee-id alice
                                                  :status :pending})))))

(deftest connection-notes-are-trimmed-and-bounded-to-10-to-256-characters
  (is (= "Hello there" (connection/normalize-note "  Hello there  ")))
  (is (nil? (connection/normalize-note nil)))
  (is (= :note-required (connection/validate-note nil)))
  (is (= :note-required (connection/validate-note "   ")))
  (is (= :note-too-short (connection/validate-note "123456789")))
  (is (= :note-too-short (connection/validate-note "   123456789   ")))
  (is (nil? (connection/validate-note "1234567890")))
  (is (nil? (connection/validate-note connection/default-note)))
  (is (nil? (connection/validate-note (apply str (repeat 256 "a")))))
  (is (= :note-too-long (connection/validate-note (apply str (repeat 257 "a"))))))

(deftest the-banner-state-depends-on-the-viewer
  (testing "anonymous visitors have no connection control"
    (is (= :anonymous (connection/state-for nil bob nil))))
  (testing "the profile owner sees their own profile"
    (is (= :self (connection/state-for alice alice nil)))
    (is (= :self (connection/state-for alice alice (row :accepted)))))
  (testing "no row means no relationship yet"
    (is (= :none (connection/state-for alice bob nil))))
  (testing "a pending request the viewer sent"
    (is (= :pending-outgoing (connection/state-for alice bob (row :pending)))))
  (testing "a pending request the viewer received"
    (is (= :pending-incoming (connection/state-for bob alice (row :pending)))))
  (testing "an accepted connection is symmetric"
    (is (= :connected (connection/state-for alice bob (row :accepted))))
    (is (= :connected (connection/state-for bob alice (row :accepted))))))

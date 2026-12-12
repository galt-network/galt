(ns galt.groups.domain.use-cases.reestablish-group-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.groups.domain.use-cases.reestablish-group
    :refer [reestablish-group-use-case]]))

(def ^:private group-id #uuid "01a30000-0000-7000-8000-000000000011")
(def ^:private founder-id #uuid "01a30000-0000-7000-8000-000000000012")
(def ^:private deleted-at (java.time.LocalDateTime/of 2026 12 12 15 0))

(defn- deps
  [& {:keys [group membership]
      :or {group {:id group-id :name "Circle" :deleted-at deleted-at}
           membership {:user-id founder-id :group-id group-id :role :founder}}}]
  (let [calls (atom [])
        repository (fn [id deleted-at]
                     (swap! calls conj [id deleted-at])
                     (assoc group :deleted-at deleted-at))]
    {:calls calls
     :deps {:find-group-by-id (fn [_] group)
            :find-membership-by-user (fn [_ _] membership)
            :set-group-deleted-at repository}}))

(deftest the-founder-reestablishes-the-group
  (let [{:keys [calls deps]} (deps)
        [status group error] (reestablish-group-use-case deps
                                                         {:actor-id founder-id
                                                          :group-id group-id})]
    (is (= :ok status))
    (is (nil? error))
    (is (nil? (:deleted-at group)))
    (is (= [[group-id nil]] @calls))))

(deftest only-the-founder-may-reestablish-a-group
  (doseq [membership [nil
                      {:user-id founder-id :group-id group-id :role :admin}
                      {:user-id founder-id :group-id group-id :role :member}]]
    (let [{:keys [calls deps]} (deps :membership membership)
          [status group error] (reestablish-group-use-case deps
                                                           {:actor-id founder-id
                                                            :group-id group-id})]
      (is (= :error status) (pr-str membership))
      (is (nil? group))
      (is (= {:forbidden true} error))
      (is (= [] @calls)))))

(deftest reestablishing-a-missing-group-is-not-found
  (let [{:keys [calls deps]} (deps :group nil)
        [status group error] (reestablish-group-use-case deps
                                                         {:actor-id founder-id
                                                          :group-id group-id})]
    (is (= :error status))
    (is (nil? group))
    (is (= {:not-found true} error))
    (is (= [] @calls))))

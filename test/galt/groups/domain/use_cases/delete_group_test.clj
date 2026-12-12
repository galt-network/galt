(ns galt.groups.domain.use-cases.delete-group-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.groups.domain.use-cases.delete-group :refer [delete-group-use-case]]))

(def ^:private group-id #uuid "01a30000-0000-7000-8000-000000000001")
(def ^:private founder-id #uuid "01a30000-0000-7000-8000-000000000002")
(def ^:private now (java.time.LocalDateTime/of 2026 12 12 15 0))

(defn- deps
  [& {:keys [group membership deleted]
      :or {group {:id group-id :name "Circle"}
           membership {:user-id founder-id :group-id group-id :role :founder}}}]
  (let [calls (atom [])
        repository (fn [id deleted-at]
                     (swap! calls conj [id deleted-at])
                     (assoc group :deleted-at deleted-at))]
    {:calls calls
     :deps {:find-group-by-id (fn [_] group)
            :find-membership-by-user (fn [_ _] membership)
            :set-group-deleted-at repository}}))

(deftest the-founder-soft-deletes-the-group
  (let [{:keys [calls deps]} (deps)
        [status group error] (delete-group-use-case deps {:deletor-id founder-id
                                                          :group-id group-id
                                                          :now now})]
    (is (= :ok status))
    (is (nil? error))
    (is (= now (:deleted-at group)))
    (is (= [[group-id now]] @calls))))

(deftest only-the-founder-may-delete-a-group
  (doseq [membership [nil
                      {:user-id founder-id :group-id group-id :role :admin}
                      {:user-id founder-id :group-id group-id :role :member}]]
    (let [{:keys [calls deps]} (deps :membership membership)
          [status group error] (delete-group-use-case deps {:deletor-id founder-id
                                                            :group-id group-id
                                                            :now now})]
      (is (= :error status) (pr-str membership))
      (is (nil? group))
      (is (= {:forbidden true} error))
      (is (= [] @calls)))))

(deftest deleting-a-missing-group-is-not-found
  (let [{:keys [calls deps]} (deps :group nil)
        [status group error] (delete-group-use-case deps {:deletor-id founder-id
                                                          :group-id group-id
                                                          :now now})]
    (is (= :error status))
    (is (nil? group))
    (is (= {:not-found true} error))
    (is (= [] @calls))))

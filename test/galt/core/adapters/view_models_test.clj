(ns galt.core.adapters.view-models-test
  (:require
    [clojure.test :refer [deftest is]]
    [galt.core.adapters.view-models :as vm]
    [galt.users.domain.user-repository :as ur]))

(defn- stub-deps []
  {:user-repo (reify ur/UserRepository
                (find-user-by-id [_ _] nil))
   :asset-url identity})

(deftest navbar-lists-connect-first
  (let [items (:items (vm/navbar-model (stub-deps) {}))]
    (is (= {:title "Connect" :href "/connect"}
           (select-keys (first items) [:title :href])))))

(deftest navbar-links-learn-after-connect
  (let [items (:items (vm/navbar-model (stub-deps) {:reitit.core/match {:data {:id :learn}}}))]
    (is (= {:title "Learn" :href "/learn" :selected? true}
           (select-keys (second items) [:title :href :selected?])))))

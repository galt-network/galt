(ns galt.users.external.routes-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is]]
   [galt.core.adapters.db-access :as db]
   [galt.core.infrastructure.web.helpers :as web-helpers]
   [galt.core.infrastructure.web.routes :as core-routes]
   [galt.users.adapters.db-user-repository :as db-repo]
   [galt.users.domain.use-cases.search-users :refer [search-users-use-case]]
   [galt.users.domain.user-repository :as ur]
   [galt.users.external.routes :as users-routes]
   [ring.middleware.session.memory :as memory]
   [ring.mock.request :as mock]))

(defn- fake-db
  [rows]
  (reify db/DbAccess
    (query [_ _] rows)
    (query-one [_ _] (first rows))
    (in-transaction [_ callback] (callback (fn [_] rows)))))

(defn- deps
  []
  (let [user-repo (db-repo/new-db-user-repository (fake-db []))]
    {:user-repo user-repo
     :asset-url identity
     :render web-helpers/render-html
     :with-layout web-helpers/with-layout
     :with-new-layout web-helpers/with-new-layout
     :link-for-route (fn [_ & _] "/users")
     :search-users-use-case (partial search-users-use-case
                                     {:list-users (partial ur/list-users user-repo)
                                      :locations-by-id (constantly [])
                                      :find-groups-by-user (constantly [])})}))

(deftest users-page-answers-200
  (let [handler (core-routes/handler (memory/memory-store)
                                     (users-routes/router (deps))
                                     {})
        response (handler (mock/request :get "/users"))]
    (is (= 200 (:status response)))
    (is (str/includes? (:body response) "Search"))))

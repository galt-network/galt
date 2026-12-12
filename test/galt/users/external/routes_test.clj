(ns galt.users.external.routes-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.core.adapters.db-access :as db]
   [galt.auth.support :as support]
   [galt.core.infrastructure.web.helpers :as web-helpers]
   [galt.core.infrastructure.web.routes :as core-routes]
   [galt.users.adapters.db-user-repository :as db-repo]
   [galt.users.domain.use-cases.complete-profile :as complete-profile]
   [galt.users.domain.use-cases.search-users :refer [search-users-use-case]]
   [galt.users.domain.user-repository :as ur]
   [galt.users.external.routes :as users-routes]
   [ring.middleware.session.memory :as memory]
   [ring.middleware.session.store :as ss]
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

(defn- welcome-deps
  [user-repo]
  {:user-repo user-repo
   :asset-url identity
   :asset-key identity
   :render web-helpers/render-html
   :with-layout web-helpers/with-layout
   :with-new-layout web-helpers/with-new-layout
   :link-for-route (fn [route & _]
                     (case route
                       :users/me "/users/me"
                       :users.me/edit "/users/me/edit"
                       :users.me/welcome "/users/me/welcome"
                       "/"))
   :complete-profile-use-case
   (partial complete-profile/complete-profile-use-case
            {:update-user (partial ur/update-user user-repo)})})

(defn- welcome-request
  [deps method path params session-user-id]
  (let [store (memory/memory-store)]
    (when session-user-id
      (ss/write-session store "test-session" {:user-id session-user-id}))
    (let [handler (core-routes/handler store
                                       (users-routes/router deps)
                                       {:find-user-by-id (partial ur/find-user-by-id (:user-repo deps))})]
      (handler (cond-> (if (seq params)
                         (mock/request method path params)
                         (mock/request method path))
                 session-user-id (assoc-in [:cookies "ring-session"] {:value "test-session"}))))))

(defn- seeded-user
  [user-repo]
  (let [user-id (random-uuid)]
    (ur/add-user user-repo {:id user-id
                            :name "Generated Name"
                            :handle "GeneratedName"
                            :location-id 7})
    user-id))

(deftest profile-completion-requires-a-signed-in-user
  (let [user-repo (:users (support/stores))
        deps (welcome-deps user-repo)]
    (doseq [method [:get :put]]
      (let [response (welcome-request deps method "/users/me/welcome" {} nil)]
        (is (= 302 (:status response)))
        (is (= "/login?return_to=%2Fusers%2Fme%2Fwelcome"
               (get-in response [:headers "Location"])))))))

(deftest a-signed-in-user-sees-and-saves-the-profile-completion-form
  (let [user-repo (:users (support/stores))
        user-id (seeded-user user-repo)
        deps (welcome-deps user-repo)
        page (welcome-request deps :get "/users/me/welcome" {"return_to" "/groups?x=1"} user-id)
        page-body (:body page)]
    (is (= 200 (:status page)))
    (is (str/includes? page-body "value=\"Generated Name\""))
    (is (str/includes? page-body "Square JPG or PNG, optional"))
    (is (str/includes? page-body "You can change this later in settings"))
    (is (str/includes? page-body "href=\"/groups?x=1\""))
    (is (not (str/includes? page-body "name=\"user-handle\"")))
    (testing "the page uses the minimal auth shell"
      (is (str/includes? page-body "<title>Profile Completion — GALT</title>"))
      (is (str/includes? page-body "data-theme-toggle"))
      (is (not (str/includes? page-body "Global Alliance for Libertarian Transformation")))
      (is (not (str/includes? page-body "Mobile Navigation"))))
    (let [response (welcome-request deps :put "/users/me/welcome"
                                    {"user-name" "Sovereign Reader"
                                     "user-description" "Sound money."
                                     "uploaded-url" "http://localhost:8081/files/public/new.png"
                                     "return_to" "/groups?x=1"}
                                    user-id)
          saved (ur/find-user-by-id user-repo user-id)]
      (is (= 303 (:status response)))
      (is (= "/groups?x=1" (get-in response [:headers "Location"])))
      (is (= "Sovereign Reader" (:name saved)))
      (is (= "Sound money." (:description saved)))
      (is (= "http://localhost:8081/files/public/new.png" (:avatar saved)))
      (is (= "GeneratedName" (:handle saved)))
      (is (= 7 (:location-id saved))))))

(deftest profile-completion-falls-back-to-the-root-for-an-unsafe-return-to
  (let [user-repo (:users (support/stores))
        user-id (seeded-user user-repo)
        response (welcome-request (welcome-deps user-repo) :put "/users/me/welcome"
                                  {"user-name" "Sovereign Reader"
                                   "return_to" "https://evil.example"}
                                  user-id)]
    (is (= 303 (:status response)))
    (is (= "/" (get-in response [:headers "Location"])))))

(deftest an-invalid-display-name-is-refused-with-422
  (let [user-repo (:users (support/stores))
        user-id (seeded-user user-repo)
        response (welcome-request (welcome-deps user-repo) :put "/users/me/welcome"
                                  {"user-name" "ab"
                                   "user-description" "Still here"
                                   "return_to" "/groups?x=1"}
                                  user-id)
        body (:body response)]
    (is (= 422 (:status response)))
    (is (str/includes? body "border-status-error"))
    (is (str/includes? body "aria-invalid=\"true\""))
    (is (str/includes? body "role=\"alert\""))
    (is (str/includes? body "value=\"ab\""))
    (is (str/includes? body "Still here"))
    (is (= "Generated Name" (:name (ur/find-user-by-id user-repo user-id))))))

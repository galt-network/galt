(ns galt.users.external.routes-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.core.adapters.db-access :as db]
   [galt.auth.support :as support]
   [galt.core.infrastructure.web.helpers :as web-helpers]
   [galt.core.infrastructure.web.routes :as core-routes]
   [galt.locations.domain.location-repository :as lr]
   [galt.locations.domain.resolve-location :as resolve-location]
   [galt.users.adapters.db-user-repository :as db-repo]
   [galt.users.domain.use-cases.complete-profile :as complete-profile]
   [galt.users.domain.use-cases.search-users :refer [search-users-use-case]]
   [galt.users.domain.use-cases.update-user :as update-user]
   [galt.users.domain.user-repository :as ur]
   [galt.users.external.routes :as users-routes]
   [ring.middleware.session.memory :as memory]
   [ring.middleware.session.store :as ss]
   [ring.mock.request :as mock]))

(def ^:private country
  {:code "EE" :emoji "🇪🇪" :name "Estonia" :latitude 58.5953 :longitude 25.0136})

(def ^:private tartu
  {:id 42 :name "Tartu" :country-code "EE" :latitude 58.3776 :longitude 26.7290})

(defn- location-repo
  [locations]
  (let [next-id (atom 100)]
    (reify lr/LocationRepository
      (find-city-by-id [_ id] (when (= 42 id) tartu))
      (all-countries [_] [country])
      (find-country-by-code [_ code] (when (= "EE" code) country))
      (find-location-by-id [_ id] (get @locations id))
      (add-location [_ location]
        (let [id (swap! next-id inc)]
          (swap! locations assoc id (assoc location :id id))
          (get @locations id)))
      (update-location [_ id attributes]
        (swap! locations update id merge attributes)
        (get @locations id)))))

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

(defn- asset-key
  [value]
  (when-not (str/blank? value) value))

(defn- link-for-route
  [route & _]
  (case route
    :users/me "/users/me"
    :users.me/edit "/users/me/edit"
    :users.me/welcome "/users/me/welcome"
    :users.me/handle-check "/users/me/handle-check"
    "/"))

(defn- app-deps
  [user-repo locations]
  (let [location-repo (location-repo locations)]
    {:user-repo user-repo
     :asset-url identity
     :asset-key asset-key
     :render web-helpers/render-html
     :with-layout web-helpers/with-layout
     :with-new-layout web-helpers/with-new-layout
     :link-for-route link-for-route
     :location-repo location-repo
     :complete-profile-use-case
     (partial complete-profile/complete-profile-use-case
              {:update-user (partial ur/update-user user-repo)})
     :update-user-use-case
     (partial update-user/update-user-use-case
              {:find-user-by-id (partial ur/find-user-by-id user-repo)
               :update-user (partial ur/update-user user-repo)
               :add-location (partial lr/add-location location-repo)
               :update-location (partial lr/update-location location-repo)
               :resolve-location (partial resolve-location/resolve-location location-repo)
               :handle-available? (partial ur/handle-available? user-repo)})}))

(defn- app-request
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
  [user-repo attributes]
  (let [user-id (random-uuid)]
    (ur/add-user user-repo (merge {:id user-id} attributes))
    user-id))

(deftest profile-edit-requires-a-signed-in-user
  (let [user-repo (:users (support/stores))
        deps (app-deps user-repo (atom {}))]
    (testing "the editor page"
      (let [response (app-request deps :get "/users/me/edit" {} nil)]
        (is (= 302 (:status response)))
        (is (= "/login?return_to=%2Fusers%2Fme%2Fedit"
               (get-in response [:headers "Location"])))))
    (testing "saving the editor"
      (let [response (app-request deps :put "/users/me" {} nil)]
        (is (= 302 (:status response)))
        (is (= "/login?return_to=%2Fusers%2Fme"
               (get-in response [:headers "Location"])))))
    (testing "the availability endpoint is guarded too"
      (let [response (app-request deps :get "/users/me/handle-check" {} nil)]
        (is (= 302 (:status response)))
        (is (str/includes? (get-in response [:headers "Location"]) "/login"))))))

(deftest a-signed-in-user-sees-and-saves-the-full-profile-editor
  (let [locations (atom {})
        user-repo (:users (support/stores))
        deps (app-deps user-repo locations)
        user-id (seeded-user user-repo {:name "Old Name"
                                        :handle "OldHandle"
                                        :description "Old bio"})
        page (app-request deps :get "/users/me/edit" {} user-id)
        page-body (:body page)]
    (is (= 200 (:status page)))
    (testing "the page is the full Tailwind editor"
      (is (str/includes? page-body "<title>Edit Profile — GALT</title>"))
      (is (str/includes? page-body "Back to Profile"))
      (is (str/includes? page-body "Upload New Avatar"))
      (is (str/includes? page-body "Your location is shown with your name on the Connect map."))
      (is (not (str/includes? page-body "groups/bulma")))
      (is (not (str/includes? page-body "bulma.min.css")))
      (is (not (str/includes? page-body "scittle"))))
    (let [response (app-request deps :put "/users/me"
                                {"user-name" "  New Name  "
                                 "user-handle" "  SpotlessSource  "
                                 "user-description" "  New bio  "
                                 "uploaded-url" "public/new.png"
                                 "country-code" "EE"
                                 "city-id" "42"
                                 "location-name" "Tartu"
                                 "latitude" "58.3776"
                                 "longitude" "26.7290"}
                                user-id)
          saved (ur/find-user-by-id user-repo user-id)
          location (get @locations (:location-id saved))]
      (is (= 303 (:status response)))
      (is (= "/users/me" (get-in response [:headers "Location"])))
      (is (= "New Name" (:name saved)))
      (is (= "SpotlessSource" (:handle saved)))
      (is (= "New bio" (:description saved)))
      (is (= "public/new.png" (:avatar saved)))
      (is (= "Tartu" (:name location)))
      (is (= 1 (count @locations))))))

(deftest an-invalid-profile-edit-is-a-422-route-response
  (let [locations (atom {})
        user-repo (:users (support/stores))
        deps (app-deps user-repo locations)
        user-id (seeded-user user-repo {:name "Ada" :handle "Ada"})
        response (app-request deps :put "/users/me"
                              {"user-name" "ab"
                               "user-handle" "Ada"
                               "user-description" "Still here"
                               "uploaded-url" ""}
                              user-id)
        body (:body response)]
    (is (= 422 (:status response)))
    (is (str/includes? body "border-status-error"))
    (is (str/includes? body "aria-invalid=\"true\""))
    (is (str/includes? body "role=\"alert\""))
    (is (str/includes? body "value=\"ab\""))
    (is (str/includes? body "Still here"))
    (is (= "Ada" (:name (ur/find-user-by-id user-repo user-id))))
    (is (empty? @locations))))

(deftest profile-completion-requires-a-signed-in-user
  (let [user-repo (:users (support/stores))
        deps (app-deps user-repo (atom {}))]
    (doseq [method [:get :put]]
      (let [response (app-request deps method "/users/me/welcome" {} nil)]
        (is (= 302 (:status response)))
        (is (= "/login?return_to=%2Fusers%2Fme%2Fwelcome"
               (get-in response [:headers "Location"])))))))

(deftest a-signed-in-user-sees-and-saves-the-profile-completion-form
  (let [user-repo (:users (support/stores))
        user-id (seeded-user user-repo {:name "Generated Name"
                                        :handle "GeneratedName"
                                        :location-id 7})
        deps (app-deps user-repo (atom {}))
        page (app-request deps :get "/users/me/welcome" {"return_to" "/groups?x=1"} user-id)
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
    (let [response (app-request deps :put "/users/me/welcome"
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
        user-id (seeded-user user-repo {:name "Generated Name"})
        deps (app-deps user-repo (atom {}))
        response (app-request deps :put "/users/me/welcome"
                              {"user-name" "Sovereign Reader"
                               "return_to" "https://evil.example"}
                              user-id)]
    (is (= 303 (:status response)))
    (is (= "/" (get-in response [:headers "Location"])))))

(deftest an-invalid-display-name-is-refused-with-422
  (let [user-repo (:users (support/stores))
        user-id (seeded-user user-repo {:name "Generated Name"
                                        :handle "GeneratedName"
                                        :location-id 7})
        deps (app-deps user-repo (atom {}))
        response (app-request deps :put "/users/me/welcome"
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

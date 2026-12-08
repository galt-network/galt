(ns galt.core.infrastructure.web.routes-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [galt.connect.domain.search-repository :as search-repo]
            [galt.connect.external.routes :as connect-routes]
            [galt.core.infrastructure.web.helpers :as web-helpers]
            [galt.core.infrastructure.web.routes :as sut]
            [galt.events.domain.event-repository :as er]
            [galt.events.external.routes :as event-routes]
            [galt.groups.external.routes :as group-routes]
            [galt.posts.domain.post-repository :as pr]
            [galt.posts.external.routes :as post-routes]
            [galt.users.domain.user-repository :as ur]
            [galt.users.external.routes :as user-routes]
            [ring.middleware.session.memory :as memory]
            [ring.middleware.session.store :as ss]
            [ring.mock.request :as mock]))

(def ^:private test-user
  {:id (java.util.UUID/fromString "11111111-1111-1111-1111-111111111111")
   :name "Alice"
   :admin false})

(def ^:private deps
  {:user-repo (reify ur/UserRepository
                (find-user-by-id [_ _] nil))
   :asset-url identity
   :render web-helpers/render-html
   :with-layout (fn [_deps h] h)
   :with-new-layout web-helpers/with-new-layout})

(defn- page
  [path session]
  (let [handler (sut/handler (memory/memory-store) (sut/router deps) {})]
    (handler (cond-> (mock/request :get path)
               session (assoc :session session)))))

(defn- link-for-route
  [route & [params]]
  (case route
    :users "/users"
    :groups/new "/groups/new"
    :posts/new "/posts/new"
    :events/new "/events/new"
    :users/by-id (str "/users/" (:id params))
    :groups/by-id (str "/groups/" (:id params))
    :posts/by-id (str "/posts/" (:id params))
    :events/by-id (str "/events/" (:id params))
    (str "/" (name route))))

(defn- shell-deps
  [user]
  (let [find-user (fn [id] (when (= id (:id user)) user))]
    {:user-repo (reify ur/UserRepository
                  (find-user-by-id [_ id] (find-user id)))
     :asset-url identity
     :render web-helpers/render-html
     :with-layout web-helpers/with-layout
     :with-new-layout web-helpers/with-new-layout
     :find-user-by-id find-user
     :search-repo (reify search-repo/SearchRepository
                    (candidates [_ _] []))
     :post-repo (reify pr/PostRepository
                  (list-posts [_ _] []))
     :event-repo (reify er/EventRepository)
     :search-users-use-case (fn [_] [:ok {:users [] :groups {} :locations {}}])
     :list-groups-use-case (fn [_] [:ok {:groups [] :locations {}}])
     :list-events-use-case (fn [_] [:ok []])
     :link-for-route link-for-route
     :infer-location (fn [_] nil)}))

(defn- shell-page
  [path session]
  (let [user (when session test-user)
        deps (shell-deps user)
        router (sut/merge-routers (sut/router deps)
                                  (connect-routes/router deps)
                                  (user-routes/router deps)
                                  (group-routes/router deps)
                                  (post-routes/router deps)
                                  (event-routes/router deps))
        store (memory/memory-store)
        handler (sut/handler store router {:find-user-by-id (:find-user-by-id deps)})]
    (if session
      (do (ss/write-session store "test-session" session)
          (handler (assoc-in (mock/request :get path) [:cookies "ring-session"] {:value "test-session"})))
      (handler (mock/request :get path)))))

(deftest upload-is-for-signed-in-users
  (let [handler (sut/handler (memory/memory-store)
                             (sut/router deps)
                             {:max-upload-bytes 1048576})
        response (handler (mock/request :post "/files"))]
    (is (= 302 (:status response)))
    (is (str/starts-with? (get-in response [:headers "Location"]) "/login"))))

(deftest about-page-is-public-and-in-the-new-layout
  (let [{:keys [status body]} (page "/about" nil)]
    (is (= 200 status))
    (is (str/starts-with? body "<html class=\"dark\" lang=\"en\">"))
    (is (str/includes? body "aria-label=\"Mobile Navigation\""))
    (is (str/includes? body "href=\"/about\""))
    (is (str/includes? body "Who is behind it"))
    (is (str/includes? body "Get in touch"))))

(deftest about-page-marks-about-active
  (let [active (re-seq #"(?s)<a [^>]*aria-current=\"page\"[^>]*>" (:body (page "/about" nil)))]
    (is (= 2 (count active)))
    (is (every? #(str/includes? % "href=\"/about\"") active))))

(deftest footer-shows-the-current-year
  (is (str/includes? (:body (page "/about" nil))
                     (str "© " (java.time.Year/now)))))

(deftest clean-and-legacy-shell-pages-open-one-live-connection
  (doseq [body [(:body (page "/about" nil))
                (:body (shell-page "/connect" nil))]]
    (is (= 1 (count (re-seq #"/live-sse" body))))
    (is (re-find #"data-init=\"@get\([^)]*/live-sse[^)]*\)\"" body))))

(deftest connect-page-renders-in-the-new-shell-with-legacy-assets
  (let [{:keys [status body]} (shell-page "/connect" nil)
        tailwind-at (str/index-of body "/assets/css/tailwind.css")
        bulma-at (str/index-of body "bulma.min.css")
        fontawesome-at (str/index-of body "kit.fontawesome.com")]
    (is (= 200 status))
    (is (str/starts-with? body "<html class=\"dark\" lang=\"en\">"))
    (is (str/includes? body "aria-label=\"Mobile Navigation\""))
    (is (str/includes? body "id=\"connect\""))
    (is (str/includes? body "/assets/css/style.css"))
    (is (str/includes? body "/assets/galt_js_helpers.js"))
    (is (str/includes? body "scittle.js"))
    (is (and tailwind-at bulma-at fontawesome-at))
    (is (< tailwind-at bulma-at))
    (is (< bulma-at fontawesome-at))))

(deftest anonymous-avatar-links-to-login
  (let [body (:body (shell-page "/connect" nil))]
    (is (str/includes? body "href=\"/login\""))
    (is (not (str/includes? body "accountMenuOpen")))
    (is (not (str/includes? body "Log out")))))

(deftest signed-in-avatar-opens-the-account-menu
  (let [{:keys [status body]} (shell-page "/connect" {:user-id (:id test-user)})]
    (is (= 200 status))
    (doseq [[href label] [["/users/me" "Profile"]
                          ["/users/me/identities" "Linked identities"]
                          ["/invitations" "Invitations"]]]
      (is (str/includes? body (str "href=\"" href "\"")))
      (is (str/includes? body (str ">" label "<"))))
    (is (re-find #"(?s)<form[^>]*action=\"/logout\"[^>]*>.*?Log out.*?</form>" body))
    (is (str/includes? body "accountMenuOpen"))
    (is (str/includes? body "data-on:keydown__window"))
    (is (str/includes? body "Escape"))
    (is (str/includes? body "data-on:click__outside"))))

(deftest the-four-old-pages-still-answer
  (doseq [path ["/users" "/groups" "/posts" "/events"]]
    (let [{:keys [status body]} (shell-page path nil)]
      (is (= 200 status) path)
      (is (str/includes? body "aria-label=\"Mobile Navigation\"") path))))

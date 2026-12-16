(ns galt.core.infrastructure.web.routes-test
  (:require [charred.api :as charred]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [clojure.walk]
            [galt.connect.domain.map-points-repository :as map-points-repo]
            [galt.connect.domain.search-repository :as search-repo]
            [galt.connect.domain.use-cases.map-points :as map-points]
            [galt.connect.external.routes :as connect-routes]
            [galt.core.infrastructure.telemetry :as telemetry]
            [galt.core.infrastructure.web.helpers :as web-helpers]
            [galt.core.infrastructure.web.routes :as sut]
            [galt.events.domain.event-repository :as er]
            [galt.events.external.routes :as event-routes]
            [galt.groups.external.routes :as group-routes]
            [galt.learn.domain.lesson-repository :as lesson-repo]
            [galt.learn.domain.use-cases.recent-published-lessons :as recent-lessons]
            [galt.posts.domain.post-repository :as pr]
            [galt.posts.external.routes :as post-routes]
            [galt.users.domain.user-repository :as ur]
            [galt.users.external.routes :as user-routes]
            [reitit.core]
            [reitit.ring]
            [ring.middleware.session.memory :as memory]
            [ring.middleware.session.store :as ss]
            [ring.mock.request :as mock]
            [taoensso.telemere :as tel]))

(def ^:private test-user
  {:id (java.util.UUID/fromString "11111111-1111-1111-1111-111111111111")
   :name "Alice"
   :admin false})

(def ^:private fixed-now
  (java.time.LocalDateTime/of 2026 12 8 12 0))

(defn- fake-lesson-repository
  [rows]
  (reify lesson-repo/LessonRepository
    (add-lesson [_ lesson] lesson)
    (find-lesson-by-id [_ id] (first (filter #(= id (:id %)) rows)))
    (find-lesson-by-slug [_ slug] (first (filter #(= slug (:slug %)) rows)))
    (find-lesson-title-by-slug [_ slug] (some-> (first (filter #(= slug (:slug %)) rows)) :title))
    (update-lesson [_ _ _] nil)
    (delete-lesson [_ _] nil)
    (list-lessons [_ {:keys [published-before]}]
      (->> rows
           (filter #(and (:publish-at %)
                         (not (pos? (compare (:publish-at %) published-before)))))
           (sort-by (juxt :publish-at :created-at))))
    (count-lessons [_] (count rows))))

(defn- recent-lessons-use-case
  [rows]
  (partial recent-lessons/recent-published-lessons-use-case
           {:lesson-repo (fake-lesson-repository rows)
            :clock (constantly fixed-now)}))

(defn- map-points-use-case
  [user-rows event-rows]
  (partial map-points/map-points-use-case
           {:map-points-repo (reify map-points-repo/MapPointsRepository
                               (user-locations [_] user-rows)
                               (events-around [_ _] event-rows)
                               (accepted-user-connections [_] [])
                               (event-rsvps [_ _] [])
                               (group-locations [_] []))
            :clock (constantly fixed-now)}))

(def ^:private deps
  {:user-repo (reify ur/UserRepository
                (find-user-by-id [_ _] nil))
   :asset-url identity
   :render web-helpers/render-html
   :with-layout (fn [_deps h] h)
   :with-new-layout web-helpers/with-new-layout
   :map-points-use-case (map-points-use-case [] [])
   :recent-published-lessons-use-case (recent-lessons-use-case [])})

(defn- page
  [path session]
  (let [handler (sut/handler (memory/memory-store) (sut/router deps) {})]
    (handler (cond-> (mock/request :get path)
               session (assoc :session session)))))

(defn- link-for-route
  [route & [params]]
  (case route
    :groups/new "/groups/new"
    :posts/new "/posts/new"
    :events/new "/events/new"
    :users/by-id (str "/users/" (:id params))
    :groups/by-id (str "/groups/" (:id params))
    :posts/by-id (str "/posts/" (:id params))
    :events/by-id (str "/events/" (:id params))
    :events/rsvp (str "/events/" (:id params) "/rsvp")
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
                    (candidates [_ _] [])
                    (location-labels [_ _] []))
     :post-repo (reify pr/PostRepository
                  (list-posts [_ _] []))
     :event-repo (reify er/EventRepository
                   (add-event [_ event] event)
                   (get-event [_ _] nil)
                   (update-event [_ _ _] nil)
                   (delete-event [_ _] nil)
                   (save-rsvp [_ _] nil)
                   (cancel-rsvp [_ _ _] nil)
                   (find-rsvp [_ _ _] nil)
                   (count-going [_ _] 0)
                   (list-events [_ _] []))
     :clock (constantly fixed-now)
     :link-for-route link-for-route}))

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

(defn- multipart-request
  [uri payload]
  (let [boundary "----galt-test-boundary"]
    (-> (mock/request :post uri)
        (mock/content-type (str "multipart/form-data; boundary=" boundary))
        (mock/body (str "--" boundary "\r\n"
                        "Content-Disposition: form-data; name=\"uploaded-file\"; filename=\"file.bin\"\r\n"
                        "Content-Type: application/octet-stream\r\n\r\n"
                        payload "\r\n--" boundary "--\r\n")))))

(deftest multipart-file-limits-remain-per-route
  (let [echo (fn [req]
               {:status 200
                :body (str (get-in req [:multipart-params "uploaded-file" :size]))})
        handler (sut/handler (memory/memory-store)
                             (reitit.ring/router
                              [["/files" {:post echo}]
                               ["/learn/admin/import" {:post echo}]])
                             {:max-upload-bytes 10
                              :max-import-bytes 100})
        large (apply str (repeat 50 "x"))]
    (is (= 413 (:status (handler (multipart-request "/files" large)))))
    (is (= 200 (:status (handler (multipart-request "/files" "short")))))
    (let [res (handler (multipart-request "/learn/admin/import" large))]
      (is (= 200 (:status res)))
      (is (= "50" (:body res))))))

(deftest about-page-is-public-and-in-the-new-layout
  (let [{:keys [status body]} (page "/about" nil)]
    (is (= 200 status))
    (is (str/starts-with? body "<html class=\"dark\" lang=\"en\">"))
    (is (str/includes? body "aria-label=\"Mobile Navigation\""))
    (is (str/includes? body "href=\"/about\""))
    (is (str/includes? body "Who is behind it"))
    (is (str/includes? body "Get in touch"))
    (is (not (str/includes? body "/assets/js/galt-globe.js")))))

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

(deftest connect-page-renders-in-the-new-shell
  (let [{:keys [status body]} (shell-page "/connect" nil)]
    (is (= 200 status))
    (is (str/starts-with? body "<html class=\"dark\" lang=\"en\">"))
    (is (str/includes? body "aria-label=\"Mobile Navigation\""))
    (is (str/includes? body "id=\"connect\""))
    (is (str/includes? body "Directory Index"))
    (is (str/includes? body "id=\"connect-search\""))
    (is (str/includes? body "id=\"connect-count\""))
    (is (str/includes? body "/assets/css/tailwind.css"))
    (is (str/includes? body "/assets/js/galt-globe.js"))
    (is (str/includes? body "/assets/js/connect-globe.js"))
    (is (str/includes? body "/assets/js/galt-globe-cluster.js"))
    (is (str/includes? body "id=\"connect-globe-view\""))
    (is (not (str/includes? body "bulma.min.css")))
    (is (not (str/includes? body "kit.fontawesome.com")))))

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
    (is (str/includes? body "src=\"/assets/images/default-user-avatar.png\""))
    (is (not (str/includes? body "profile-user-account.svg")))
    (is (str/includes? body "accountMenuOpen"))
    (is (str/includes? body "data-on:keydown__window"))
    (is (str/includes? body "Escape"))
    (is (str/includes? body "data-on:click__outside"))))

(deftest the-legacy-pages-still-answer
  (doseq [path ["/posts"]]
    (let [{:keys [status body]} (shell-page path nil)]
      (is (= 200 status) path)
      (is (str/includes? body "aria-label=\"Mobile Navigation\"") path))))

(defn- attribute
  [html attribute-name]
  (some-> (re-find (re-pattern (str attribute-name "=\"([^\"]*)\"")) html)
          second
          (str/replace "&quot;" "\"")
          (str/replace "&#39;" "'")
          (str/replace "&apos;" "'")
          (str/replace "&amp;" "&")))

(defn- signals
  [html]
  (some-> (attribute html "data-signals")
          charred/read-json
          clojure.walk/keywordize-keys))

(deftest connect-query-cannot-break-out-of-the-signals-attribute
  (let [payload "');alert(1);//"
        {:keys [status body]} (shell-page
                               (str "/connect?query="
                                    (java.net.URLEncoder/encode payload "UTF-8"))
                               nil)
        signals-attribute (attribute body "data-signals")]
    (is (= 200 status))
    (is (some? signals-attribute))
    (is (not (str/includes? signals-attribute "');alert")))
    (is (even? (count (filter #{\'} signals-attribute))))
    (is (= payload (:query (signals body))))))

(defn- landing
  ([]
   (landing [] [] (recent-lessons-use-case []) identity))
  ([user-rows event-rows]
   (landing user-rows event-rows (recent-lessons-use-case []) identity))
  ([user-rows event-rows recent-published-lessons-use-case]
   (landing user-rows event-rows recent-published-lessons-use-case identity))
  ([user-rows event-rows recent-published-lessons-use-case asset-url]
   (let [deps (assoc deps
                     :map-points-use-case (map-points-use-case user-rows event-rows)
                     :recent-published-lessons-use-case recent-published-lessons-use-case
                     :asset-url asset-url)
         handler (sut/handler (memory/memory-store) (sut/router deps) {})]
     (handler (mock/request :get "/")))))

(defn- signed-in-landing
  []
  (let [find-user (fn [id] (when (= id (:id test-user)) test-user))
        deps (assoc deps
                    :user-repo (reify ur/UserRepository
                                 (find-user-by-id [_ id] (find-user id))))
        store (memory/memory-store)
        handler (sut/handler store (sut/router deps) {:find-user-by-id find-user})]
    (ss/write-session store "test-session" {:user-id (:id test-user)})
    (handler (assoc-in (mock/request :get "/") [:cookies "ring-session"] {:value "test-session"}))))

(def ^:private headline
  "Coordinate locally. Learn sovereignly. Build without permission.")

(def ^:private lead
  "A high-signal coordination network for bitcoiners and libertarians. Find nearby allies, study open treatises together, and fund local action directly with Bitcoin.")

(defn- city-user-row
  [id name lat lng]
  {:city-id id :city-name name :city-latitude lat :city-longitude lng})

(defn- country-user-row
  [code name lat lng]
  {:country-code code :country-name name :country-latitude lat :country-longitude lng})

(defn- event-row
  [id title start end lat lng]
  {:id id :title title :start-time start :end-time end
   :latitude lat :longitude lng :hidden? false})

(deftest landing-page-is-public-and-uses-the-new-shell
  (let [{:keys [status body] :as response} (landing)]
    (is (= 200 status))
    (is (str/starts-with? body "<html class=\"dark\" lang=\"en\">"))
    (is (str/includes? body "<title>GALT — Global Alliance for Libertarian Transformation</title>"))
    (is (not (str/includes? body "| Galt</title>")))
    (is (= 1 (count (re-seq #"<meta [^>]*name=\"description\"" body))))
    (is (str/includes? body "galt.is • Global Alliance for Libertarian Transformation"))
    (is (str/includes? body headline))
    (is (str/includes? body lead))
    (is (str/includes? body "Explore Map"))
    (is (str/includes? body "Browse Lessons"))
    (is (str/includes? body "Not a social feed • Keep Signal, Telegram, or Nostr • Founding phase"))
    (is (str/includes? body "GALT map"))
    (is (str/includes? body "landing-globe-rotate-toggle"))
    (is (str/includes? body "Interactive 3D Atlas"))
    (is (str/includes? body "Self-governed local circles"))
    (is (str/includes? body "/assets/js/galt-globe.js"))
    (is (str/includes? body "/assets/js/landing-maps.js"))
    (is (str/includes? body "window.GaltLandingMaps.initGlobe(el)"))
    (is (str/includes? body "window.GaltLandingMaps.setPoints($mapPoints)"))
    (is (str/includes? body "window.GaltLandingMaps.setGroups($mapGroups)"))
    (is (str/includes? body "window.GaltLandingMaps.setArcs($mapArcs)"))
    (is (not (str/includes? body "bulma")))
    (is (not (str/includes? body "Find your people")))
    (is (not (str/includes? body "og:")))
    (is (not (str/includes? body "Search curriculum")))
    (is (not (str/includes? body "aria-current=\"page\"")))
    (is (= [] (:mapPoints (signals body))))
    (is (= [] (:mapArcs (signals body))))))

(deftest landing-page-carries-real-map-points-and-links
  (let [event-id #uuid "01900000-0000-7000-8000-000000000001"
        user-rows (concat (repeat 3 (city-user-row 1 "Tartu" 58.38 26.72))
                          [(city-user-row 2 "Tallinn" 59.44 24.75)]
                          (repeat 2 (country-user-row "EE" "Estonia" 58.6 25.0)))
        event-rows [(event-row event-id "Tartu Salon"
                               (.plusDays fixed-now 1) nil 58.37 26.73)]
        {:keys [status body]} (landing user-rows event-rows)
        page-signals (signals body)]
    (is (= 200 status))
    (is (= [{:id "city-1" :kind "city" :lat 58.38 :lng 26.72 :label "Tartu"
             :count 3
             :href "/connect?location=Tartu"}
            {:id "city-2" :kind "city" :lat 59.44 :lng 24.75 :label "Tallinn"
             :count 1
             :href "/connect?location=Tallinn"}
            {:id "country-EE" :kind "city" :lat 58.6 :lng 25.0 :label "Estonia"
             :count 2
             :href "/connect?location=Estonia"}
            {:id (str "event-" event-id) :kind "event"
             :lat 58.37 :lng 26.73 :label "Tartu Salon"
             :href (str "/events/" event-id)}]
           (:mapPoints page-signals)))
    (is (= []
           (:mapArcs page-signals)))
    (is (every? (fn [point]
                  (= (if (= "city" (:kind point))
                       #{:id :kind :lat :lng :label :href :count}
                       #{:id :kind :lat :lng :label :href})
                     (set (keys point))))
                (:mapPoints page-signals)))))

(def ^:private core-principles
  [["Optional Anonymity"
    "Authenticate with Nostr, Lightning LNURL-auth, or a chosen alias—no email or KYC required."]
   ["Self-Governed Groups"
    "Local circles and study cohorts set their own rules, with no super-admin or central moderation."]
   ["Non-Custodial Bitcoin"
    "Fund meetups, print runs, and local initiatives directly peer-to-peer with Bitcoin and Lightning."]
   ["Existing Chat Tools"
    "GALT handles discovery and curriculum—it never tries to replace Signal, Telegram, or Mastodon."]
   ["Open Source"
    "Transparent software, open governance primitives, and a public curriculum published on GitHub."]
   ["Decentralization Path"
    "Architected from day one to evolve onto open Bitcoin and Nostr relay protocols."]])

(deftest landing-page-shows-the-core-principles
  (let [{:keys [status body]} (landing)]
    (is (= 200 status))
    (is (str/includes? body "Architecture &amp; Ethos"))
    (is (str/includes? body "Core Principles — High-signal coordination, zero custody"))
    (doseq [[title copy] core-principles]
      (is (str/includes? body (str ">" title "<")) title)
      (is (str/includes? body copy) copy))))

(def ^:private how-it-works
  [["01 • Join" "Optionally Anonymous"
    "Sign in with a Lightning wallet or Nostr key in seconds, or browse openly."]
   ["02 • Discover" "People, Groups, Lessons"
    "Explore nearby circles, upcoming salons, and open treatises at your own pace."]
   ["03 • Connect" "Organize Locally"
    "Meet allies in your city and continue coordination in Signal, Telegram, or Nostr."]
   ["04 • Fund" "Bitcoin &amp; Lightning"
    "Support speakers, venues, and local projects directly without intermediaries."]])

(deftest landing-page-shows-how-it-works-and-the-founding-phase
  (let [{:keys [status body]} (landing)]
    (is (= 200 status))
    (is (str/includes? body ">Workflow<"))
    (is (str/includes? body ">How It Works<"))
    (doseq [[step title copy] how-it-works]
      (is (str/includes? body (str ">" step "<")) step)
      (is (str/includes? body (str ">" title "<")) title)
      (is (str/includes? body copy) copy))
    (is (str/includes? body ">Founding Phase<"))
    (is (str/includes? body "Founding Phase — Help shape the network and curriculum"))
    (is (str/includes? body
                       "Be the first in your area to seed a local circle, host a study salon, or contribute to the open library."))
    (doseq [label ["Join as an early member" "Start a Group" "Propose a Lesson Topic"]]
      (is (str/includes? body label) label))))

(def ^:private discovery-map-copy
  {:eyebrow "Connect"
   :headline "Discover allies by place, group, or event"
   :paragraph "You choose how precise your location is: a city, a country, or an exact point. Once you find a local reading circle or meetup, move the conversation straight to Signal, Telegram, or Nostr."
   :cta "Be the first in your area"
   :card-label "Discovery Map Preview"})

(defn- discovery-map-section
  [body]
  (let [start (str/index-of body "id=\"connect-preview\"")
        end (or (str/index-of body "id=\"learn-carousel\"")
                (str/index-of body "id=\"how-it-works\""))]
    (when (and start end (> end start))
      (subs body start end))))

(deftest landing-page-shows-the-discovery-map-preview
  (let [{:keys [status body]} (landing)
        section (discovery-map-section body)]
    (is (= 200 status))
    (is (some? section))
    (is (str/includes? section (:card-label discovery-map-copy)))
    (is (str/includes? section (str ">" (:eyebrow discovery-map-copy) "<")))
    (is (str/includes? section (:headline discovery-map-copy)))
    (is (str/includes? section (:paragraph discovery-map-copy)))
    (is (str/includes? section (:cta discovery-map-copy)))
    (is (str/includes? section "aspect-video"))
    (is (str/includes? body "href=\"#connect-preview\""))))

(deftest landing-page-discovery-map-is-bare-without-data
  (let [{:keys [status body]} (landing)
        section (discovery-map-section body)]
    (is (= 200 status))
    (is (str/includes? section "id=\"galt-flat-map\""))
    (is (str/includes? section "<svg"))
    (is (str/includes? section "viewBox=\"0 -11.25 360 202.5\""))
    (is (str/includes? section "M120.43 170.04"))
    (is (not (str/includes? body "data-galt-map-marker")))
    (is (not (str/includes? section "id=\"discovery-map-legend\"")))
    (is (not (str/includes? section "Founding Members")))
    (is (not (str/includes? section ">Events<")))
    (doseq [sample ["Austin" "Zurich" "Prague" "Tokyo" "Buenos Aires" "Bangkok"]]
      (is (not (str/includes? section sample)) sample))))

(deftest landing-page-discovery-map-shows-the-events-legend-only-with-events
  (let [event (event-row #uuid "01900000-0000-7000-8000-000000000002" "Tartu Salon"
                         (.plusDays fixed-now 1) nil 58.37 26.73)
        city (city-user-row 1 "Tartu" 58.38 26.72)
        with-event (:body (landing [city] [event]))
        cities-only (:body (landing [city] []))]
    (is (str/includes? (discovery-map-section with-event) "id=\"discovery-map-legend\""))
    (is (str/includes? (discovery-map-section with-event) "Founding Members"))
    (is (str/includes? (discovery-map-section with-event) ">Events<"))
    (is (not (str/includes? (discovery-map-section cities-only) "id=\"discovery-map-legend\"")))
    (is (not (str/includes? with-event "data-galt-map-marker")))))

(def ^:private anonymous-login-dialogs
  [{:id "join-dialog"
    :copy "By logging in you can join the founding phase: add your city to the map, find allies near you and shape the curriculum. No email, no KYC: log in with Nostr or Lightning."
    :login-href "/login"}
   {:id "be-first-dialog"
    :copy "By logging in you can set your city on the map and seed the first circle in your area."
    :login-href "/login"}
   {:id "start-group-dialog"
    :copy "By logging in you can start a group and set its rules."
    :login-href "/login?return_to=/groups/new"}
   {:id "propose-dialog"
    :copy "To suggest a topic, please log in first. No personal information needed."
    :login-href "/login"}])

(defn- dialog-html
  [body id]
  (re-find (re-pattern (str "(?s)<dialog [^>]*id=\"" id "\"[^>]*>.*?</dialog>"))
           body))

(defn- tag-with-id
  [body id]
  (re-find (re-pattern (str "<[a-z]+ [^>]*id=\"" id "\"[^>]*>")) body))

(defn- unescape
  [s]
  (-> s
      (str/replace "&apos;" "'")
      (str/replace "&#39;" "'")
      (str/replace "&quot;" "\"")
      (str/replace "&amp;" "&")))

(deftest landing-page-anonymous-calls-to-action-open-anonymous-login-dialogs
  (let [{:keys [status body]} (landing)
        dialog-specs anonymous-login-dialogs]
    (is (= 200 status))
    (is (= 4 (count (re-seq #"<dialog" body))))
    (doseq [{:keys [id copy login-href]} dialog-specs]
      (let [dialog (dialog-html body id)]
        (is (some? dialog) id)
        (is (str/includes? dialog copy) id)
        (is (str/includes? dialog ">Not now<") id)
        (is (str/includes? dialog ">Log in<") id)
        (is (str/includes? dialog (str "href=\"" login-href "\"")) id)))
    (is (not (str/includes? body "href=\"#\"")))))

(deftest landing-page-calls-to-action-are-wired-to-their-dialogs
  (let [body (:body (landing))]
    (doseq [[trigger-id dialog-id] [["join-early-user-cta" "join-dialog"]
                                    ["be-first-cta" "be-first-dialog"]
                                    ["start-group-cta" "start-group-dialog"]
                                    ["propose-topic-cta" "propose-dialog"]]]
      (let [tag (some-> (tag-with-id body trigger-id) unescape)]
        (is (some? tag) trigger-id)
        (is (str/includes? tag (str "$dialog = '" dialog-id "'")) trigger-id)))
    (is (not (str/includes? body "href=\"#\"")))))

(deftest landing-page-dialogs-are-native-and-close-on-escape-and-backdrop
  (let [body (:body (landing))]
    (is (str/includes? body "data-signals:dialog=\"&apos;&apos;\""))
    (doseq [{:keys [id]} anonymous-login-dialogs]
      (let [dialog (some-> (dialog-html body id) unescape)]
        (is (str/includes? dialog "data-effect") id)
        (is (str/includes? dialog "showModal()") id)
        (is (str/includes? dialog "close()") id)
        (is (str/includes? dialog (str "$dialog === '" id "'")) id)
        (is (str/includes? dialog "data-on:close=\"$dialog = ''\"") id)
        (is (str/includes? dialog "data-on:click=\"evt.target === el && ($dialog = '')\"") id)))))

(deftest landing-page-signed-in-users-get-actions-not-join-dialogs
  (let [{:keys [status body]} (signed-in-landing)
        start-group-tag (some-> (tag-with-id body "start-group-cta") unescape)]
    (is (= 200 status))
    (is (nil? (tag-with-id body "join-early-user-cta")))
    (is (nil? (tag-with-id body "be-first-cta")))
    (is (not (str/includes? body "By logging in you can join the founding phase")))
    (is (not (str/includes? body "By logging in you can set your city on the map")))
    (is (some? start-group-tag))
    (is (str/includes? start-group-tag "href=\"/groups/new\""))
    (is (not (str/includes? start-group-tag "data-on:click")))
    (is (str/includes? (some-> (tag-with-id body "propose-topic-cta") unescape)
                       "$dialog = 'topic-suggestion-dialog'"))
    (is (some? (dialog-html body "topic-suggestion-dialog")))
    (is (str/includes? body ">Topic title<"))
    (is (not (str/includes? body "id=\"join-dialog\"")))
    (is (not (str/includes? body "id=\"be-first-dialog\"")))
    (is (not (str/includes? body "id=\"start-group-dialog\"")))
    (is (not (str/includes? body "id=\"propose-dialog\"")))))

(deftest landing-page-signed-in-suggestion-dialog-is-a-form
  (let [body (:body (signed-in-landing))
        dialog (some-> (dialog-html body "topic-suggestion-dialog") unescape)]
    (is (some? dialog))
    (is (str/includes? dialog "id=\"topic-suggestion-form-slot\""))
    (is (not (str/includes? dialog "Topic suggestion form (#36)")))
    (is (str/includes? dialog "@post('/learn/topic-suggestions')"))
    (is (str/includes? dialog ">Topic title<"))
    (is (re-find #"<input[^>]*data-bind=\"title\"[^>]*type=\"text\"" dialog))
    (is (str/includes? dialog ">What should it be about?<"))
    (is (re-find #"<textarea[^>]*data-bind=\"description\"" dialog))
    (is (str/includes? dialog ">Cancel<"))
    (is (str/includes? dialog ">Submit suggestion<"))
    (is (str/includes? dialog ">Thank you for your suggestion.<"))
    (is (str/includes? dialog ">Close<"))
    (is (str/includes? dialog "data-show=\"!$suggestionSent\""))
    (is (str/includes? dialog "data-show=\"$suggestionSent\""))
    (is (str/includes? dialog "data-text=\"$titleError\""))
    (is (str/includes? dialog "data-text=\"$descriptionError\""))
    (is (str/includes? dialog "$suggestionSent = false"))))

(deftest landing-page-keeps-the-design-section-order
  (let [body (:body (landing [] []
                            (recent-lessons-use-case
                             [{:id (random-uuid) :title "Sound Money" :slug "sound-money"
                               :summary "Summary" :topics [] :publish-at fixed-now
                               :created-at fixed-now}])))
        positions (mapv #(str/index-of body %)
                        ["id=\"hero\""
                         "id=\"principles\""
                         "id=\"connect-preview\""
                         "id=\"learn-carousel\""
                         "id=\"how-it-works\""
                         "id=\"founding-phase\""])]
    (is (every? some? positions) positions)
    (is (apply < positions) positions)))

(defn- carousel-section
  [body]
  (let [start (str/index-of body "id=\"learn-carousel\"")
        end (str/index-of body "id=\"how-it-works\"")]
    (when (and start end (> end start))
      (subs body start end))))

(defn- card
  [body slug next-slug]
  (let [href-at (str/index-of body (str "href=\"/learn/" slug "\""))
        start (when href-at (str/last-index-of body "<a " href-at))
        end (if next-slug
              (some->> (str/index-of body (str "href=\"/learn/" next-slug "\""))
                       (str/last-index-of body "<a "))
              (str/index-of body "</a>" start))]
    (when (and start end (> end start))
      (subs body start end))))

(defn- published-lesson
  [slug published-at & {:keys [title summary thumbnail-key topics created-at]}]
  {:id (random-uuid)
   :title (or title (str "Lesson " slug))
   :slug slug
   :summary (or summary (str "Summary of " slug))
   :thumbnail-key thumbnail-key
   :topics (vec topics)
   :content "Body"
   :publish-at published-at
   :created-at (or created-at published-at)})

(defn- carousel-rows
  []
  [(published-lesson "sound-money" (.minusDays fixed-now 1)
                     :title "Sound Money vs. Fiat Inflation"
                     :summary "Why fixed-supply money outlasts state credit."
                     :thumbnail-key "public/sound-money.png"
                     :topics ["sound money" "austrian economics" "money"])
   (published-lesson "natural-rights" (.minusDays fixed-now 2)
                     :title "Natural Rights & Self-Ownership"
                     :summary "Property, non-aggression, and polycentric order."
                     :topics [])])

(deftest landing-page-shows-the-five-newest-published-lessons
  (let [published (mapv (fn [days-ago]
                          (published-lesson (str "lesson-" days-ago)
                                            (.minusDays fixed-now days-ago)
                                            :title (str "Lesson " days-ago)))
                        (range 1 8))
        rows (conj published
                   (published-lesson "draft" nil)
                   (published-lesson "scheduled" (.plusDays fixed-now 1)))
        {:keys [status body]} (landing [] [] (recent-lessons-use-case rows))
        section (carousel-section body)]
    (is (= 200 status))
    (is (some? section))
    (is (= 5 (count (re-seq #"data-carousel-card=\"true\"" section))))
    (is (= ["lesson-1" "lesson-2" "lesson-3" "lesson-4" "lesson-5"]
           (mapv second (re-seq #"href=\"/learn/([^\"]+)\"" section))))
    (is (not (str/includes? section "/learn/lesson-6")))
    (is (not (str/includes? section "/learn/lesson-7")))
    (is (not (str/includes? section "/learn/draft")))
    (is (not (str/includes? section "/learn/scheduled")))))

(deftest landing-page-shows-the-learn-carousel
  (let [{:keys [status body]} (landing [] []
                                       (recent-lessons-use-case (carousel-rows))
                                       (fn [key] (str "https://assets.test/" key)))
        section (carousel-section body)]
    (is (= 200 status))
    (is (some? section))
    (is (str/includes? section "Learn • Growing Open Library"))
    (is (str/includes? section "Valuable on your own, richer with a group"))
    (is (str/includes?
         section
         "Self-paced treatises on sound money, Austrian economics, and sovereign tooling—designed for solo study or local salon discussion."))
    (is (str/includes? section "id=\"learn-carousel-track\""))
    (is (str/includes? section "data-on:scroll"))
    (is (= 1 (count (re-seq #"aria-label=\"Previous lesson\"" section))))
    (is (= 1 (count (re-seq #"aria-label=\"Next lesson\"" section))))
    (is (= 1 (count (re-seq #"aria-label=\"Scroll left\"" section))))
    (is (= 1 (count (re-seq #"aria-label=\"Scroll right\"" section))))
    (is (str/includes? section "data-show=\"!$learnAtStart\""))
    (is (str/includes? section "data-show=\"!$learnAtEnd\""))
    (is (str/includes? section "data-show=\"$learnPages &gt; 0\""))
    (is (str/includes? section "role=\"group\""))
    (is (str/includes? section "aria-label=\"Lesson carousel pagination\""))
    (is (not (str/includes? section "role=\"tablist\"")))
    (is (< (str/index-of section "aria-label=\"Lesson carousel pagination\"")
           (str/index-of section "id=\"learn-carousel-track\"")))
    (is (= 2 (count (re-seq #"data-carousel-card=\"true\"" section))))
    (is (= 2 (count (re-seq #"aria-label=\"Go to lesson" section))))
    (is (re-find #"(?:aria-label=\"Go to lesson 1\"[^>]*aria-current=\"true\"|aria-current=\"true\"[^>]*aria-label=\"Go to lesson 1\")" section))
    (is (str/includes? section "href=\"/learn/sound-money\""))
    (is (str/includes? section ">Sound Money vs. Fiat Inflation<"))
    (is (str/includes? section "Why fixed-supply money outlasts state credit."))
    (is (str/includes? section "https://assets.test/public/sound-money.png"))
    (is (str/includes? section "href=\"/learn/natural-rights\""))
    (is (str/includes? section ">Natural Rights &amp; Self-Ownership<"))
    (is (str/includes? (card body "natural-rights" nil)
                       "data-lesson-placeholder=\"true\""))
    (is (not (str/includes? (card body "natural-rights" nil) "<img")))))

(deftest learn-carousel-cards-show-at-most-two-topics
  (let [body (:body (landing [] []
                             (recent-lessons-use-case (carousel-rows))))
        with-topics (card body "sound-money" "natural-rights")
        without-topics (card body "natural-rights" nil)]
    (is (str/includes? with-topics "sound money • austrian economics"))
    (is (not (str/includes? with-topics "austrian economics • money")))
    (is (not (str/includes? with-topics ">money<")))
    (is (str/includes? with-topics "data-topic-label=\"true\""))
    (is (not (str/includes? without-topics " • ")))
    (is (not (str/includes? without-topics "data-topic-label")))))

(deftest learn-carousel-is-left-out-without-published-lessons
  (doseq [rows [[] [(published-lesson "draft" nil)]
                [(published-lesson "scheduled" (.plusDays fixed-now 1))]]]
    (let [{:keys [status body]} (landing [] [] (recent-lessons-use-case rows))
          section (carousel-section body)]
      (is (= 200 status))
      (is (nil? (str/index-of body "id=\"learn-carousel\"")))
      (is (not (str/includes? body "Learn • Growing Open Library")))
      (is (nil? section)))))

(deftest unknown-routes-return-404
  (let [handler (sut/handler (memory/memory-store) (sut/router deps) {})]
    (is (= 404 (:status (handler (mock/request :get "/favicon.ico")))))))

(deftest assets-are-cached-for-a-day
  (let [handler (sut/handler (memory/memory-store) (sut/router deps) {})
        response (handler (mock/request :get "/assets/css/style.css"))]
    (is (= 200 (:status response)))
    (is (= "public, max-age=86400" (get-in response [:headers "Cache-Control"])))))

(deftest default-user-avatar-is-served-from-the-assets-route
  (let [handler (sut/handler (memory/memory-store) (sut/router deps) {})
        response (handler (mock/request :get "/assets/images/default-user-avatar.png"))]
    (is (= 200 (:status response)))
    (is (= "image/png" (get-in response [:headers "Content-Type"])))
    (is (= "public, max-age=86400" (get-in response [:headers "Cache-Control"])))))

(deftest globe-core-falls-back-and-lets-the-page-pin-globe-gl
  (let [handler (sut/handler (memory/memory-store) (sut/router deps) {})
        core-response (handler (mock/request :get "/assets/js/galt-globe.js"))
        landing-response (handler (mock/request :get "/assets/js/landing-maps.js"))
        core (slurp (:body core-response))
        landing (slurp (:body landing-response))]
    (is (= 200 (:status core-response)))
    (is (= "public, max-age=86400" (get-in core-response [:headers "Cache-Control"])))
    (is (str/includes? core "crossOrigin = \"anonymous\""))
    (is (str/includes? core "window.addEventListener(\"load\""))
    (is (str/includes? core "data-globe-url"))
    (is (str/includes? core "data-globe-integrity"))
    (is (str/includes? core "data-globe-option"))
    (is (str/includes? core "(prefers-reduced-motion: reduce)"))
    (is (str/includes? core "root.GaltGlobe"))
    (is (not (str/includes? core "cdn.jsdelivr.net")))
    (is (= 200 (:status landing-response)))
    (is (str/includes? landing "window.GaltLandingMaps"))
    (is (str/includes? landing "enableZoom: true"))
    (is (str/includes? landing "place: place"))
    (is (str/includes? landing "remove: remove"))
    (is (str/includes? landing "project: project"))
    (is (str/includes? landing "setPoints"))
    (is (str/includes? landing "setGroups"))
    (is (str/includes? landing "setArcs"))
    (is (str/includes? landing "setAutoRotate"))
    (is (str/includes? landing "htmlElementsData"))
    (is (not (str/includes? landing "GaltMaps")))))

(deftest invalid-route-telemetry-mode-fails-fast
  (let [ok-handler (constantly {:status 200})]
    (doseq [[path router]
            [["/bad" (reitit.ring/router
                      [["/bad" {:telemetry :bogus :get ok-handler}]])]
             ["/bad-method" (reitit.ring/router
                             [["/bad-method" {:telemetry :on
                                              :get {:handler ok-handler
                                                    :telemetry :bogus}}]])]
             ["/bad-custom" (reitit.ring/router
                             [["/bad-custom" {:weird {:handler ok-handler
                                                      :telemetry :bogus}}]])]]]
      (doseq [build-handler [(fn [] (sut/handler (memory/memory-store) router {}))
                             (fn [] (sut/merge-routers router))]]
        (let [ex (try
                   (build-handler)
                   nil
                   (catch Exception e e))]
          (is (instance? clojure.lang.ExceptionInfo ex))
          (is (str/includes? (ex-message ex) path))
          (is (str/includes? (ex-message ex) ":bogus")))))))

(deftest route-telemetry-mode-controls-access-logging-test
  (let [handler (sut/handler
                  (memory/memory-store)
                  (reitit.ring/router
                    [["/on" {:telemetry :on :get (constantly {:status 200})}]
                     ["/off" {:telemetry :off :get (constantly {:status 200})}]])
                  {})
        signals (atom [])]
    (tel/with-handler :capture-routes (fn [signal] (swap! signals conj signal)) {:async nil}
      (do
        (is (= 200 (:status (handler (mock/request :get "/on")))))
        (is (= 1 (count @signals)))
        (is (= 200 (:status (handler (mock/request :get "/off")))))
        (is (= 1 (count @signals)))))))

(deftest disabled-route-exception-signal-is-filtered-by-otel-handler-test
  (let [handler (sut/handler
                  (memory/memory-store)
                  (reitit.ring/router
                    [["/boom" {:telemetry :off
                               :get (fn [_] (throw (ex-info "boom" {})))}]])
                  {})
        signals (atom [])]
    (tel/with-handler :capture-boom (fn [signal] (swap! signals conj signal)) {:async nil}
      (try
        (handler (mock/request :get "/boom"))
        (catch Exception _)))
    (is (= 1 (count @signals)))
    (is (false? (get-in (first @signals) [:ctx ::telemetry/logs-enabled?])))
    (is (nil? ((telemetry/route-aware-otel-handler identity) (first @signals))))))

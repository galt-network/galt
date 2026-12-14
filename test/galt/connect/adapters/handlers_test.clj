(ns galt.connect.adapters.handlers-test
  (:require
    [charred.api :as charred]
    [clojure.string :as str]
    [clojure.test :refer [deftest is]]
    [galt.connect.adapters.handlers :as handlers]
    [galt.connect.adapters.memory-search-repository :as memory]
    [galt.core.adapters.sse-helpers :as sse]
    [galt.core.infrastructure.web.helpers :as web-helpers :refer [->json]]
    [java-time.api :as jt]
    [ring.middleware.params :refer [wrap-params]]
    [ring.mock.request :as mock]))

(def ^:private fixed-now
  (jt/local-date-time 2026 12 8 12 0))

(defn- user-hit
  [id title & {:as extra}]
  (merge {:type :user
          :id id
          :title title
          :description "Engineer"
          :activity-at id
          :location-label "Zurich, CH"
          :location-latitude 47.3769
          :location-longitude 8.5417
          :created-at (jt/local-date-time 2024 1 5 9 0)}
         extra))

(defn- group-hit
  [id title & {:as extra}]
  (merge {:type :group
          :id id
          :title title
          :description "A local circle"
          :activity-at id
          :location-label "Austin, TX"
          :location-latitude 30.2672
          :location-longitude -97.7431
          :created-at (jt/local-date-time 2024 2 10 9 0)
          :members 3}
         extra))

(defn- event-hit
  [id title & {:as extra}]
  (merge {:type :event
          :id id
          :title title
          :description "Monthly gathering"
          :activity-at id
          :location-label "Austin, TX"
          :location-latitude 30.2672
          :location-longitude -97.7431
          :publish-at (jt/minus fixed-now (jt/days 2))
          :start-time (jt/local-date-time 2026 12 14 19 0)
          :end-time nil
          :format "live"
          :going 4}
         extra))

(def ^:private mixed-hits
  [(user-hit 1 "Ada")
   (group-hit 2 "Builders")
   (event-hit 3 "Bitcoin Meetup")
   (event-hit 4 "Remote Clinic" :format "online" :location-label nil
              :location-latitude nil :location-longitude nil)])

(defn- stub-deps
  [& {:as extra}]
  (merge {:render web-helpers/render-html
          :layout :content
          :link-for-route (fn [route {:keys [id]}]
                            (case route
                              :users/by-id (str "/users/" id)
                              :groups/by-id (str "/groups/" id)
                              :events/by-id (str "/events/" id)))
          :asset-url (fn [key] (str "https://assets.test/" key))
          :clock (constantly fixed-now)
          :search-repo (memory/new-memory-search-repository mixed-hits)}
         extra))

(defn- call
  [deps req]
  ((wrap-params (fn [r] (handlers/show-connect deps r))) req))

(defn- body
  [deps req]
  (:body (call deps req)))

(defn- capture-sse
  [_req send-cb]
  (let [sent (atom [])]
    (send-cb (fn [& args] (swap! sent conj (vec args))))
    {:status 200 :body @sent}))

(defn- datastar-req
  ([signals] (datastar-req signals "inner"))
  ([signals patch-mode]
   (-> (mock/request :get "/connect")
       (mock/header "datastar-request" "true")
       (mock/query-string {"datastar" (->json signals)
                           "patch-mode" patch-mode}))))

(defn- sent-html
  [resp]
  (->> (:body resp)
       (filter #(= :html (first %)))
       (map (fn [[_ html opts]] {:html (web-helpers/render-html html) :opts opts}))))

(defn- sent-signals
  [resp]
  (->> (:body resp)
       (filter #(= :signals (first %)))
       (map second)
       last))

(defn- patch
  [resp selector]
  (:html (first (filter #(= selector (get-in % [:opts :selector])) (sent-html resp)))))

(defn- unescape-html
  [value]
  (-> value
      (str/replace "&quot;" "\"")
      (str/replace "&#39;" "'")
      (str/replace "&lt;" "<")
      (str/replace "&gt;" ">")
      (str/replace "&amp;" "&")))

(defn- globe-points
  [html]
  (some-> (re-find #" data-points=\"([^\"]*)\"" html)
          second
          unescape-html
          charred/read-json
          (->> (map #(update-keys % keyword)))))

(deftest connect-page-returns-ok
  (is (= 200 (:status (call (stub-deps) (mock/request :get "/connect"))))))

(deftest connect-page-is-the-directory-design
  (let [html (body (stub-deps) (mock/request :get "/connect"))]
    (is (str/includes? html "Directory Index"))
    (is (str/includes? html ">Connect<"))
    (is (str/includes? html "Browse users, local groups, and events across the network."))
    (is (str/includes? html "id=\"connect-search\""))
    (is (str/includes? html "Name or location..."))
    (is (str/includes? html ">Search<"))
    (is (str/includes? html ">Entity Type<"))
    (is (str/includes? html "id=\"connect-extra-filters\""))
    (is (str/includes? html "id=\"connect-count\""))
    (is (str/includes? html "id=\"connect-hits\""))))

(deftest connect-page-has-a-working-filters-disclosure
  (let [html (body (stub-deps) (mock/request :get "/connect"))]
    (is (re-find #"<button[^>]*aria-expanded=\"false\"" html))
    (is (re-find #"<button[^>]*aria-controls=\"connect-extra-filters\"" html))
    (is (str/includes? html "data-on:click=\"$filtersOpen = !$filtersOpen\""))
    (is (str/includes? html "aria-label=\"Filters\""))))

(deftest connect-page-lists-users-groups-and-events
  (let [html (body (stub-deps) (mock/request :get "/connect"))]
    (doseq [[href title] [["/users/1" "Ada"]
                          ["/groups/2" "Builders"]
                          ["/events/3" "Bitcoin Meetup"]]]
      (is (str/includes? html (str "href=\"" href "\"")) href)
      (is (str/includes? html (str ">" title "<")) title))
    (is (= 4 (count (re-seq #"<h2" html))))
    (is (not (str/includes? html ">Post<")))))

(deftest connect-row-shows-picture-badge-location-date-and-size
  (let [deps (stub-deps :search-repo
                        (memory/new-memory-search-repository
                         [(user-hit 1 "Ada" :image-key "public/ada.png")
                          (group-hit 2 "Builders" :image-key "public/builders.png")
                          (event-hit 3 "Bitcoin Meetup" :image-key "public/meetup.png")]))
        html (body deps (mock/request :get "/connect"))]
    (is (str/includes? html "https://assets.test/public/ada.png"))
    (is (str/includes? html "https://assets.test/public/builders.png"))
    (is (str/includes? html "https://assets.test/public/meetup.png"))
    (is (str/includes? html "Zurich, CH"))
    (is (str/includes? html "Austin, TX"))
    (is (str/includes? html ">User<"))
    (is (str/includes? html ">Group<"))
    (is (str/includes? html ">Event • Live<"))
    (is (str/includes? html "Joined Jan 2024"))
    (is (str/includes? html "Created Feb 2024"))
    (is (str/includes? html ">3 members<"))
    (is (str/includes? html "Dec 14, 2026 • 19:00"))
    (is (str/includes? html ">4 going<"))))

(deftest connect-online-event-shows-its-badge
  (let [html (body (stub-deps :search-repo
                              (memory/new-memory-search-repository
                               [(event-hit 4 "Remote Clinic" :format "online")]))
                   (mock/request :get "/connect"))]
    (is (str/includes? html ">Event • Online<"))
    (is (not (str/includes? html ">Event • Live<")))))

(deftest connect-rows-without-a-picture-use-the-default-user-avatar-and-icons
  (let [html (body (stub-deps) (mock/request :get "/connect"))
        start (str/index-of html "id=\"connect-hits\"")
        end (str/index-of html "id=\"connect-globe-view\"")
        rows (when (and start end) (subs html start end))]
    (is (str/includes? rows "src=\"/assets/images/default-user-avatar.png\""))
    (is (not (str/includes? rows ">person<")))
    (is (str/includes? rows ">groups<"))
    (is (not (str/includes? rows ">event<")))
    (is (str/includes? rows "src=\"/assets/images/default-event-picture.png\""))))

(deftest connect-user-hits-without-an-avatar-use-the-default-in-globe-cards
  (let [deps (stub-deps :search-repo
                        (memory/new-memory-search-repository
                         [(user-hit 1 "Ada" :image-key "public/ada.png")
                          (user-hit 2 "No Avatar")]))
        html (body deps (mock/request :get "/connect"))
        points (into {} (map (juxt :id identity) (globe-points html)))]
    (is (= "https://assets.test/public/ada.png" (get-in points ["user-1" :image])))
    (is (= "/assets/images/default-user-avatar.png" (get-in points ["user-2" :image])))))

(deftest connect-datastar-globe-cards-use-the-default-user-avatar
  (with-redefs [sse/with-sse capture-sse]
    (let [resp (call (stub-deps :search-repo
                                (memory/new-memory-search-repository
                                 [(user-hit 1 "No Avatar")]))
                     (datastar-req {}))
          points (globe-points (patch resp "#connect-globe-data"))]
      (is (= "/assets/images/default-user-avatar.png" (:image (first points)))))))

(deftest connect-page-shows-the-exact-total-and-type-counts
  (let [html (body (stub-deps) (mock/request :get "/connect"))]
    (is (str/includes? html ">4 Hits<"))
    (is (re-find #"id=\"connect-count-user\"[^>]*>1<" html))
    (is (re-find #"id=\"connect-count-group\"[^>]*>1<" html))
    (is (re-find #"id=\"connect-count-event\"[^>]*>2<" html))))

(deftest connect-page-says-one-hit-in-the-singular
  (let [html (body (stub-deps :search-repo
                              (memory/new-memory-search-repository [(user-hit 1 "Ada")]))
                   (mock/request :get "/connect"))]
    (is (str/includes? html ">1 Hit<"))
    (is (not (str/includes? html ">1 Hits<")))))

(deftest connect-page-shows-no-matches
  (let [html (body (stub-deps :search-repo (memory/new-memory-search-repository []))
                   (mock/request :get "/connect"))]
    (is (str/includes? html "No matches"))
    (is (str/includes? html ">0 Hits<"))))

(deftest connect-page-prefills-the-query-from-the-url
  (let [html (body (stub-deps) (mock/query-string (mock/request :get "/connect") {:query "Ada"}))]
    (is (str/includes? html "value=\"Ada\""))
    (is (str/includes? html ">Ada<"))
    (is (not (str/includes? html ">Builders<")))))

(deftest connect-search-matches-a-handle-with-or-without-at
  (let [deps (stub-deps :search-repo
                        (memory/new-memory-search-repository
                         [(user-hit 1 "Ada" :handle "SpotlessSource")
                          (group-hit 2 "Builders")]))]
    (doseq [query ["@SpotlessSource" "spotlesssource" "SPOTLESSSOURCE"]]
      (let [html (body deps (mock/query-string (mock/request :get "/connect") {:query query}))]
        (is (str/includes? html ">Ada<") query)
        (is (not (str/includes? html ">Builders<")) query)))))

(deftest connect-url-prefills-filters-from-query-params
  (let [html (body (stub-deps) (mock/query-string (mock/request :get "/connect") {:types "event"}))
        unescaped (unescape-html html)]
    (is (not (str/includes? html ">Ada<")))
    (is (not (str/includes? html ">Builders<")))
    (is (str/includes? html ">Bitcoin Meetup<"))
    (is (str/includes? unescaped "\"user\": false"))
    (is (str/includes? unescaped "\"event\": true")))
  (let [html (body (stub-deps) (mock/query-string (mock/request :get "/connect") {:types "user,group"}))]
    (is (str/includes? html ">Ada<"))
    (is (str/includes? html ">Builders<"))
    (is (not (str/includes? html ">Bitcoin Meetup<"))))
  (let [html (body (stub-deps) (mock/query-string (mock/request :get "/connect")
                                                  {:format "online"
                                                   :location "Austin, TX"
                                                   :sort "time"
                                                   :view "map"}))
        unescaped (unescape-html html)]
    (is (str/includes? unescaped "\"eventFormat\": \"online\""))
    (is (str/includes? unescaped "\"locationLabel\": \"Austin, TX\""))
    (is (str/includes? unescaped "\"viewMode\": \"globe\""))
    (is (re-find #"<option selected=\"selected\" value=\"Austin, TX\">Austin, TX</option>" html))
    (is (re-find #"<option selected=\"selected\" value=\"time\">Time</option>" html))
    (is (re-find #"<button[^>]*aria-pressed=\"true\"[^>]*id=\"connect-view-globe\"" html))))

(deftest connect-url-ignores-the-removed-filters
  (let [html (body (stub-deps) (mock/query-string (mock/request :get "/connect")
                                                  {:lat "58.38" :lng "26.72" :label "Tartu"
                                                   :radius "100" :period "this-week" :geo "off"}))]
    (is (str/includes? html ">Ada<"))
    (is (str/includes? html ">Builders<"))
    (is (str/includes? html ">Bitcoin Meetup<"))))

(deftest connect-page-leaves-out-invisible-hits
  (let [deps (stub-deps :search-repo
                        (memory/new-memory-search-repository
                         [(user-hit 1 "Visible Ada")
                          (user-hit 2 "Deleted Ada" :deleted? true)
                          (event-hit 3 "Visible Meetup")
                          (event-hit 4 "Hidden Meetup" :hidden? true)
                          (event-hit 5 "Draft Meetup" :publish-at (jt/plus fixed-now (jt/days 1)))
                          (event-hit 6 "Ended Meetup" :start-time (jt/minus fixed-now (jt/days 2))
                           :end-time (jt/minus fixed-now (jt/days 1)))]))
        html (body deps (mock/request :get "/connect"))]
    (is (str/includes? html "Visible Ada"))
    (is (str/includes? html "Visible Meetup"))
    (doseq [hidden ["Deleted Ada" "Hidden Meetup" "Draft Meetup" "Ended Meetup"]]
      (is (not (str/includes? html hidden)) hidden))))

(deftest connect-page-drops-the-legacy-filters-and-credit
  (let [html (body (stub-deps) (mock/request :get "/connect"))]
    (doseq [gone ["Date range" "Near me" "period" "geo" "radius"]]
      (is (not (str/includes? html gone)) gone))))

(deftest connect-page-ships-the-filters-sorts-and-globe-toggle
  (let [html (body (stub-deps) (mock/request :get "/connect"))]
    (doseq [present ["Event Format" "All Locations" "Sort:" "Relevance"]]
      (is (str/includes? html present) present))
    (is (str/includes? html "aria-label=\"Visualization mode\""))
    (is (str/includes? html ">List<"))
    (is (str/includes? html ">3D Globe<"))
    (let [globe-button (re-find #"<button[^>]*data-globe-option=\"true\"[^>]*>" html)
          sort-wrapper (re-find #"<div[^>]*id=\"connect-sort-wrapper\"[^>]*>" html)]
      (is (some? globe-button))
      (is (str/includes? globe-button "hidden"))
      (is (str/includes? sort-wrapper "data-class:hidden=\"$viewMode === &apos;globe&apos;\"")))
    (is (str/includes? html "id=\"connect-globe-view\""))
    (is (str/includes? html "3D Network Globe"))
    (is (str/includes? html "id=\"connect-globe-rotate-toggle\""))
    (is (str/includes? html "GaltConnectGlobe.setAutoRotate($autoRotate)"))
    (is (str/includes? html "GaltConnectGlobe.syncUrl("))
    (is (str/includes? html "id=\"connect-globe-canvas\""))
    (is (str/includes? html "window.GaltConnectGlobe.init(el)"))
    (is (str/includes? html "window.GaltConnectGlobe.setPoints(el)"))))

(deftest connect-page-adds-the-globe-scripts-to-the-head
  (let [model (atom nil)
        deps (stub-deps :layout (fn
                                  ([m] (reset! model m) (:content m))
                                  ([m _req] (reset! model m) (:content m))))]
    (body deps (mock/request :get "/connect"))
    (let [sources (map second (filter #(= :script (first %)) (:head-tags @model)))]
      (is (= ["/assets/js/galt-globe.js" "/assets/js/galt-globe-cluster.js" "/assets/js/connect-globe.js"]
             (map #(get % :src) sources))))))

(deftest connect-globe-scripts-gate-the-option-on-webgl
  (let [core (slurp "resources/public/js/galt-globe.js")
        page (slurp "resources/public/js/connect-globe.js")]
    (is (str/includes? core "data-globe-option"))
    (is (str/includes? core "hasWebGL"))
    (is (str/includes? core "MutationObserver"))
    (is (str/includes? page "setPoints"))
    (is (str/includes? page "GaltGlobeCluster"))
    (is (str/includes? page "htmlElementsData"))
    (is (str/includes? page "htmlElement"))
    (is (str/includes? page "createElement(\"button\")"))
    (is (str/includes? page "createElementNS"))
    (is (str/includes? page "setAutoRotate"))
    (is (str/includes? page "syncUrl"))
    (is (str/includes? page "sr-only"))))

(deftest connect-globe-receives-every-located-hit-from-every-page
  (let [hits (mapv #(user-hit % (str "Mapped " %)) (range 1 16))
        deps (stub-deps :search-repo (memory/new-memory-search-repository hits))
        html (body deps (mock/request :get "/connect"))
        points (globe-points html)]
    (is (= 10 (count (re-seq #"<h2" html))) "the list still pages")
    (is (= 15 (count points)))
    (is (= (set (map #(str "user-" %) (range 1 16)))
           (set (map :id points))))
    (is (str/includes? html "15 Mapped • 0 Online / Unpinned"))))

(deftest connect-globe-header-counts-located-and-unlocated-hits
  (let [deps (stub-deps :search-repo
                        (memory/new-memory-search-repository
                         [(user-hit 1 "Ada")
                          (user-hit 2 "No Place" :location-label nil
                           :location-latitude nil :location-longitude nil)]))
        html (body deps (mock/request :get "/connect"))]
    (is (str/includes? html "1 Mapped • 1 Online / Unpinned"))
    (is (= ["user-1"] (map :id (globe-points html))))))

(deftest connect-globe-point-carries-the-row-details
  (let [deps (stub-deps :search-repo
                        (memory/new-memory-search-repository
                         [(user-hit 1 "Ada" :image-key "public/ada.png")
                          (group-hit 2 "Builders" :image-key "public/builders.png")
                          (event-hit 3 "Bitcoin Meetup" :image-key "public/meetup.png")]))
        points (globe-points (body deps (mock/request :get "/connect")))
        by-id (into {} (map (juxt :id identity) points))]
    (is (= {:id "user-1" :type "user" :lat 47.3769 :lng 8.5417
            :title "Ada" :location "Zurich, CH" :badge "User" :date "Joined Jan 2024"
            :size "" :href "/users/1"
            :image "https://assets.test/public/ada.png"}
           (get by-id "user-1")))
    (is (= "Group" (get-in by-id ["group-2" :badge])))
    (is (= "3 members" (get-in by-id ["group-2" :size])))
    (is (= "Event • Live" (get-in by-id ["event-3" :badge])))
    (is (= "Dec 14, 2026 • 19:00" (get-in by-id ["event-3" :date])))
    (is (= "4 going" (get-in by-id ["event-3" :size])))
    (is (= "/events/3" (get-in by-id ["event-3" :href])))))

(deftest connect-datastar-refreshes-the-globe-points
  (let [deps (stub-deps
              :search-repo
              (memory/new-memory-search-repository
               [(user-hit 1 "Ada")
                (event-hit 2 "Remote Clinic" :format "online"
                           :location-label "Zurich, CH")
                (event-hit 3 "Bitcoin Meetup")]))]
    (with-redefs [sse/with-sse capture-sse]
      (let [resp (call deps (datastar-req {:eventFormat "online"}))
            points (globe-points (patch resp "#connect-globe-data"))]
        (is (= #{"user-1" "event-2"} (set (map :id points))))
        (is (= "2 Mapped • 0 Online / Unpinned"
               (patch resp "#connect-globe-count")))))))

(deftest connect-datastar-globe-follows-the-filters
  (let [deps (stub-deps
              :search-repo
              (memory/new-memory-search-repository
               [(user-hit 1 "Ada" :location-label "Zurich, CH")
                (group-hit 2 "Builders" :location-label "Austin, TX")
                (event-hit 3 "Zurich Live" :location-label "Zurich, CH")
                (event-hit 4 "Zurich Online" :format "online"
                           :location-label "Zurich, CH")]))]
    (with-redefs [sse/with-sse capture-sse]
      (let [resp (call deps (datastar-req {:locationLabel "Zurich, CH"
                                           :eventFormat "online"}))
            points (globe-points (patch resp "#connect-globe-data"))]
        (is (= #{"user-1" "event-4"} (set (map :id points))))
        (is (= "2 Mapped • 0 Online / Unpinned"
               (patch resp "#connect-globe-count"))))
      (let [resp (call deps (datastar-req {:user false :group false :event true}))
            points (globe-points (patch resp "#connect-globe-data"))]
        (is (= #{"event-3" "event-4"} (set (map :id points))))
        (is (= "2 Mapped • 0 Online / Unpinned"
               (patch resp "#connect-globe-count"))))
      (let [resp (call deps (datastar-req {:query "Builders"}))
            points (globe-points (patch resp "#connect-globe-data"))]
        (is (= ["group-2"] (map :id points)))))))

(deftest connect-page-has-event-format-segments
  (let [html (body (stub-deps) (mock/request :get "/connect"))]
    (is (str/includes? html "aria-label=\"Event format\""))
    (is (str/includes? html "$eventFormat = &apos;all&apos;"))
    (is (str/includes? html "$eventFormat = &apos;live&apos;"))
    (is (str/includes? html "$eventFormat = &apos;online&apos;"))
    (is (str/includes? html "$offset = 0; @get(&apos;/connect?patch-mode=inner&apos;)"))))

(deftest connect-page-has-the-four-sorts-with-relevance-default
  (let [html (body (stub-deps) (mock/request :get "/connect"))]
    (is (str/includes? html "id=\"connect-sort\""))
    (is (str/includes? html "aria-label=\"Sort results\""))
    (is (str/includes? html ">Sort:<"))
    (doseq [label ["Relevance" "Time" "Location" "Popularity"]]
      (is (str/includes? html (str ">" label "<")) label))
    (is (re-find #"<option selected=\"selected\" value=\"relevance\">Relevance</option>"
                 html))))

(deftest connect-page-fills-the-location-select-with-the-listable-labels
  (let [deps (stub-deps
              :search-repo
              (memory/new-memory-search-repository
               [(user-hit 1 "Ada" :location-label "Zurich, CH")
                (group-hit 2 "Builders" :location-label "Austin, TX")
                (event-hit 3 "Austin Event" :location-label "Austin, TX")
                (user-hit 4 "Gone" :deleted? true :location-label "Berlin, DE")
                (event-hit 5 "Hidden" :hidden? true :location-label "Tokyo, JP")
                (event-hit 6 "Draft" :publish-at (jt/plus fixed-now (jt/days 1))
                           :location-label "Paris, FR")
                (event-hit 7 "Remote" :format "online" :location-label "Online")
                (event-hit 8 "Remote Bern" :format "online"
                           :location-label "Bern, CH")]))
        html (body deps (mock/request :get "/connect"))]
    (is (str/includes? html "id=\"connect-location\""))
    (is (str/includes? html "<option value=\"\">All Locations</option>"))
    (is (str/includes? html "<option value=\"Austin, TX\">Austin, TX</option>"))
    (is (str/includes? html "<option value=\"Bern, CH\">Bern, CH</option>"))
    (is (str/includes? html "<option value=\"Zurich, CH\">Zurich, CH</option>"))
    (is (< (str/index-of html "<option value=\"Austin, TX\"")
           (str/index-of html "<option value=\"Bern, CH\"")))
    (is (< (str/index-of html "<option value=\"Bern, CH\"")
           (str/index-of html "<option value=\"Zurich, CH\"")))
    (doseq [gone ["Berlin, DE" "Tokyo, JP" "Paris, FR" "value=\"Online\""]]
      (is (not (str/includes? html gone)) gone))))

(deftest connect-datastar-does-not-refill-the-location-select
  (with-redefs [sse/with-sse capture-sse]
    (let [resp (call (stub-deps) (datastar-req {:locationLabel "Zurich, CH"}))]
      (is (not-any? #(str/includes? (:html %) "connect-location")
                    (sent-html resp))))))

(deftest connect-datastar-filters-events-by-format
  (with-redefs [sse/with-sse capture-sse]
    (let [resp (call (stub-deps) (datastar-req {:eventFormat "online"}))
          hits-html (patch resp "#connect-hits")]
      (is (str/includes? hits-html "Remote Clinic"))
      (is (not (str/includes? hits-html "Bitcoin Meetup")))
      (is (str/includes? hits-html "Ada"))
      (is (str/includes? hits-html "Builders")))))

(deftest connect-datastar-filters-by-location-label
  (with-redefs [sse/with-sse capture-sse]
    (let [resp (call (stub-deps) (datastar-req {:locationLabel "Zurich, CH"}))
          hits-html (patch resp "#connect-hits")]
      (is (str/includes? hits-html "Ada"))
      (is (not (str/includes? hits-html "Builders")))
      (is (not (str/includes? hits-html "Bitcoin Meetup"))))))

(deftest connect-datastar-combines-the-filters
  (let [deps (stub-deps
              :search-repo
              (memory/new-memory-search-repository
               [(user-hit 1 "Ada" :location-label "Zurich, CH")
                (event-hit 2 "Zurich Live" :location-label "Zurich, CH")
                (event-hit 3 "Zurich Online" :format "online"
                           :location-label "Zurich, CH")
                (event-hit 4 "Austin Online" :format "online"
                           :location-label "Austin, TX")]))]
    (with-redefs [sse/with-sse capture-sse]
      (let [resp (call deps (datastar-req {:query "online"
                                           :eventFormat "online"
                                           :locationLabel "Zurich, CH"}))
            hits-html (patch resp "#connect-hits")]
        (is (str/includes? hits-html "Zurich Online"))
        (is (not (str/includes? hits-html "Zurich Live")))
        (is (not (str/includes? hits-html "Austin Online")))
        (is (not (str/includes? hits-html "Ada")))))))

(deftest connect-datastar-counts-follow-the-filters
  (with-redefs [sse/with-sse capture-sse]
    (let [resp (call (stub-deps) (datastar-req {:eventFormat "online"}))]
      (is (= "3 Hits" (patch resp "#connect-count")))
      (is (= "1" (patch resp "#connect-count-user")))
      (is (= "1" (patch resp "#connect-count-group")))
      (is (= "1" (patch resp "#connect-count-event"))))
    (let [resp (call (stub-deps) (datastar-req {:locationLabel "Zurich, CH"
                                                :eventFormat "online"}))]
      (is (= "1 Hit" (patch resp "#connect-count")))
      (is (= "1" (patch resp "#connect-count-user")))
      (is (= "0" (patch resp "#connect-count-group")))
      (is (= "0" (patch resp "#connect-count-event"))))))

(deftest connect-datastar-sorts-by-relevance
  (let [hits [(user-hit 1 "Ada" :description "Bitcoin talk" :activity-at 9)
              (group-hit 2 "Weekly Notes" :description "Bitcoin news" :activity-at 5)
              (event-hit 3 "Bitcoin Meetup" :activity-at 1)]
        deps (stub-deps :search-repo (memory/new-memory-search-repository hits))]
    (with-redefs [sse/with-sse capture-sse]
      (let [html (patch (call deps (datastar-req {:query "bitcoin"})) "#connect-hits")]
        (is (apply < (map #(str/index-of html %)
                          ["Bitcoin Meetup" "Ada" "Weekly Notes"]))
            "a title match first, then body matches by activity"))
      (let [html (patch (call deps (datastar-req {})) "#connect-hits")]
        (is (apply < (map #(str/index-of html %)
                          ["Ada" "Weekly Notes" "Bitcoin Meetup"]))
            "without a search text it is most recent activity")))))

(deftest connect-datastar-applies-each-sort
  (let [hits [(user-hit 1 "Old User" :created-at (jt/local-date-time 2024 1 1 0 0)
                        :activity-at 9 :location-label "Zurich, CH")
              (group-hit 2 "New Group" :created-at (jt/local-date-time 2025 1 1 0 0)
                         :activity-at 8 :location-label "Austin, TX" :members 3)
              (event-hit 3 "Later Event" :start-time (jt/local-date-time 2026 12 20 19 0)
                         :activity-at 1 :location-label "Zurich, CH" :going 4)
              (event-hit 4 "Sooner Event" :start-time (jt/local-date-time 2026 12 10 19 0)
                         :activity-at 2 :location-label "Austin, TX" :going 9)]
        deps (stub-deps :search-repo (memory/new-memory-search-repository hits))
        assert-order (fn [signals expected]
                       (with-redefs [sse/with-sse capture-sse]
                         (let [html (patch (call deps (datastar-req signals))
                                           "#connect-hits")]
                           (is (apply < (map #(str/index-of html %) expected))
                               (str "wrong order for " signals)))))]
    (assert-order {:sort "time"}
                  ["Sooner Event" "Later Event" "New Group" "Old User"])
    (assert-order {:sort "location"}
                  ["New Group" "Sooner Event" "Later Event" "Old User"])
    (assert-order {:sort "popularity"}
                  ["Sooner Event" "Later Event" "New Group" "Old User"]))
  (with-redefs [sse/with-sse capture-sse]
    (let [html (patch (call (stub-deps) (datastar-req {:sort "relevance"
                                                       :query "meetup"}))
                      "#connect-hits")]
      (is (str/includes? html "Bitcoin Meetup")))))

(deftest connect-datastar-counts-ignore-the-type-selection-with-filters
  (with-redefs [sse/with-sse capture-sse]
    (let [resp (call (stub-deps) (datastar-req {:eventFormat "online"
                                                :user false
                                                :group false
                                                :event true}))]
      (is (= "1 Hit" (patch resp "#connect-count")))
      (is (= "1" (patch resp "#connect-count-user")))
      (is (= "1" (patch resp "#connect-count-group")))
      (is (= "1" (patch resp "#connect-count-event"))))))

(deftest connect-page-has-infinite-scroll-that-appends
  (let [html (body (stub-deps) (mock/request :get "/connect"))]
    (is (str/includes? html "data-on-intersect"))
    (is (str/includes? html "patch-mode=append"))))

(deftest connect-search-is-debounced-and-refetches
  (let [html (body (stub-deps) (mock/request :get "/connect"))]
    (is (str/includes? html "data-on:input__debounce.300ms"))
    (is (str/includes? html "patch-mode=inner"))
    (is (str/includes? html "$offset = 0"))))

(deftest connect-checkboxes-refetch-on-change
  (let [html (body (stub-deps) (mock/request :get "/connect"))]
    (is (str/includes? html "data-bind=\"user\""))
    (is (str/includes? html "data-bind=\"group\""))
    (is (str/includes? html "data-bind=\"event\""))
    (is (str/includes? html "data-on:change"))
    (is (not (str/includes? html "data-bind=\"post\"")))))

(deftest connect-phone-segments-switch-the-type-signals
  (let [html (body (stub-deps) (mock/request :get "/connect"))]
    (is (str/includes? html "aria-label=\"Entity type filter\""))
    (is (str/includes? html "$user = true; $group = true; $event = true"))
    (is (str/includes? html "$user = true; $group = false; $event = false"))
    (is (str/includes? html "$user = false; $group = true; $event = false"))
    (is (str/includes? html "$user = false; $group = false; $event = true"))))

(deftest connect-datastar-filters-by-types-signal
  (with-redefs [sse/with-sse capture-sse]
    (let [resp (call (stub-deps) (datastar-req {:user false :group false :event true}))
          hits-html (patch resp "#connect-hits")]
      (is (str/includes? hits-html "Bitcoin Meetup"))
      (is (str/includes? hits-html "Remote Clinic"))
      (is (not (str/includes? hits-html "Ada")))
      (is (not (str/includes? hits-html "Builders"))))))

(deftest connect-datastar-no-types-selected-shows-all
  (with-redefs [sse/with-sse capture-sse]
    (let [resp (call (stub-deps) (datastar-req {:user false :group false :event false}))
          hits-html (patch resp "#connect-hits")]
      (is (str/includes? hits-html "Ada"))
      (is (str/includes? hits-html "Builders"))
      (is (str/includes? hits-html "Bitcoin Meetup")))))

(deftest connect-datastar-type-counts-ignore-the-type-selection
  (with-redefs [sse/with-sse capture-sse]
    (let [resp (call (stub-deps) (datastar-req {:user false :group false :event true}))]
      (is (= "2 Hits" (patch resp "#connect-count")))
      (is (= "1" (patch resp "#connect-count-user")))
      (is (= "1" (patch resp "#connect-count-group")))
      (is (= "2" (patch resp "#connect-count-event"))))))

(deftest connect-datastar-inner-replaces-the-rows
  (with-redefs [sse/with-sse capture-sse]
    (let [resp (call (stub-deps) (datastar-req {:offset 20 :limit 10} "inner"))
          hits-html (patch resp "#connect-hits")]
      (is (str/includes? hits-html "Ada"))
      (is (str/includes? hits-html "Bitcoin Meetup"))
      (is (= 10 (:offset (sent-signals resp)))))))

(deftest connect-datastar-append-continues-after-the-current-offset
  (let [hits (mapv #(user-hit % (str "User " %)) (range 1 16))
        deps (stub-deps :search-repo (memory/new-memory-search-repository hits))]
    (with-redefs [sse/with-sse capture-sse]
      (let [resp (call deps (datastar-req {:offset 10 :limit 10} "append"))
            hits-html (patch resp "#connect-hits")]
        (is (str/includes? hits-html "User 5"))
        (is (str/includes? hits-html "User 1"))
        (is (not (str/includes? hits-html "User 15")))
        (is (not (str/includes? hits-html "User 10")))
        (is (= 20 (:offset (sent-signals resp))))))))

(deftest connect-datastar-inner-resets-the-offset
  (let [hits (mapv #(user-hit % (str "User " %)) (range 1 16))
        deps (stub-deps :search-repo (memory/new-memory-search-repository hits))]
    (with-redefs [sse/with-sse capture-sse]
      (let [resp (call deps (datastar-req {:offset 20 :limit 10} "inner"))
            hits-html (patch resp "#connect-hits")]
        (is (str/includes? hits-html "User 15"))
        (is (str/includes? hits-html "User 6"))
        (is (not (str/includes? hits-html "User 5")))
        (is (= 10 (:offset (sent-signals resp))))))))

(deftest connect-datastar-empty-results-replace-the-rows
  (with-redefs [sse/with-sse capture-sse]
    (let [resp (call (stub-deps :search-repo (memory/new-memory-search-repository []))
                     (datastar-req {} "inner"))]
      (is (str/includes? (patch resp "#connect-hits") "No matches"))
      (is (= "0 Hits" (patch resp "#connect-count"))))))

(deftest connect-datastar-filters-by-query
  (with-redefs [sse/with-sse capture-sse]
    (let [resp (call (stub-deps) (datastar-req {:query "Ada"}))
          hits-html (patch resp "#connect-hits")]
      (is (str/includes? hits-html "Ada"))
      (is (not (str/includes? hits-html "Builders"))))))
(ns galt.groups.external.routes-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.auth.support :as support]
   [galt.core.infrastructure.web.helpers :as web-helpers]
   [galt.core.infrastructure.web.routes :as core-routes]
   [galt.events.domain.event-repository :as er]
   [galt.groups.domain.group-repository :as gr]
   [galt.groups.domain.use-cases.show-group :as show-group]
   [galt.groups.external.routes :as routes]
   [galt.locations.domain.location-repository :as lr]
   [galt.users.domain.user-repository :as ur]
   [java-time.api :as jt]
   [ring.middleware.session.memory :as memory]
   [ring.middleware.session.store :as session-store]
   [ring.mock.request :as mock]))

(def ^:private fixed-now
  (jt/local-date-time 2026 12 10 12 0))

(def ^:private group-id
  #uuid "01900000-0000-7000-8000-000000000201")

(def ^:private founder-id
  #uuid "01900000-0000-7000-8000-000000000301")

(def ^:private admin-id
  #uuid "01900000-0000-7000-8000-000000000302")

(def ^:private member-id
  #uuid "01900000-0000-7000-8000-000000000303")

(def ^:private non-member-id
  #uuid "01900000-0000-7000-8000-000000000304")

(def ^:private upcoming-event-id
  #uuid "01900000-0000-7000-8000-000000000401")

(def ^:private past-event-id
  #uuid "01900000-0000-7000-8000-000000000402")

(def ^:private hidden-event-id
  #uuid "01900000-0000-7000-8000-000000000403")

(def ^:private scheduled-event-id
  #uuid "01900000-0000-7000-8000-000000000404")

(def ^:private location-id 5)

(def ^:private location
  {:id location-id
   :name "Austin"
   :country-code "US"
   :latitude 30.2672
   :longitude -97.7431})

(def ^:private country
  {:code "US" :name "United States"})

(defn- seed-user!
  [stores id name handle]
  (ur/add-user (:users stores) {:id id :name name :handle handle :admin false})
  id)

(defn- member
  [user-id name handle role avatar]
  {:id user-id :name name :handle handle :role role :avatar avatar})

(defn- group
  [overrides]
  (merge {:id group-id
          :name "Austin Bitcoin & Liberty Circle"
          :description "A sovereign **local chapter** for sound money."
          :avatar nil
          :location-id location-id}
         overrides))

(defn- members
  []
  (into [(member founder-id "Ada Lovelace" "AdaLovelace" :founder nil)
         (member admin-id "Grace Hopper" "GraceHopper" :admin "users/grace.png")
         (member member-id "Alan Turing" "AlanTuring" :member nil)]
        (for [n (range 4 9)]
          (member (java.util.UUID/randomUUID)
                  (str "Member " n)
                  (str "Member" n)
                  :member
                  nil))))

(defn- event
  [id attrs]
  (merge {:id id
          :group-id group-id
          :name "Group event"
          :type "live"
          :hidden false
          :publish-at nil
          :location-id nil}
         attrs))

(defn- events
  []
  [(event upcoming-event-id {:name "Menger & Subjective Value Salon"
                             :start-time (jt/local-date-time 2026 12 18 19 0)
                             :location-id location-id})
   (event past-event-id {:name "Austrian Monetary Theory Roundtable"
                         :start-time (jt/local-date-time 2026 11 14 18 0)
                         :end-time (jt/local-date-time 2026 11 14 20 0)
                         :location-id nil})
   (event hidden-event-id {:name "Hidden planning session"
                           :author-id non-member-id
                           :hidden true
                           :start-time (jt/local-date-time 2026 12 20 18 0)})
   (event scheduled-event-id {:name "Scheduled announcement"
                              :author-id non-member-id
                              :publish-at (jt/local-date-time 2026 12 15 12 0)
                              :start-time (jt/local-date-time 2026 12 21 18 0)})])

(defn- group-repo
  [{:keys [group members]}]
  (reify gr/GroupRepository
    (find-group-by-id [_ id]
      (when (= id (:id group)) group))
    (find-membership-by-user [_ gid user-id]
      (when (= gid (:id group))
        (some #(when (= user-id (:id %)) %) members)))
    (list-members [_ gid]
      (when (= gid (:id group)) members))))

(defn- event-repo
  [events]
  (reify er/EventRepository
    (list-events [_ {:keys [group-id]}]
      (filterv #(= group-id (:group-id %)) events))))

(defn- location-repo
  [location]
  (reify lr/LocationRepository
    (find-location-by-id [_ id]
      (when (and location (= id (:id location))) location))
    (locations-by-id [_ ids]
      (if (and location (some #{location-id} (if (coll? ids) ids [ids])))
        [location]
        []))
    (find-country-by-code [_ code]
      (when (and location (= code (:country-code location))) country))))

(defn- link-for-route
  [route & [params]]
  (case route
    :groups/by-id (str "/groups/" (:id params))
    :groups/edit-group (str "/groups/" (:id params) "/edit")
    :events/by-id (str "/events/" (:id params))
    :users/by-id (str "/users/" (:id params))
    :connect "/connect"
    "/fallback"))

(defn- deps
  [stores {:keys [group members location events]}]
  (let [user-repo (:users stores)
        groups (group-repo {:group group :members members})
        event-list (event-repo events)
        locations (location-repo location)
        find-group-by-id (fn [id] (when (= id (:id group)) group))]
    {:user-repo user-repo
     :asset-url (fn [key] (when (seq key) (str "/files/" key)))
     :asset-key identity
     :render web-helpers/render-html
     :with-layout web-helpers/with-layout
     :with-new-layout web-helpers/with-new-layout
     :link-for-route link-for-route
     :group-repo groups
     :event-repo event-list
     :location-repo locations
     :clock (constantly fixed-now)
     :show-group-use-case
     (partial show-group/show-group-use-case
              {:find-group-by-id find-group-by-id
               :find-location-by-id (partial lr/find-location-by-id locations)
               :find-country-by-code (partial lr/find-country-by-code locations)
               :find-membership-by-user (partial gr/find-membership-by-user groups)
               :list-members (partial gr/list-members groups)
               :list-events (partial er/list-events event-list)
               :locations-by-id (partial lr/locations-by-id locations)})}))

(defn- handler
  [deps session-user-id]
  (let [store (memory/memory-store)]
    (when session-user-id
      (session-store/write-session store "test-session" {:user-id session-user-id}))
    (core-routes/handler store
                         (routes/router deps)
                         {:find-user-by-id (partial ur/find-user-by-id (:user-repo deps))})))

(defn- call
  [deps session-user-id request]
  ((handler deps session-user-id)
   (cond-> request
     session-user-id (assoc-in [:cookies "ring-session"] {:value "test-session"}))))

(defn- get-group
  [deps session-user-id]
  (call deps session-user-id (mock/request :get (str "/groups/" group-id))))

(defn- tailwind-page?
  [body]
  (and (str/includes? body "/assets/css/tailwind.css")
       (not (str/includes? body "bulma.min.css"))))

(defn- fixture
  [& {:keys [group-overrides]}]
  (let [stores (support/stores)]
    (doseq [[id name handle] [[founder-id "Ada Lovelace" "AdaLovelace"]
                              [admin-id "Grace Hopper" "GraceHopper"]
                              [member-id "Alan Turing" "AlanTuring"]
                              [non-member-id "Kurt Godel" "KurtGodel"]]]
      (seed-user! stores id name handle))
    {:stores stores
     :group (group group-overrides)
     :members (members)
     :location location
     :events (events)}))

(defn- page-deps
  [fixture]
  (deps (:stores fixture)
        {:group (:group fixture)
         :members (:members fixture)
         :location (:location fixture)
         :events (:events fixture)}))

(deftest a-public-group-page-renders-in-the-new-tailwind-layout
  (let [fixture (fixture)
        response (get-group (page-deps fixture) nil)
        body (:body response)]
    (is (= 200 (:status response)))
    (is (tailwind-page? body))
    (testing "identity banner"
      (is (str/includes? body "Austin Bitcoin &amp; Liberty Circle"))
      (is (str/includes? body "/assets/images/avatar-128x128.png"))
      (is (str/includes? body "8 members"))
      (is (str/includes? body "Austin • United States"))
      (is (not (str/includes? body "data-role=\"founder\""))))
    (testing "about and location map"
      (is (str/includes? body "About this group"))
      (is (str/includes? body "<strong>local chapter</strong>"))
      (is (str/includes? body "group-view-map"))
      (is (str/includes? body "30.2672, -97.7431"))
      (is (str/includes? body "leaflet@1.9.4"))
      (is (str/includes? body "/assets/js/location-map.js")))
    (testing "group events"
      (is (str/includes? body "Group Events"))
      (is (str/includes? body "All (2)"))
      (is (str/includes? body "Upcoming (1)"))
      (is (str/includes? body "Past (1)"))
      (is (str/includes? body "$eventFilter = &apos;upcoming&apos;"))
      (is (str/includes? body "data-show=\"$eventFilter ==="))
      (is (str/includes? body "Menger &amp; Subjective Value Salon"))
      (is (str/includes? body "Austrian Monetary Theory Roundtable"))
      (is (str/includes? body (str "/events/" upcoming-event-id)))
      (is (not (str/includes? body "Hidden planning session")))
      (is (not (str/includes? body "Scheduled announcement"))))
    (testing "members"
      (is (str/includes? body "Grace Hopper"))
      (is (str/includes? body "@GraceHopper"))
      (is (str/includes? body "Member 8"))
      (is (str/includes? body "Founder"))
      (is (str/includes? body "Admin"))
      (is (str/includes? body "Member"))
      (is (str/includes? body "data-bind:members-filter"))
      (is (str/includes? body "Filter members by name or handle"))
      (is (str/includes? body "data-member-search=\"grace hopper @gracehopper\""))
      (is (str/includes? body "/assets/images/default-user-avatar.png")))
    (testing "legacy posts are gone"
      (is (not (str/includes? body "Recent activity")))
      (is (not (str/includes? body "New post"))))))

(deftest a-group-description-is-rendered-as-safe-markdown
  (let [fixture (fixture :group-overrides
                         {:description "**Bold** <script>alert('xss')</script> [bad](javascript:alert(1))"})
        body (:body (get-group (page-deps fixture) nil))]
    (is (str/includes? body "<strong>Bold</strong>"))
    (is (str/includes? body "&lt;script"))
    (is (not (str/includes? body "<script>alert")))
    (is (not (str/includes? body "href='javascript:")))))

(deftest a-group-without-a-location-renders-without-a-map
  (let [fixture (fixture :group-overrides {:location-id nil})
        body (:body (get-group (page-deps fixture) nil))]
    (is (not (str/includes? body "group-view-map")))
    (is (not (str/includes? body "leaflet@1.9.4")))
    (is (not (str/includes? body "Austin • United States")))))

(deftest a-founder-sees-the-founder-badge-and-the-edit-link
  (let [fixture (fixture)
        body (:body (get-group (page-deps fixture) founder-id))]
    (is (str/includes? body "data-role=\"founder\""))
    (is (str/includes? body ">Founder</span>"))
    (is (str/includes? body "Edit Group"))
    (is (str/includes? body (str "/groups/" group-id "/edit")))))

(deftest an-admin-sees-the-member-badge-and-the-edit-link
  (let [fixture (fixture)
        body (:body (get-group (page-deps fixture) admin-id))]
    (is (str/includes? body "data-role=\"admin\""))
    (is (str/includes? body "Already a member"))
    (is (str/includes? body "Edit Group"))))

(deftest a-member-sees-the-member-badge-but-no-edit-link
  (let [fixture (fixture)
        body (:body (get-group (page-deps fixture) member-id))]
    (is (str/includes? body "data-role=\"member\""))
    (is (str/includes? body "Already a member"))
    (is (not (str/includes? body "Edit Group")))))

(deftest a-non-member-sees-no-role-badge-and-no-edit-link
  (let [fixture (fixture)
        body (:body (get-group (page-deps fixture) non-member-id))]
    (is (not (str/includes? body "group-viewer-role")))
    (is (not (str/includes? body "Already a member")))
    (is (not (str/includes? body "Edit Group")))))

(deftest a-missing-group-is-not-found
  (let [fixture (fixture)
        response (call (page-deps fixture) nil
                       (mock/request :get
                                     (str "/groups/" #uuid "01900000-0000-7000-8000-000000000999")))]
    (is (= 404 (:status response)))
    (is (str/includes? (:body response) "Group not found"))))

(deftest a-malformed-group-id-is-not-found
  (let [fixture (fixture)
        response (call (page-deps fixture) nil (mock/request :get "/groups/not-a-uuid"))]
    (is (= 404 (:status response)))
    (is (str/includes? (:body response) "Group not found"))))

(deftest a-hidden-group-event-is-visible-to-its-creator
  (let [fixture (fixture)
        hidden (event hidden-event-id {:name "Hidden planning session"
                                       :author-id member-id
                                       :hidden true
                                       :start-time (jt/local-date-time 2026 12 20 18 0)})
        page-deps (deps (:stores fixture)
                        {:group (:group fixture)
                         :members (:members fixture)
                         :location (:location fixture)
                         :events [hidden]})
        body (:body (get-group page-deps member-id))]
    (is (str/includes? body "Hidden planning session"))
    (is (str/includes? body "All (1)"))))

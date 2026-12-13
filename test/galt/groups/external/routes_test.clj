(ns galt.groups.external.routes-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.auth.support :as support]
   [galt.core.infrastructure.web.helpers :as web-helpers]
   [galt.core.infrastructure.web.routes :as core-routes]
   [galt.events.domain.event-repository :as er]
   [galt.groups.domain.group-invitation-repository :as gir]
   [galt.groups.domain.group-join-request-repository :as jrr]
   [galt.groups.domain.group-repository :as gr]
   [galt.groups.domain.use-cases.membership :as membership]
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

(def ^:private other-user-id
  #uuid "01900000-0000-7000-8000-000000000305")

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

(defn- default-members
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
  [{:keys [group members]} user-repo]
  (reify gr/GroupRepository
    (find-group-by-id [_ id]
      (when (= id (:id group)) group))
    (find-membership-by-user [_ gid user-id]
      (when (= gid (:id group))
        (some #(when (= user-id (:id %)) %) @members)))
    (list-members [_ gid]
      (when (= gid (:id group)) @members))
    (add-user-to-group [_ gid user-id role]
      (let [user (ur/find-user-by-id user-repo user-id)]
        (swap! members
               (fn [rows]
                 (if (some #(= user-id (:id %)) rows)
                   rows
                   (conj rows (member user-id (:name user) (:handle user)
                                      role (:avatar user))))))))
    (remove-user-from-group [_ gid user-id]
      (swap! members
             (fn [rows]
               (vec (remove #(= user-id (:id %)) rows)))))))

(defn- invitation-repo
  [{:keys [invitations]} user-repo]
  (reify gir/GroupInvitationRepository
    (add-invitation [_ gid user-id inviter-id]
      (let [invitation {:group-id gid :user-id user-id :inviter-id inviter-id}]
        (swap! invitations #(if (contains? % [gid user-id])
                              %
                              (assoc % [gid user-id] invitation)))
        (get @invitations [gid user-id])))
    (find-invitation [_ gid user-id]
      (get @invitations [gid user-id]))
    (delete-invitation [_ gid user-id]
      (swap! invitations dissoc [gid user-id]))
    (list-invitations [_ gid]
      (->> @invitations
           (keep (fn [[[invitation-gid user-id] _]]
                   (when (= gid invitation-gid)
                     (let [user (ur/find-user-by-id user-repo user-id)]
                       {:id user-id
                        :name (:name user)
                        :handle (:handle user)
                        :avatar (:avatar user)}))))
           vec))))

(defn- search-users-for-invitation
  [stores members]
  (fn [_gid query]
    (let [term (str/lower-case (str/replace-first (str/trim (or query "")) #"^@" ""))
          member-ids (into #{} (map :id) @members)]
      (->> (vals @(:rows (:users stores)))
           (remove #(contains? member-ids (:id %)))
           (filter (fn [user]
                     (or (str/includes? (str/lower-case (or (:name user) "")) term)
                         (str/includes? (str/lower-case (or (:handle user) "")) term))))
           (take 10)
           vec))))

(defn- join-request-repo
  [{:keys [join-requests]} user-repo]
  (reify jrr/GroupJoinRequestRepository
    (add-join-request [_ gid user-id]
      (let [request {:group-id gid :user-id user-id}]
        (swap! join-requests #(if (contains? % [gid user-id])
                                %
                                (assoc % [gid user-id] request)))
        (get @join-requests [gid user-id])))
    (find-join-request [_ gid user-id]
      (get @join-requests [gid user-id]))
    (delete-join-request [_ gid user-id]
      (swap! join-requests dissoc [gid user-id]))
    (list-join-requests [_ gid]
      (->> @join-requests
           (keep (fn [[[request-gid user-id] _]]
                   (when (= gid request-gid)
                     (let [user (ur/find-user-by-id user-repo user-id)]
                       {:id user-id
                        :name (:name user)
                        :handle (:handle user)
                        :avatar (:avatar user)}))))
           vec))))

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
    :groups/join-request (str "/groups/" (:id params) "/join-request")
    :groups/leave (str "/groups/" (:id params) "/leave")
    :groups/approve-join-request (str "/groups/" (:id params)
                                       "/join-requests/" (:user-id params) "/approve")
    :groups/decline-join-request (str "/groups/" (:id params)
                                       "/join-requests/" (:user-id params) "/decline")
    :groups/remove-member (str "/groups/" (:id params)
                                "/members/" (:user-id params) "/remove")
    :groups/invite-user (str "/groups/" (:id params) "/invitations")
    :groups/accept-invitation (str "/groups/" (:id params) "/invitation/accept")
    :groups/decline-invitation (str "/groups/" (:id params) "/invitation/decline")
    :events/by-id (str "/events/" (:id params))
    :users/by-id (str "/users/" (:id params))
    :connect "/connect"
    "/fallback"))

(defn- deps
  [stores {:keys [group members join-requests invitations location events]}]
  (let [user-repo (:users stores)
        groups (group-repo {:group group :members members} user-repo)
        requests (join-request-repo {:join-requests join-requests} user-repo)
        invitations-repo (invitation-repo {:invitations invitations} user-repo)
        event-list (event-repo events)
        locations (location-repo location)
        find-group-by-id (fn [id] (when (= id (:id group)) group))
        find-membership-by-user (partial gr/find-membership-by-user groups)
        find-join-request (partial jrr/find-join-request requests)
        add-join-request (partial jrr/add-join-request requests)
        delete-join-request (partial jrr/delete-join-request requests)
        find-invitation (partial gir/find-invitation invitations-repo)
        add-invitation (partial gir/add-invitation invitations-repo)
        delete-invitation (partial gir/delete-invitation invitations-repo)
        add-user-to-group (partial gr/add-user-to-group groups)
        remove-user-from-group (partial gr/remove-user-from-group groups)
        membership-deps {:find-group-by-id find-group-by-id
                         :find-membership-by-user find-membership-by-user
                         :find-user-by-id (partial ur/find-user-by-id user-repo)
                         :find-join-request find-join-request
                         :add-join-request add-join-request
                         :delete-join-request delete-join-request
                         :find-invitation find-invitation
                         :add-invitation add-invitation
                         :delete-invitation delete-invitation
                         :add-user-to-group add-user-to-group
                         :remove-user-from-group remove-user-from-group}]
    {:user-repo user-repo
     :asset-url (fn [key] (when (seq key) (str "/files/" key)))
     :asset-key identity
     :render web-helpers/render-html
     :with-layout web-helpers/with-layout
     :with-new-layout web-helpers/with-new-layout
     :link-for-route link-for-route
     :group-repo groups
     :group-join-request-repo requests
     :group-invitation-repo invitations-repo
     :event-repo event-list
     :location-repo locations
     :clock (constantly fixed-now)
     :request-join-use-case (partial membership/request-to-join-use-case
                                       membership-deps)
     :approve-join-request-use-case (partial membership/approve-join-request-use-case
                                            membership-deps)
     :decline-join-request-use-case (partial membership/decline-join-request-use-case
                                            membership-deps)
     :leave-group-use-case (partial membership/leave-group-use-case
                                     membership-deps)
     :remove-member-use-case (partial membership/remove-member-use-case
                                       membership-deps)
     :invite-user-use-case (partial membership/invite-user-use-case
                                     membership-deps)
     :accept-invitation-use-case (partial membership/accept-invitation-use-case
                                          membership-deps)
     :decline-invitation-use-case (partial membership/decline-invitation-use-case
                                           membership-deps)
     :show-group-use-case
     (partial show-group/show-group-use-case
              {:find-group-by-id find-group-by-id
               :find-location-by-id (partial lr/find-location-by-id locations)
               :find-country-by-code (partial lr/find-country-by-code locations)
               :find-membership-by-user find-membership-by-user
               :list-members (partial gr/list-members groups)
               :list-events (partial er/list-events event-list)
               :locations-by-id (partial lr/locations-by-id locations)
               :find-join-request find-join-request
               :list-join-requests (partial jrr/list-join-requests requests)
               :find-invitation find-invitation
               :list-invitations (partial gir/list-invitations invitations-repo)
               :search-users-for-invitation
               (search-users-for-invitation stores members)})}))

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
  [& {:keys [group-overrides members]}]
  (let [stores (support/stores)]
    (doseq [[id name handle] [[founder-id "Ada Lovelace" "AdaLovelace"]
                              [admin-id "Grace Hopper" "GraceHopper"]
                              [member-id "Alan Turing" "AlanTuring"]
                              [non-member-id "Kurt Godel" "KurtGodel"]
                              [other-user-id "Ludwig Wittgenstein" "LudwigWittgenstein"]]]
      (seed-user! stores id name handle))
    {:stores stores
     :group (group group-overrides)
     :members (atom (or members (default-members)))
     :join-requests (atom {})
     :invitations (atom {})
     :location location
     :events (events)}))

(defn- page-deps
  [fixture]
  (deps (:stores fixture)
        {:group (:group fixture)
         :members (:members fixture)
         :join-requests (:join-requests fixture)
         :invitations (:invitations fixture)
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
      (is (str/includes? body "/assets/images/default-group-avatar.png"))
      (is (str/includes? body "8 members"))
      (is (str/includes? body "Austin • United States"))
      (is (not (str/includes? body "data-role=\"founder\""))))
    (testing "about and location map"
      (is (str/includes? body "About this group"))
      (is (str/includes? body "<strong>local chapter</strong>"))
      (is (str/includes? body "group-view-map"))
      (is (str/includes? body "30.2672, -97.7431"))
      (is (str/includes? body "leaflet@2.0.0-beta.6"))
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
    (is (not (str/includes? body "leaflet@2.0.0-beta.6")))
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

(defn- action-path
  [& parts]
  (str "/groups/" group-id "/" (str/join "/" parts)))

(defn- post
  [deps session-user-id path & [params]]
  (call deps session-user-id (mock/request :post path params)))

(defn- pending-request!
  [fixture user-id]
  (swap! (:join-requests fixture) assoc [group-id user-id]
         {:group-id group-id :user-id user-id})
  fixture)

(defn- member-record
  [fixture user-id]
  (some #(when (= user-id (:id %)) %) @(:members fixture)))

(deftest an-anonymous-visitor-can-request-to-join-by-logging-in
  (let [body (:body (get-group (page-deps (fixture)) nil))]
    (is (str/includes? body "Request to join"))
    (is (str/includes? body (str "href=\"/login?return_to=%2Fgroups%2F" group-id "\"")))))

(deftest a-signed-in-non-member-requests-to-join
  (let [fixture (fixture)
        body (:body (get-group (page-deps fixture) non-member-id))]
    (is (str/includes? body "Request to join"))
    (is (str/includes? body (str "action=\"/groups/" group-id "/join-request\"")))
    (is (not (str/includes? body "Request sent")))))

(deftest a-pending-requester-sees-request-sent-without-an-action
  (let [fixture (pending-request! (fixture) non-member-id)
        body (:body (get-group (page-deps fixture) non-member-id))]
    (is (str/includes? body "Request sent"))
    (is (str/includes? body "aria-disabled=\"true\""))
    (is (not (str/includes? body "Cancel request")))
    (is (not (str/includes? body "value=\"DELETE\"")))
    (is (not (str/includes? body (str "action=\"/groups/" group-id "/join-request\""))))))

(deftest a-founder-sees-the-pending-join-requests
  (let [fixture (pending-request! (fixture) non-member-id)
        body (:body (get-group (page-deps fixture) founder-id))]
    (is (str/includes? body "Join requests"))
    (is (str/includes? body "Kurt Godel"))
    (is (str/includes? body "@KurtGodel"))
    (is (str/includes? body (str "/groups/" group-id "/join-requests/" non-member-id "/approve")))
    (is (str/includes? body (str "/groups/" group-id "/join-requests/" non-member-id "/decline")))
    (is (str/includes? body "Approve"))
    (is (str/includes? body "Decline"))))

(deftest an-admin-sees-the-pending-join-requests
  (let [fixture (pending-request! (fixture) non-member-id)
        body (:body (get-group (page-deps fixture) admin-id))]
    (is (str/includes? body "Join requests"))
    (is (str/includes? body "Kurt Godel"))))

(deftest members-and-non-members-do-not-see-join-requests
  (doseq [user-id [member-id non-member-id nil]]
    (let [fixture (pending-request! (fixture) non-member-id)
          body (:body (get-group (page-deps fixture) user-id))]
      (is (not (str/includes? body "Join requests")) (pr-str user-id)))))

(deftest admins-and-members-see-leave-but-the-founder-does-not
  (doseq [user-id [admin-id member-id]]
    (let [body (:body (get-group (page-deps (fixture)) user-id))]
      (is (str/includes? body "Leave the group") (pr-str user-id))
      (is (str/includes? body (str "action=\"/groups/" group-id "/leave\"")))))
  (doseq [user-id [founder-id non-member-id nil]]
    (let [body (:body (get-group (page-deps (fixture)) user-id))]
      (is (not (str/includes? body "Leave the group")) (pr-str user-id)))))

(deftest member-remove-buttons-follow-the-role-matrix
  (let [founder-body (:body (get-group (page-deps (fixture)) founder-id))
        admin-body (:body (get-group (page-deps (fixture)) admin-id))
        member-body (:body (get-group (page-deps (fixture)) member-id))]
    (testing "a Founder removes Admins and Members but never the Founder"
      (is (str/includes? founder-body
                         (str "/groups/" group-id "/members/" admin-id "/remove")))
      (is (str/includes? founder-body
                         (str "/groups/" group-id "/members/" member-id "/remove")))
      (is (not (str/includes? founder-body
                              (str "/groups/" group-id "/members/" founder-id "/remove")))))
    (testing "an Admin removes Members only"
      (is (str/includes? admin-body
                         (str "/groups/" group-id "/members/" member-id "/remove")))
      (is (not (str/includes? admin-body
                              (str "/groups/" group-id "/members/" admin-id "/remove"))))
      (is (not (str/includes? admin-body
                              (str "/groups/" group-id "/members/" founder-id "/remove")))))
    (testing "a Member sees no Remove buttons"
      (is (not (str/includes? member-body "/remove"))))))

(deftest anonymous-mutations-redirect-to-log-in
  (let [deps (page-deps (fixture))
        paths [(action-path "join-request")
               (action-path "leave")
               (action-path "join-requests" non-member-id "approve")
               (action-path "join-requests" non-member-id "decline")
               (action-path "members" member-id "remove")]]
    (doseq [path paths]
      (let [response (post deps nil path)]
        (is (= 302 (:status response)) path)
        (is (str/starts-with? (get-in response [:headers "Location"])
                              "/login?return_to=")
            path)))))

(deftest a-non-member-requests-to-join
  (let [fixture (fixture)
        response (post (page-deps fixture) non-member-id (action-path "join-request"))]
    (is (= 303 (:status response)))
    (is (= (str "/groups/" group-id) (get-in response [:headers "Location"])))
    (is (contains? @(:join-requests fixture) [group-id non-member-id]))))

(deftest a-repeated-request-leaves-one-pending-request
  (let [fixture (fixture)
        deps (page-deps fixture)]
    (post deps non-member-id (action-path "join-request"))
    (let [response (post deps non-member-id (action-path "join-request"))]
      (is (= 303 (:status response)))
      (is (= 1 (count @(:join-requests fixture)))))))

(deftest a-member-cannot-request-to-join
  (let [fixture (fixture)
        response (post (page-deps fixture) member-id (action-path "join-request"))]
    (is (= 403 (:status response)))
    (is (empty? @(:join-requests fixture)))))

(deftest request-to-join-needs-an-existing-group
  (let [fixture (fixture)
        deps (page-deps fixture)
        response (post deps non-member-id
                       (str "/groups/" #uuid "01900000-0000-7000-8000-000000000999"
                            "/join-request"))]
    (is (= 404 (:status response)))
    (is (str/includes? (:body response) "Group not found"))))

(deftest a-founder-approves-a-request
  (let [fixture (pending-request! (fixture) non-member-id)
        response (post (page-deps fixture) founder-id
                       (action-path "join-requests" non-member-id "approve"))]
    (is (= 303 (:status response)))
    (is (= (str "/groups/" group-id) (get-in response [:headers "Location"])))
    (is (empty? @(:join-requests fixture)))
    (is (= :member (:role (member-record fixture non-member-id))))))

(deftest an-admin-approves-a-request
  (let [fixture (pending-request! (fixture) non-member-id)
        response (post (page-deps fixture) admin-id
                       (action-path "join-requests" non-member-id "approve"))]
    (is (= 303 (:status response)))
    (is (empty? @(:join-requests fixture)))
    (is (= :member (:role (member-record fixture non-member-id))))))

(deftest a-member-cannot-approve-a-request
  (let [fixture (pending-request! (fixture) non-member-id)
        response (post (page-deps fixture) member-id
                       (action-path "join-requests" non-member-id "approve"))]
    (is (= 403 (:status response)))
    (is (contains? @(:join-requests fixture) [group-id non-member-id]))
    (is (nil? (member-record fixture non-member-id)))))

(deftest approving-an-existing-member-is-a-conflict
  (let [fixture (pending-request! (fixture) member-id)
        response (post (page-deps fixture) founder-id
                       (action-path "join-requests" member-id "approve"))]
    (is (= 409 (:status response)))
    (is (= :member (:role (member-record fixture member-id))))
    (is (contains? @(:join-requests fixture) [group-id member-id]))))

(deftest approving-without-a-pending-request-is-not-found
  (let [fixture (fixture)
        response (post (page-deps fixture) founder-id
                       (action-path "join-requests" non-member-id "approve"))]
    (is (= 404 (:status response)))
    (is (nil? (member-record fixture non-member-id)))))

(deftest founders-and-admins-decline-requests
  (doseq [actor-id [founder-id admin-id]]
    (let [fixture (pending-request! (fixture) non-member-id)
          response (post (page-deps fixture) actor-id
                         (action-path "join-requests" non-member-id "decline"))]
      (is (= 303 (:status response)) (pr-str actor-id))
      (is (empty? @(:join-requests fixture)) (pr-str actor-id))
      (is (nil? (member-record fixture non-member-id)) (pr-str actor-id)))))

(deftest a-member-cannot-decline-a-request
  (let [fixture (pending-request! (fixture) non-member-id)
        response (post (page-deps fixture) member-id
                       (action-path "join-requests" non-member-id "decline"))]
    (is (= 403 (:status response)))
    (is (contains? @(:join-requests fixture) [group-id non-member-id]))))

(deftest admins-and-members-leave-the-group
  (doseq [user-id [admin-id member-id]]
    (let [fixture (fixture)
          response (post (page-deps fixture) user-id (action-path "leave"))]
      (is (= 303 (:status response)) (pr-str user-id))
      (is (nil? (member-record fixture user-id)) (pr-str user-id)))))

(deftest a-founder-cannot-leave-the-group
  (let [fixture (fixture)
        response (post (page-deps fixture) founder-id (action-path "leave"))]
    (is (= 403 (:status response)))
    (is (= :founder (:role (member-record fixture founder-id))))))

(deftest a-non-member-cannot-leave-the-group
  (let [fixture (fixture)
        response (post (page-deps fixture) non-member-id (action-path "leave"))]
    (is (= 403 (:status response)))
    (is (nil? (member-record fixture non-member-id)))))

(deftest a-founder-removes-admins-and-members
  (doseq [user-id [admin-id member-id]]
    (let [fixture (fixture)
          response (post (page-deps fixture) founder-id
                         (action-path "members" user-id "remove"))]
      (is (= 303 (:status response)) (pr-str user-id))
      (is (nil? (member-record fixture user-id)) (pr-str user-id)))))

(deftest an-admin-removes-a-member-only
  (let [fixture (fixture)
        response (post (page-deps fixture) admin-id
                       (action-path "members" member-id "remove"))]
    (is (= 303 (:status response)))
    (is (nil? (member-record fixture member-id))))
  (doseq [user-id [admin-id founder-id]]
    (let [fixture (fixture)
          response (post (page-deps fixture) admin-id
                         (action-path "members" user-id "remove"))]
      (is (= 403 (:status response)) (pr-str user-id))
      (is (some #(= user-id (:id %)) @(:members fixture)) (pr-str user-id)))))

(deftest members-and-non-members-cannot-remove-members
  (doseq [actor-id [member-id non-member-id]]
    (let [fixture (fixture)
          response (post (page-deps fixture) actor-id
                         (action-path "members" member-id "remove"))]
      (is (= 403 (:status response)) (pr-str actor-id))
      (is (some #(= member-id (:id %)) @(:members fixture)) (pr-str actor-id)))))

(deftest removing-a-missing-member-is-not-found
  (let [fixture (fixture)
        response (post (page-deps fixture) founder-id
                       (action-path "members" non-member-id "remove"))]
    (is (= 404 (:status response)))))

(deftest membership-mutations-need-an-existing-group
  (let [fixture (fixture)
        deps (page-deps fixture)
        missing #uuid "01900000-0000-7000-8000-000000000999"]
    (doseq [path [(str "/groups/" missing "/leave")
                  (str "/groups/" missing "/members/" member-id "/remove")
                  (str "/groups/" missing "/join-requests/" non-member-id "/approve")
                  (str "/groups/" missing "/join-requests/" non-member-id "/decline")]]
      (let [response (post deps founder-id path)]
        (is (= 404 (:status response)) path)
        (is (str/includes? (:body response) "Group not found") path)))))

(deftest a-malformed-group-id-on-membership-routes-is-not-found
  (let [deps (page-deps (fixture))
        paths ["/groups/not-a-uuid/join-request"
               "/groups/not-a-uuid/leave"
               (str "/groups/not-a-uuid/join-requests/" non-member-id "/approve")
               (str "/groups/not-a-uuid/join-requests/" non-member-id "/decline")
               (str "/groups/not-a-uuid/members/" member-id "/remove")
               "/groups/not-a-uuid/invitations"]]
    (doseq [path paths]
      (let [response (post deps founder-id path {"user-id" (str non-member-id)})]
        (is (= 404 (:status response)) path)
        (is (str/includes? (:body response) "Group not found") path)))))

(deftest a-malformed-target-user-id-on-membership-routes-is-not-found
  (let [deps (page-deps (fixture))
        paths [(action-path "join-requests" "not-a-uuid" "approve")
               (action-path "join-requests" "not-a-uuid" "decline")
               (action-path "members" "not-a-uuid" "remove")]]
    (doseq [path paths]
      (let [response (post deps founder-id path)]
        (is (= 404 (:status response)) path)
        (is (str/includes? (:body response) "Not found") path)))))

(deftest a-soft-deleted-group-hides-every-membership-action-from-non-founders
  (let [fixture (fixture :group-overrides {:deleted-at fixed-now})
        deps (page-deps fixture)
        paths [(action-path "join-request")
               (action-path "join-requests" non-member-id "approve")
               (action-path "join-requests" non-member-id "decline")
               (action-path "leave")
               (action-path "members" member-id "remove")]]
    (doseq [path paths
            user-id [admin-id member-id non-member-id]]
      (let [response (post deps user-id path)]
        (is (= 404 (:status response)) (pr-str [user-id path]))
        (is (str/includes? (:body response) "Group not found")
            (pr-str [user-id path]))))))

(deftest a-submitted-request-turns-into-request-sent
  (let [fixture (fixture)
        deps (page-deps fixture)]
    (post deps non-member-id (action-path "join-request"))
    (let [body (:body (get-group deps non-member-id))]
      (is (str/includes? body "Request sent"))
      (is (not (str/includes? body "<span>Request to join</span>"))))))

(deftest an-approved-requester-becomes-a-member-on-the-page
  (let [fixture (pending-request! (fixture) non-member-id)
        deps (page-deps fixture)]
    (post deps founder-id (action-path "join-requests" non-member-id "approve"))
    (let [body (:body (get-group deps founder-id))]
      (is (str/includes? body "No pending join requests."))
      (is (str/includes? body "Kurt Godel"))
      (is (str/includes? body (str "/groups/" group-id "/members/" non-member-id "/remove"))))))

(deftest a-departed-member-disappears-from-the-page
  (let [fixture (fixture)
        deps (page-deps fixture)]
    (post deps member-id (action-path "leave"))
    (let [body (:body (get-group deps member-id))]
      (is (not (str/includes? body (str "/users/" member-id))))
      (is (str/includes? body "Request to join")))))

(defn- pending-invitation!
  [fixture user-id]
  (swap! (:invitations fixture) assoc [group-id user-id]
         {:group-id group-id :user-id user-id :inviter-id founder-id})
  fixture)

(defn- get-group-with-query
  [deps user-id query]
  (call deps user-id
        (mock/request :get (str "/groups/" group-id) {:invite-query query})))

(deftest founders-and-admins-see-the-invite-members-section
  (doseq [user-id [founder-id admin-id]]
    (let [body (:body (get-group (page-deps (fixture)) user-id))]
      (is (str/includes? body "Invite members") (pr-str user-id))
      (is (str/includes? body "Search users by name or @handle...")
          (pr-str user-id)))))

(deftest members-and-non-members-do-not-see-the-invite-members-section
  (doseq [user-id [member-id non-member-id nil]]
    (let [body (:body (get-group (page-deps (fixture)) user-id))]
      (is (not (str/includes? body "Invite members")) (pr-str user-id))
      (is (not (str/includes? body "data-invite-candidate")) (pr-str user-id)))))

(deftest invite-search-matches-non-members-by-name-and-handle
  (doseq [user-id [founder-id admin-id]
          query ["Kurt" "kurt" "@Kurt" "Godel" "kurtgodel"]]
    (let [fixture (fixture)
          body (:body (get-group-with-query (page-deps fixture) user-id query))]
      (is (str/includes? body (str "data-invite-candidate=\"" non-member-id "\""))
          (pr-str [user-id query]))
      (is (str/includes? body "Kurt Godel") (pr-str [user-id query]))
      (is (str/includes? body "@KurtGodel") (pr-str [user-id query]))
      (is (str/includes? body (str "action=\"/groups/" group-id "/invitations\""))
          (pr-str [user-id query]))
      (is (str/includes? body (str "value=\"" non-member-id "\""))
          (pr-str [user-id query])))))

(deftest invite-search-excludes-group-members
  (doseq [query ["Alan" "Grace" "AdaLovelace"]]
    (let [body (:body (get-group-with-query (page-deps (fixture)) founder-id query))]
      (doseq [member-id [member-id admin-id founder-id]]
        (is (not (str/includes? body (str "data-invite-candidate=\"" member-id "\"")))
            (pr-str [query member-id]))))))

(deftest only-managers-get-invite-search-results
  (doseq [user-id [member-id non-member-id nil]]
    (let [body (:body (get-group-with-query (page-deps (fixture)) user-id "Kurt"))]
      (is (not (str/includes? body "data-invite-candidate")) (pr-str user-id))
      (is (not (str/includes? body "Invite members")) (pr-str user-id)))))

(deftest an-invited-candidate-shows-invited-instead-of-invite
  (let [fixture (pending-invitation! (fixture) non-member-id)
        body (:body (get-group-with-query (page-deps fixture) founder-id "Kurt"))]
    (is (str/includes? body (str "data-invite-candidate=\"" non-member-id "\"")))
    (is (str/includes? body "Invited"))
    (is (str/includes? body "aria-disabled=\"true\""))
    (is (not (str/includes? body (str "action=\"/groups/" group-id "/invitations\""))))))

(deftest an-invited-candidate-toggles-to-invited
  (let [fixture (fixture)
        deps (page-deps fixture)]
    (post deps founder-id (action-path "invitations")
          {"user-id" (str non-member-id)})
    (let [body (:body (get-group-with-query deps founder-id "Kurt"))]
      (is (str/includes? body (str "data-invite-candidate=\"" non-member-id "\"")))
      (is (str/includes? body "Invited"))
      (is (not (str/includes? body
                              (str "action=\"/groups/" group-id "/invitations\"")))))))

(deftest founders-and-admins-invite-a-user
  (doseq [actor-id [founder-id admin-id]]
    (let [fixture (fixture)
          response (post (page-deps fixture) actor-id (action-path "invitations")
                         {"user-id" (str non-member-id)})]
      (is (= 303 (:status response)) (pr-str actor-id))
      (is (= (str "/groups/" group-id) (get-in response [:headers "Location"]))
          (pr-str actor-id))
      (is (= actor-id
             (get-in @(:invitations fixture)
                     [[group-id non-member-id] :inviter-id]))
          (pr-str actor-id)))))

(deftest a-repeated-invitation-keeps-the-first-inviter
  (let [fixture (fixture)
        deps (page-deps fixture)]
    (post deps founder-id (action-path "invitations") {"user-id" (str non-member-id)})
    (let [response (post deps admin-id (action-path "invitations")
                         {"user-id" (str non-member-id)})]
      (is (= 303 (:status response)))
      (is (= 1 (count @(:invitations fixture))))
      (testing "the first inviter is kept"
        (is (= founder-id
               (get-in @(:invitations fixture)
                       [[group-id non-member-id] :inviter-id])))))))

(deftest invite-redirect-keeps-the-search-query
  (let [fixture (fixture)
        response (post (page-deps fixture) founder-id (action-path "invitations")
                       {"user-id" (str non-member-id)
                        "invite-query" "Kurt"})]
    (is (= 303 (:status response)))
    (is (= (str "/groups/" group-id "?invite-query=Kurt")
           (get-in response [:headers "Location"])))))

(deftest inviting-an-existing-member-is-a-conflict
  (let [fixture (fixture)
        response (post (page-deps fixture) founder-id (action-path "invitations")
                       {"user-id" (str member-id)})]
    (is (= 409 (:status response)))
    (is (empty? @(:invitations fixture)))))

(deftest inviting-an-unknown-user-is-not-found
  (let [fixture (fixture)
        response (post (page-deps fixture) founder-id (action-path "invitations")
                       {"user-id" (str #uuid "01900000-0000-7000-8000-000000000999")})]
    (is (= 404 (:status response)))
    (is (empty? @(:invitations fixture)))))

(deftest invite-creation-needs-a-group
  (let [fixture (fixture)
        response (post (page-deps fixture) founder-id
                       (str "/groups/" #uuid "01900000-0000-7000-8000-000000000999"
                            "/invitations")
                       {"user-id" (str non-member-id)})]
    (is (= 404 (:status response)))
    (is (str/includes? (:body response) "Group not found"))))

(deftest members-and-non-members-cannot-invite
  (doseq [actor-id [member-id non-member-id other-user-id]]
    (let [fixture (fixture)
          response (post (page-deps fixture) actor-id (action-path "invitations")
                         {"user-id" (str other-user-id)})]
      (is (= 403 (:status response)) (pr-str actor-id))
      (is (empty? @(:invitations fixture)) (pr-str actor-id)))))

(deftest anonymous-invitation-mutations-redirect-to-log-in
  (let [deps (page-deps (fixture))
        paths [(action-path "invitations")
               (action-path "invitation" "accept")
               (action-path "invitation" "decline")]]
    (doseq [path paths]
      (let [response (post deps nil path {"user-id" (str non-member-id)})]
        (is (= 302 (:status response)) path)
        (is (str/starts-with? (get-in response [:headers "Location"])
                              "/login?return_to=")
            path)))))

(deftest an-invited-user-sees-accept-and-decline-actions
  (let [fixture (pending-invitation! (fixture) non-member-id)
        body (:body (get-group (page-deps fixture) non-member-id))]
    (is (str/includes? body "Accept invitation to join"))
    (is (str/includes? body (str "action=\"/groups/" group-id "/invitation/accept\"")))
    (is (str/includes? body "Decline"))
    (is (str/includes? body (str "action=\"/groups/" group-id "/invitation/decline\"")))
    (is (not (str/includes? body "Request to join")))
    (is (not (str/includes? body "Request sent")))))

(deftest a-pending-invitation-wins-over-a-join-request
  (let [fixture (-> (fixture)
                    (pending-request! non-member-id)
                    (pending-invitation! non-member-id))
        body (:body (get-group (page-deps fixture) non-member-id))]
    (is (str/includes? body "Accept invitation to join"))
    (is (not (str/includes? body "Request sent")))
    (is (not (str/includes? body "Cancel request")))))

(deftest an-invited-user-accepts-and-joins-as-a-member
  (let [fixture (-> (fixture)
                    (pending-request! non-member-id)
                    (pending-invitation! non-member-id))
        response (post (page-deps fixture) non-member-id
                       (action-path "invitation" "accept"))]
    (is (= 303 (:status response)))
    (is (= (str "/groups/" group-id) (get-in response [:headers "Location"])))
    (is (= :member (:role (member-record fixture non-member-id))))
    (is (empty? @(:invitations fixture)))
    (testing "the overlapping join request is cleared too"
      (is (empty? @(:join-requests fixture))))))

(deftest an-existing-member-accepts-and-clears-the-invitation
  (let [fixture (pending-invitation! (fixture) member-id)
        response (post (page-deps fixture) member-id
                       (action-path "invitation" "accept"))]
    (is (= 303 (:status response)))
    (is (= :member (:role (member-record fixture member-id))))
    (is (empty? @(:invitations fixture)))))

(deftest accepting-without-an-invitation-is-not-found
  (let [fixture (fixture)
        response (post (page-deps fixture) non-member-id
                       (action-path "invitation" "accept"))]
    (is (= 404 (:status response)))
    (is (nil? (member-record fixture non-member-id)))))

(deftest only-the-invited-user-can-accept
  (let [fixture (pending-invitation! (fixture) non-member-id)
        response (post (page-deps fixture) other-user-id
                       (action-path "invitation" "accept"))]
    (is (= 404 (:status response)))
    (is (contains? @(:invitations fixture) [group-id non-member-id]))
    (is (nil? (member-record fixture other-user-id)))))

(deftest an-invited-user-declines
  (let [fixture (pending-invitation! (fixture) non-member-id)
        response (post (page-deps fixture) non-member-id
                       (action-path "invitation" "decline"))]
    (is (= 303 (:status response)))
    (is (empty? @(:invitations fixture)))
    (is (nil? (member-record fixture non-member-id)))))

(deftest declining-without-an-invitation-is-not-found
  (let [fixture (fixture)
        response (post (page-deps fixture) non-member-id
                       (action-path "invitation" "decline"))]
    (is (= 404 (:status response)))))

(deftest approving-a-join-request-clears-a-pending-invitation
  (let [fixture (-> (fixture)
                    (pending-request! non-member-id)
                    (pending-invitation! non-member-id))
        response (post (page-deps fixture) founder-id
                       (action-path "join-requests" non-member-id "approve"))]
    (is (= 303 (:status response)))
    (is (empty? @(:join-requests fixture)))
    (is (empty? @(:invitations fixture)))
    (is (= :member (:role (member-record fixture non-member-id))))))

(deftest invitation-mutations-need-an-existing-group
  (let [fixture (fixture)
        deps (page-deps fixture)
        missing #uuid "01900000-0000-7000-8000-000000000999"]
    (doseq [path [(str "/groups/" missing "/invitations")
                  (str "/groups/" missing "/invitation/accept")
                  (str "/groups/" missing "/invitation/decline")]]
      (let [response (post deps non-member-id path {"user-id" (str non-member-id)})]
        (is (= 404 (:status response)) path)
        (is (str/includes? (:body response) "Group not found") path)))))

(deftest invitations-do-not-bypass-a-soft-deleted-group
  (let [fixture (fixture :group-overrides {:deleted-at fixed-now})
        deps (page-deps fixture)]
    (testing "an invited User cannot see, accept or decline on a deleted Group"
      (pending-invitation! fixture non-member-id)
      (let [page (get-group deps non-member-id)]
        (is (= 404 (:status page)))
        (is (str/includes? (:body page) "Group not found")))
      (doseq [path [(action-path "invitation" "accept")
                    (action-path "invitation" "decline")]]
        (let [response (post deps non-member-id path)]
          (is (= 404 (:status response)) path)))
      (is (contains? @(:invitations fixture) [group-id non-member-id])))
    (testing "an Admin cannot invite on a deleted Group"
      (let [response (post deps admin-id (action-path "invitations")
                           {"user-id" (str other-user-id)})]
        (is (= 404 (:status response)))
        (is (not (contains? @(:invitations fixture) [group-id other-user-id])))))))

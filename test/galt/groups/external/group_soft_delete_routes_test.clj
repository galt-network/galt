(ns galt.groups.external.group-soft-delete-routes-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.auth.support :as support]
   [galt.core.infrastructure.web.helpers :as web-helpers]
   [galt.core.infrastructure.web.routes :as core-routes]
   [galt.events.domain.event-repository :as er]
   [galt.groups.domain.group-repository :as gr]
   [galt.groups.domain.use-cases.delete-group :as delete-group]
   [galt.groups.domain.use-cases.edit-group :as edit-group]
   [galt.groups.domain.use-cases.reestablish-group :as reestablish-group]
   [galt.groups.domain.use-cases.show-group :as show-group]
   [galt.groups.external.routes :as routes]
   [galt.locations.domain.location-repository :as lr]
   [galt.users.domain.user-repository :as ur]
   [java-time.api :as jt]
   [ring.middleware.session.memory :as memory]
   [ring.middleware.session.store :as session-store]
   [ring.mock.request :as mock]))

(def ^:private fixed-now
  (jt/local-date-time 2026 12 12 15 0))

(def ^:private group-id
  #uuid "01900000-0000-7000-8000-000000000501")

(def ^:private missing-group-id
  #uuid "01900000-0000-7000-8000-000000000599")

(def ^:private founder-id
  #uuid "01900000-0000-7000-8000-000000000601")

(def ^:private admin-id
  #uuid "01900000-0000-7000-8000-000000000602")

(def ^:private member-id
  #uuid "01900000-0000-7000-8000-000000000603")

(def ^:private outsider-id
  #uuid "01900000-0000-7000-8000-000000000604")

(defn- seed-users!
  [stores]
  (doseq [[id name handle] [[founder-id "Ada Lovelace" "AdaLovelace"]
                            [admin-id "Grace Hopper" "GraceHopper"]
                            [member-id "Alan Turing" "AlanTuring"]
                            [outsider-id "Kurt Godel" "KurtGodel"]]]
    (ur/add-user (:users stores) {:id id :name name :handle handle :admin false})))

(defn- group-repo
  [groups memberships]
  (reify gr/GroupRepository
    (find-group-by-id [_ id]
      (get @groups id))
    (find-membership-by-user [_ group-id user-id]
      (when-let [role (get @memberships [group-id user-id])]
        {:group-id group-id :user-id user-id :role role}))
    (list-members [_ group-id]
      (if (contains? @groups group-id)
        (for [[[gid user-id] _] @memberships
              :when (= gid group-id)]
          {:id user-id :name "Member" :handle "member" :role :member})
        []))
    (set-group-deleted-at [_ group-id deleted-at]
      (swap! groups update group-id assoc :deleted-at deleted-at)
      (get @groups group-id))))

(defn- event-repo
  []
  (reify er/EventRepository
    (list-events [_ _] [])))

(defn- location-repo
  []
  (reify lr/LocationRepository
    (all-countries [_] [])
    (find-location-by-id [_ _] nil)
    (locations-by-id [_ _] [])
    (find-country-by-code [_ _] nil)))

(defn- link-for-route
  [route & [params]]
  (case route
    :groups/by-id (str "/groups/" (:id params))
    :groups/edit-group (str "/groups/" (:id params) "/edit")
    :groups/delete-group (str "/groups/" (:id params) "/delete")
    :groups/reestablish-group (str "/groups/" (:id params) "/reestablish")
    :connect "/connect"
    "/"))

(defn- fixture
  [& {:keys [deleted?]}]
  (let [stores (support/stores)
        _ (seed-users! stores)
        groups (atom {group-id {:id group-id
                                :name "Old Group"
                                :description "An old group"
                                :deleted-at (when deleted? fixed-now)}})
        memberships (atom {[group-id founder-id] :founder
                           [group-id admin-id] :admin
                           [group-id member-id] :member})
        repo (group-repo groups memberships)
        events (event-repo)
        locations (location-repo)
        user-repo (:users stores)]
    {:stores stores
     :groups groups
     :memberships memberships
     :deps
     {:with-layout web-helpers/with-layout
      :with-new-layout web-helpers/with-new-layout
      :render web-helpers/render-html
      :user-repo user-repo
      :group-repo repo
      :event-repo events
      :location-repo locations
      :asset-url (fn [key] (when (seq key) (str "/files/" key)))
      :asset-key identity
      :link-for-route link-for-route
      :clock (constantly fixed-now)
      :show-group-use-case
      (partial show-group/show-group-use-case
               {:find-group-by-id (partial gr/find-group-by-id repo)
                :find-location-by-id (partial lr/find-location-by-id locations)
                :find-country-by-code (partial lr/find-country-by-code locations)
                :find-membership-by-user (partial gr/find-membership-by-user repo)
                :list-members (partial gr/list-members repo)
                :list-events (partial er/list-events events)
                :locations-by-id (partial lr/locations-by-id locations)
                :find-join-request (constantly nil)
                :list-join-requests (constantly [])
                :find-invitation (constantly nil)
                :list-invitations (constantly [])
                :search-users-for-invitation (constantly [])})
      :edit-group-use-case
      (partial edit-group/edit-group-use-case
               {:find-group-by-id (partial gr/find-group-by-id repo)
                :find-membership-by-user (partial gr/find-membership-by-user repo)})
      :delete-group-use-case
      (partial delete-group/delete-group-use-case
               {:find-group-by-id (partial gr/find-group-by-id repo)
                :find-membership-by-user (partial gr/find-membership-by-user repo)
                :set-group-deleted-at (partial gr/set-group-deleted-at repo)})
      :reestablish-group-use-case
      (partial reestablish-group/reestablish-group-use-case
               {:find-group-by-id (partial gr/find-group-by-id repo)
                :find-membership-by-user (partial gr/find-membership-by-user repo)
                :set-group-deleted-at (partial gr/set-group-deleted-at repo)})}}))

(defn- call
  [{:keys [deps stores]} method path user-id]
  (let [store (memory/memory-store)]
    (when user-id
      (session-store/write-session store "test-session" {:user-id user-id}))
    (let [handler (core-routes/handler store
                                       (routes/router deps)
                                       {:find-user-by-id
                                        (partial ur/find-user-by-id (:users stores))})]
      (handler (cond-> (mock/request method path)
                 user-id (assoc-in [:cookies "ring-session"] {:value "test-session"}))))))

(defn- delete-path
  [id]
  (str "/groups/" id "/delete"))

(defn- reestablish-path
  [id]
  (str "/groups/" id "/reestablish"))

(deftest anonymous-group-actions-are-sent-to-login
  (let [fixture (fixture)]
    (doseq [path [(delete-path group-id) (reestablish-path group-id)]]
      (let [response (call fixture :post path nil)]
        (is (= 302 (:status response)) path)
        (is (str/includes? (get-in response [:headers "Location"])
                           "/login?return_to="))))))

(deftest only-the-founder-may-soft-delete-a-group
  (doseq [user-id [admin-id member-id outsider-id]]
    (let [fixture (fixture)
          response (call fixture :post (delete-path group-id) user-id)]
      (is (= 403 (:status response)) (str user-id))
      (is (nil? (:deleted-at (get @(:groups fixture) group-id))))))
  (let [fixture (fixture)
        response (call fixture :post (delete-path group-id) founder-id)]
    (is (= 303 (:status response)))
    (is (= "/connect" (get-in response [:headers "Location"])))
    (is (= fixed-now (:deleted-at (get @(:groups fixture) group-id))))))

(deftest only-the-founder-may-reestablish-a-group
  (doseq [user-id [admin-id member-id outsider-id]]
    (let [fixture (fixture :deleted? true)
          response (call fixture :post (reestablish-path group-id) user-id)]
      (is (= 403 (:status response)) (str user-id))
      (is (= fixed-now (:deleted-at (get @(:groups fixture) group-id))))))
  (let [fixture (fixture :deleted? true)
        response (call fixture :post (reestablish-path group-id) founder-id)]
    (is (= 303 (:status response)))
    (is (= (str "/groups/" group-id) (get-in response [:headers "Location"])))
    (is (nil? (:deleted-at (get @(:groups fixture) group-id))))))

(deftest deleting-or-reestablishing-a-missing-group-is-not-found
  (let [fixture (fixture)]
    (doseq [path [(delete-path missing-group-id)
                  (reestablish-path missing-group-id)]]
      (let [response (call fixture :post path founder-id)]
        (is (= 404 (:status response)) path)
        (is (str/includes? (:body response) "Group not found"))))))

(deftest a-malformed-group-id-is-not-found-for-group-actions
  (let [fixture (fixture)]
    (doseq [path ["/groups/not-a-uuid/delete" "/groups/not-a-uuid/reestablish"]]
      (let [response (call fixture :post path founder-id)]
        (is (= 404 (:status response)) path)
        (is (str/includes? (:body response) "Group not found"))))))

(deftest a-soft-deleted-group-is-not-found-for-everyone-but-the-founder
  (let [fixture (fixture :deleted? true)]
    (doseq [user-id [nil admin-id member-id outsider-id]]
      (let [response (call fixture :get (str "/groups/" group-id) user-id)]
        (is (= 404 (:status response)) (str user-id))
        (is (str/includes? (:body response) "Group not found"))))
    (let [response (call fixture :get (str "/groups/" group-id) founder-id)
          body (:body response)]
      (is (= 200 (:status response)))
      (is (str/includes? body "Old Group"))
      (is (str/includes? body "Group deleted")))))

(deftest a-soft-deleted-group-edit-page-is-not-found-for-everyone-but-the-founder
  (let [fixture (fixture :deleted? true)]
    (doseq [user-id [admin-id member-id outsider-id]]
      (let [response (call fixture :get (str "/groups/" group-id "/edit") user-id)]
        (is (= 404 (:status response)) (str user-id))
        (is (str/includes? (:body response) "Group not found"))))
    (let [response (call fixture :get (str "/groups/" group-id "/edit") founder-id)
          body (:body response)]
      (is (= 200 (:status response)))
      (is (str/includes? body "Group deleted"))
      (is (str/includes? body "Reestablish the group"))
      (is (str/includes? body (str "id=\"reestablish-group-form\"")))
      (is (str/includes? body "form=\"reestablish-group-form\""))
      (is (str/includes? body (str "action=\"/groups/" group-id "/reestablish\"")))
      (is (not (str/includes? body "Delete Group")))
      (is (not (str/includes? body "delete-group-modal"))))))

(deftest the-founder-sees-the-delete-control-and-confirmation-on-an-active-group
  (let [fixture (fixture)
        response (call fixture :get (str "/groups/" group-id "/edit") founder-id)
        body (:body response)]
    (is (= 200 (:status response)))
    (is (str/includes? body "data-slot=\"group-form-actions-left\""))
    (is (str/includes? body "Delete Group"))
    (is (str/includes? body "data-on:click=\"$deleteModalOpen = true\""))
    (is (str/includes? body "id=\"delete-group-modal\""))
    (is (str/includes? body "Are you sure you want to delete the group Old Group"))
    (is (str/includes? body (str "action=\"/groups/" group-id "/delete\"")))
    (is (< (str/index-of body "Delete Group") (str/index-of body "Cancel"))
        "Delete sits to the left of Cancel")
    (is (not (str/includes? body "Reestablish the group")))))

(deftest admins-do-not-see-the-delete-or-reestablish-controls
  (let [fixture (fixture)
        response (call fixture :get (str "/groups/" group-id "/edit") admin-id)
        body (:body response)]
    (is (= 200 (:status response)))
    (is (not (str/includes? body "Delete Group")))
    (is (not (str/includes? body "Reestablish the group")))
    (is (not (str/includes? body "delete-group-modal")))))

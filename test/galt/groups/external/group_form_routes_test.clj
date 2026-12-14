(ns galt.groups.external.group-form-routes-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.core.infrastructure.web.helpers :as web-helpers]
   [galt.core.infrastructure.web.routes :as core-routes]
   [galt.groups.domain.entities.group :as group]
   [galt.groups.domain.group-repository :as gr :refer [GroupRepository]]
   [galt.groups.domain.use-cases.add-group :as add-group]
   [galt.groups.domain.use-cases.edit-group :as edit-group]
   [galt.groups.domain.use-cases.update-group :as update-group]
   [galt.groups.external.routes :as routes]
   [galt.locations.domain.location-repository :as lr :refer [LocationRepository]]
   [galt.users.domain.user-repository :as ur]
   [ring.middleware.session.memory :as memory]
   [ring.middleware.session.store :as session-store]
   [ring.mock.request :as mock]))

(def ^:private founder-id #uuid "01900000-0000-7000-8000-000000000001")
(def ^:private admin-id #uuid "01900000-0000-7000-8000-000000000002")
(def ^:private member-id #uuid "01900000-0000-7000-8000-000000000003")
(def ^:private outsider-id #uuid "01900000-0000-7000-8000-000000000004")
(def ^:private group-id #uuid "01900000-0000-7000-8000-000000000010")
(def ^:private other-group-id #uuid "01900000-0000-7000-8000-000000000011")
(def ^:private new-group-id #uuid "01900000-0000-7000-8000-000000000012")
(def ^:private location-id 5)
(def ^:private new-location-id 100)

(def ^:private country
  {:code "EE" :emoji "🇪🇪" :name "Estonia" :latitude 58.5953 :longitude 25.0136})

(def ^:private city
  {:id 1 :name "Tallinn" :latitude 59.437 :longitude 24.7536 :country-code "EE"})

(defn- test-user
  [id name handle]
  {:id id :name name :handle handle :admin false})

(defn- user-repo
  []
  (let [users {founder-id (test-user founder-id "Founder" "Founder")
               admin-id (test-user admin-id "Admin" "Admin")
               member-id (test-user member-id "Member" "Member")
               outsider-id (test-user outsider-id "Outsider" "Outsider")}]
    (reify ur/UserRepository
      (find-user-by-id [_ id] (get users id)))))

(defn- group-repo
  [groups memberships]
  (reify GroupRepository
    (add-group [_ founder-id group]
      (let [saved (assoc group :id new-group-id)]
        (swap! groups assoc new-group-id saved)
        (swap! memberships assoc [new-group-id founder-id] :founder)
        saved))
    (find-group-by-id [_ id] (get @groups id))
    (update-group [_ group]
      (swap! groups assoc (:id group) (merge (get @groups (:id group)) group))
      (get @groups (:id group)))
    (find-groups-by-user [_ user-id]
      (filter (fn [group] (contains? @memberships [(:id group) user-id]))
              (vals @groups)))
    (list-user-groups [_ _] [])
    (count-user-groups [_ _] 0)
    (list-users [_ _ _] [])
    (list-groups [_ {:keys [name founder-id limit include-deleted?]}]
      (cond->> (vals @groups)
        (not include-deleted?) (remove :deleted-at)
        name (filter #(= name (:name %)))
        founder-id (filter #(= :founder (get @memberships [(:id %) founder-id])))
        limit (take limit)))
    (find-membership-by-user [_ group-id user-id]
      (when-let [role (get @memberships [group-id user-id])]
        {:group-id group-id :user-id user-id :role role}))
    (set-group-deleted-at [_ group-id deleted-at]
      (swap! groups update group-id assoc :deleted-at deleted-at)
      (get @groups group-id))))

(defn- location-repo
  [locations]
  (reify LocationRepository
    (find-city-by-id [_ id] (when (= id (:id city)) city))
    (fuzzy-find-city [_ _] [])
    (fuzzy-find-city [_ _ _] [])
    (all-countries [_] [country])
    (fuzzy-find-country [_ _] [country])
    (find-country-by-code [_ code] (when (= code (:code country)) country))
    (add-location [_ location]
      (let [saved (assoc location :id new-location-id)]
        (swap! locations assoc new-location-id saved)
        saved))
    (update-location [_ id attributes]
      (let [saved (merge (get @locations id) attributes {:id id})]
        (swap! locations assoc id saved)
        saved))
    (find-location-by-id [_ id] (get @locations id))
    (locations-by-id [_ ids] (select-keys @locations (if (coll? ids) ids [ids])))
    (locations-within-bounds [_ _] [])))

(defn- link-for-route
  [route & [params]]
  (case route
    :groups "/groups"
    :groups/new "/groups/new"
    :groups/by-id (str "/groups/" (:id params))
    :groups/edit-group (str "/groups/" (:id params) "/edit")
    :groups/delete-group (str "/groups/" (:id params) "/delete")
    :groups/reestablish-group (str "/groups/" (:id params) "/reestablish")
    :connect "/connect"
    "/"))

(defn- asset-url
  [key]
  (when-not (str/blank? key)
    (if (str/starts-with? key "/")
      key
      (str "/files/" key))))

(defn- asset-key
  [value]
  (when-not (str/blank? value)
    (str/replace-first value #"^/files/" "")))

(defn- context
  [& {:keys [groups memberships locations]
      :or {groups {group-id {:id group-id
                             :name "Old Group"
                             :description "Old description"
                             :avatar "public/old-avatar.png"
                             :location-id location-id}}
           memberships {[group-id founder-id] :founder
                        [group-id admin-id] :admin
                        [group-id member-id] :member}
           locations {location-id {:id location-id
                                   :name "Tallinn"
                                   :latitude 59.437
                                   :longitude 24.7536
                                   :country-code "EE"
                                   :city-id 1}}}}]
  (let [groups (atom groups)
        memberships (atom memberships)
        locations (atom locations)
        repo (group-repo groups memberships)
        loc-repo (location-repo locations)
        users (user-repo)
        find-user (partial ur/find-user-by-id users)]
    {:groups groups
     :memberships memberships
     :locations locations
     :deps
     {:with-layout web-helpers/with-layout
      :with-new-layout web-helpers/with-new-layout
      :render web-helpers/render-html
      :user-repo users
      :group-repo repo
      :location-repo loc-repo
      :asset-url asset-url
      :asset-key asset-key
      :find-user-by-id find-user
      :link-for-route link-for-route
      :new-group-use-case (fn [_] [:ok (find-user founder-id)])
      :edit-group-use-case
      (partial edit-group/edit-group-use-case
               {:find-group-by-id (partial gr/find-group-by-id repo)
                :find-membership-by-user (partial gr/find-membership-by-user repo)})
      :add-group-use-case
      (partial add-group/add-group-use-case
               {:find-user-by-id find-user
                :list-groups (partial gr/list-groups repo)
                :add-group (partial gr/add-group repo)
                :add-location (partial lr/add-location loc-repo)
                :gen-uuid (constantly new-group-id)})
      :update-group-use-case
      (partial update-group/update-group-use-case
               {:find-group-by-id (partial gr/find-group-by-id repo)
                :find-membership-by-user (partial gr/find-membership-by-user repo)
                :update-group (partial gr/update-group repo)
                :add-location (partial lr/add-location loc-repo)
                :update-location (partial lr/update-location loc-repo)
                :list-groups (partial gr/list-groups repo)})}}))

(defn- deps
  [& {:as opts}]
  (:deps (apply context (mapcat identity opts))))

(defn- call
  [deps method path params session-user-id]
  (let [store (memory/memory-store)]
    (when session-user-id
      (session-store/write-session store "test-session" {:user-id session-user-id}))
    (let [handler (core-routes/handler store
                                       (routes/router deps)
                                       {:find-user-by-id (:find-user-by-id deps)})]
      (handler (cond-> (mock/request method path params)
                 session-user-id (assoc-in [:cookies "ring-session"]
                                           {:value "test-session"}))))))

(defn- tailwind-page?
  [body]
  (and (str/includes? body "/assets/css/tailwind.css")
       (not (str/includes? body "bulma.min.css"))))

(deftest the-create-page-renders-in-the-tailwind-layout
  (let [response (call (deps) :get "/groups/new" nil founder-id)
        body (:body response)]
    (is (= 200 (:status response)))
    (is (tailwind-page? body))
    (is (str/includes? body "Create Group"))
    (is (str/includes? body "Back to Connect"))
    (is (str/includes? body "href=\"/connect\""))
    (is (str/includes? body "action=\"/groups/new\""))
    (is (str/includes? body "0 / 64"))
    (is (str/includes? body "Upload New Avatar"))
    (is (str/includes? body "Group Name"))
    (is (str/includes? body "Markdown"))
    (is (str/includes? body "Location"))
    (is (str/includes? body "group-edit-map"))
    (is (not (str/includes? body "Remove Avatar")))))

(deftest anonymous-visitors-are-sent-to-login-with-a-return-target
  (doseq [[method path]
          [[:get "/groups/new"]
           [:post "/groups/new"]
           [:get (str "/groups/" group-id "/edit")]
           [:put (str "/groups/" group-id "/edit")]
           [:put (str "/groups/" group-id)]]]
    (let [response (call (deps) method path {} nil)]
      (is (= 302 (:status response)) (str method " " path))
      (is (str/includes? (get-in response [:headers "Location"]) "/login?return_to=")))))

(deftest only-founders-and-admins-may-open-the-edit-form
  (doseq [[user-id status] [[founder-id 200]
                            [admin-id 200]
                            [member-id 403]
                            [outsider-id 403]]]
    (let [response (call (deps) :get (str "/groups/" group-id "/edit") nil user-id)]
      (is (= status (:status response)) (str user-id)))))

(deftest a-founder-sees-the-edit-form-with-the-group-values
  (let [response (call (deps) :get (str "/groups/" group-id "/edit") nil founder-id)
        body (:body response)]
    (is (= 200 (:status response)))
    (is (tailwind-page? body))
    (is (str/includes? body "Edit Group"))
    (is (str/includes? body "Owner: Founder"))
    (is (str/includes? body "Back to Group"))
    (is (str/includes? body (str "href=\"/groups/" group-id "\"")))
    (is (str/includes? body (str "action=\"/groups/" group-id "/edit\"")))
    (is (str/includes? body "name=\"_method\""))
    (is (str/includes? body "value=\"PUT\""))
    (is (str/includes? body "value=\"Old Group\""))
    (is (str/includes? body "Old description"))
    (is (str/includes? body "Tallinn"))
    (is (str/includes? body "/files/public/old-avatar.png"))
    (is (str/includes? body "group-edit-map"))
    (is (not (str/includes? body "Remove Avatar")))))

(deftest an-unknown-group-is-not-found
  (let [missing-id #uuid "01900000-0000-7000-8000-000000000099"]
    (is (= 404 (:status (call (deps) :get (str "/groups/" missing-id "/edit") nil founder-id))))
    (is (= 404 (:status (call (deps) :post (str "/groups/" missing-id "/edit")
                              {"_method" "PUT"
                               "group-name" "Renamed"}
                              founder-id))))
    (is (= 404 (:status (call (deps) :get "/groups/not-a-uuid/edit" nil founder-id))))))

(defn- create-params
  [& {:as overrides}]
  (merge {"group-name" "  New Group  "
          "group-description" "A new circle"
          "uploaded-url" "/files/public/new-avatar.png"
          "country-code" "EE"
          "city-id" "1"
          "location-name" "Tallinn"
          "latitude" "59.437"
          "longitude" "24.7536"}
         overrides))

(defn- edit-params
  [& {:as overrides}]
  (merge {"_method" "PUT"
          "group-name" "  Updated Group  "
          "group-description" "Updated description"
          "uploaded-url" "/files/public/new-avatar.png"
          "country-code" "EE"
          "city-id" "1"
          "location-name" "Tallinn"
          "latitude" "59.437"
          "longitude" "24.7536"}
         overrides))

(deftest creating-a-group-saves-the-name-avatar-and-location
  (let [{:keys [deps groups locations]} (context)
        response (call deps :post "/groups/new" (create-params) founder-id)
        saved (get @groups new-group-id)
        location (get @locations new-location-id)]
    (is (= 303 (:status response)))
    (is (= (str "/groups/" new-group-id) (get-in response [:headers "Location"])))
    (is (= "New Group" (:name saved)))
    (is (= "A new circle" (:description saved)))
    (is (= "public/new-avatar.png" (:avatar saved)))
    (is (= new-location-id (:location-id saved)))
    (is (= "Tallinn" (:name location)))
    (is (= "EE" (:country-code location)))
    (is (= 1 (:city-id location)))
    (is (= 59.437 (:latitude location)))
    (is (= 24.7536 (:longitude location)))))

(deftest an-invalid-or-duplicate-create-name-is-a-422-with-values-preserved
  (let [{:keys [deps groups]} (context)
        before (count @groups)
        invalid (call deps :post "/groups/new"
                       (create-params "group-name" "ab"
                                      "group-description" "Keep this")
                       founder-id)
        duplicate (call deps :post "/groups/new"
                          (create-params "group-name" "Old Group"
                                         "group-description" "Keep this")
                          founder-id)]
    (testing "a name shorter than three characters"
      (is (= 422 (:status invalid)))
      (is (str/includes? (:body invalid) "Group name must be 3 to 64 characters."))
      (is (str/includes? (:body invalid) "border-status-error"))
      (is (str/includes? (:body invalid) "aria-invalid=\"true\""))
      (is (str/includes? (:body invalid) "role=\"alert\""))
      (is (str/includes? (:body invalid) "value=\"ab\""))
      (is (str/includes? (:body invalid) "Keep this")))
    (testing "a name another Group already uses"
      (is (= 422 (:status duplicate)))
      (is (str/includes? (:body duplicate) "There already is a group with that name"))
      (is (str/includes? (:body duplicate) "border-status-error"))
      (is (str/includes? (:body duplicate) "aria-invalid=\"true\""))
      (is (str/includes? (:body duplicate) "role=\"alert\""))
      (is (str/includes? (:body duplicate) "value=\"Old Group\"")))
    (is (= before (count @groups)))))

(deftest creating-a-group-stops-at-the-hundred-group-limit
  (let [many-groups (into {}
                          (for [i (range 100)]
                            (let [id (java.util.UUID/randomUUID)]
                              [id {:id id :name (str "Group " i)}])))
        many-memberships (into {} (map (fn [[id _]] [[id founder-id] :founder])
                                        many-groups))
        {:keys [deps groups]} (context :groups many-groups
                                       :memberships many-memberships)
        response (call deps :post "/groups/new" (create-params) founder-id)]
    (is (= 422 (:status response)))
    (is (str/includes? (:body response) "Maximum number of groups per user reached"))
    (is (= 100 (count @groups)))))

(deftest creating-a-group-stops-at-the-limit-including-soft-deleted-groups
  (let [deleted-at (java.time.LocalDateTime/of 2026 12 12 14 0)
        many-groups (into {}
                          (for [i (range 100)]
                            (let [id (java.util.UUID/randomUUID)]
                              [id {:id id :name (str "Group " i) :deleted-at deleted-at}])))
        many-memberships (into {} (map (fn [[id _]] [[id founder-id] :founder])
                                        many-groups))
        {:keys [deps groups]} (context :groups many-groups
                                       :memberships many-memberships)
        response (call deps :post "/groups/new" (create-params) founder-id)]
    (is (= 422 (:status response)))
    (is (str/includes? (:body response) "Maximum number of groups per user reached"))
    (is (= 100 (count @groups)))))

(deftest a-soft-deleted-groups-name-is-not-reusable
  (let [deleted-at (java.time.LocalDateTime/of 2026 12 12 14 0)
        groups {group-id {:id group-id
                          :name "Old Group"
                          :description "Old description"}
                other-group-id {:id other-group-id
                                :name "Deleted Group"
                                :description "Gone"
                                :deleted-at deleted-at}}
        memberships {[group-id founder-id] :founder}
        {:keys [deps groups]} (context :groups groups :memberships memberships)
        create-response (call deps :post "/groups/new"
                               (create-params "group-name" "Deleted Group")
                               founder-id)
        update-response (call deps :post (str "/groups/" group-id "/edit")
                               (edit-params "group-name" "Deleted Group")
                               founder-id)]
    (testing "a new Group cannot take a soft-deleted Group's name"
      (is (= 422 (:status create-response)))
      (is (str/includes? (:body create-response) "There already is a group with that name")))
    (testing "an existing Group cannot be renamed to a soft-deleted Group's name"
      (is (= 422 (:status update-response)))
      (is (str/includes? (:body update-response) "There already is a group with that name")))
    (is (= 2 (count @groups)))
    (is (= "Old Group" (:name (get @groups group-id))))))

(deftest updating-a-group-saves-the-name-avatar-and-moved-location
  (let [{:keys [deps groups locations]} (context)
        response (call deps :post (str "/groups/" group-id "/edit")
                       (edit-params "city-id" ""
                                    "location-name" "New City"
                                    "latitude" "1.1"
                                    "longitude" "2.2") founder-id)
        saved (get @groups group-id)
        location (get @locations location-id)]
    (is (= 303 (:status response)))
    (is (= (str "/groups/" group-id) (get-in response [:headers "Location"])))
    (is (= "Updated Group" (:name saved)))
    (is (= "Updated description" (:description saved)))
    (is (= "public/new-avatar.png" (:avatar saved)))
    (is (= location-id (:location-id saved)))
    (is (= "New City" (:name location)))
    (is (= 1.1 (:latitude location)))
    (is (= 2.2 (:longitude location)))))

(deftest an-admin-may-update-the-group
  (let [{:keys [deps groups]} (context)
        response (call deps :post (str "/groups/" group-id "/edit")
                       (edit-params "group-name" "Admin Rename") admin-id)]
    (is (= 303 (:status response)))
    (is (= "Admin Rename" (:name (get @groups group-id))))))

(deftest updating-a-group-without-an-avatar-keeps-the-existing-one
  (let [{:keys [deps groups]} (context)
        response (call deps :post (str "/groups/" group-id "/edit")
                       (edit-params "group-name" "Same Avatar"
                                    "uploaded-url" "") founder-id)]
    (is (= 303 (:status response)))
    (is (= "public/old-avatar.png" (:avatar (get @groups group-id))))))

(deftest clearing-the-location-removes-it-from-the-group
  (let [{:keys [deps groups locations]} (context)
        response (call deps :post (str "/groups/" group-id "/edit")
                       (edit-params "group-name" "No Location"
                                    "country-code" ""
                                    "city-id" ""
                                    "location-name" ""
                                    "latitude" ""
                                    "longitude" "") founder-id)]
    (is (= 303 (:status response)))
    (is (nil? (:location-id (get @groups group-id))))
    (is (= "Tallinn" (:name (get @locations location-id))))))

(deftest updating-a-group-without-a-location-creates-one
  (let [groups {group-id {:id group-id
                          :name "Old Group"
                          :description "Old description"
                          :avatar "public/old-avatar.png"}}
        memberships {[group-id founder-id] :founder}
        {:keys [deps groups locations]} (context :groups groups
                                                 :memberships memberships
                                                 :locations {})
        response (call deps :post (str "/groups/" group-id "/edit")
                       (edit-params) founder-id)]
    (is (= 303 (:status response)))
    (is (= new-location-id (:location-id (get @groups group-id))))
    (is (= "Tallinn" (:name (get @locations new-location-id))))))

(deftest a-duplicate-update-name-is-a-422-and-nothing-is-saved
  (let [groups {group-id {:id group-id :name "Old Group" :description "Old"}
                other-group-id {:id other-group-id :name "Other Group" :description "Other"}}
        memberships {[group-id founder-id] :founder}
        {:keys [deps groups]} (context :groups groups :memberships memberships)
        response (call deps :post (str "/groups/" group-id "/edit")
                       (edit-params "group-name" "Other Group") founder-id)]
    (is (= 422 (:status response)))
    (is (str/includes? (:body response) "There already is a group with that name"))
    (is (str/includes? (:body response) "border-status-error"))
    (is (str/includes? (:body response) "aria-invalid=\"true\""))
    (is (str/includes? (:body response) "role=\"alert\""))
    (is (str/includes? (:body response) "value=\"Other Group\""))
    (is (= "Old Group" (:name (get @groups group-id))))))

(deftest members-and-non-members-cannot-submit-updates
  (doseq [user-id [member-id outsider-id]]
    (let [{:keys [deps groups]} (context)
          response (call deps :post (str "/groups/" group-id "/edit")
                         (edit-params "group-name" "Nope") user-id)]
      (is (= 403 (:status response)) (str user-id))
      (is (= "Old Group" (:name (get @groups group-id)))))))

(ns galt.events.adapters.handlers-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.core.infrastructure.asset-stores :as asset-stores]
   [galt.core.infrastructure.web.helpers :as web-helpers]
   [galt.core.infrastructure.web.middleware :as middleware]
   [galt.events.adapters.handlers :as handlers]
   [galt.events.domain.event-repository :as er :refer [EventRepository]]
   [galt.events.domain.use-cases.add-event :as add-event]
   [galt.events.domain.use-cases.update-event :as update-event]
   [galt.groups.domain.group-repository :as gr]
   [galt.locations.domain.location-repository :as lr]
   [galt.users.domain.user-repository :as ur]
   [java-time.api :as jt]
   [ring.middleware.keyword-params :refer [wrap-keyword-params]]
   [ring.middleware.params :refer [wrap-params]]
   [ring.mock.request :as mock]))

(def ^:private fixed-now
  (jt/local-date-time 2026 12 10 12 0))

(def ^:private event-id
  #uuid "01900000-0000-7000-8000-000000000001")

(def ^:private user-id
  #uuid "01900000-0000-7000-8000-000000000002")

(def ^:private other-user-id
  #uuid "01900000-0000-7000-8000-000000000003")

(def ^:private group-id
  #uuid "01900000-0000-7000-8000-000000000004")

(def ^:private other-group-id
  #uuid "01900000-0000-7000-8000-000000000005")

(def ^:private future-event
  {:id event-id
   :name "Meetup"
   :description "Talk"
   :type "live"
   :author-id user-id
   :start-time (jt/local-date-time 2026 12 11 18 0)})

(def ^:private online-event
  (assoc future-event
         :type "online"
         :join-url "https://meet.galt.network/room/alpha"))

(def ^:private ended-event
  (assoc future-event
         :start-time (jt/local-date-time 2026 12 9 18 0)
         :end-time (jt/local-date-time 2026 12 9 20 0)))

(defn- stub-event-repo
  [saved & {:keys [existing updated]}]
  (reify EventRepository
    (add-event [_ event] (reset! saved event) event)
    (get-event [_ id] (when (and existing (= id (:id existing))) existing))
    (update-event [_ _ attrs]
      (when updated (reset! updated attrs))
      (merge existing attrs))
    (delete-event [_ _] nil)
    (save-rsvp [_ _] nil)
    (cancel-rsvp [_ _ _] nil)
    (find-rsvp [_ _ _] nil)
    (count-going [_ _] 0)
    (list-events [_ _] [])))

(defn- rsvp-repo
  [{:keys [event going-count rsvp saved canceled]}]
  (reify EventRepository
    (add-event [_ event] event)
    (get-event [_ id] (when (= id (:id event)) event))
    (update-event [_ _ _] nil)
    (delete-event [_ _] nil)
    (save-rsvp [_ rsvp]
      (when saved (reset! saved rsvp))
      rsvp)
    (cancel-rsvp [_ event-id user-id]
      (when canceled (reset! canceled [event-id user-id])))
    (find-rsvp [_ event-id user-id]
      (when (and rsvp
                 (= event-id (:event-id rsvp))
                 (= user-id (:user-id rsvp)))
        rsvp))
    (count-going [_ _] (or going-count 0))
    (list-events [_ _] [])))

(defn- stub-location-repo
  [& {:keys [countries locations cities]}]
  (reify lr/LocationRepository
    (all-countries [_]
      (or countries [{:code "EE" :emoji "🇪🇪" :name "Estonia" :latitude 58.5953 :longitude 25.0136}]))
    (find-country-by-code [_ code]
      (first (filter #(= code (:code %))
                     (or countries [{:code "EE" :emoji "🇪🇪" :name "Estonia" :latitude 58.5953 :longitude 25.0136}]))))
    (find-city-by-id [_ id]
      (first (filter #(= id (:id %)) (or cities []))))
    (find-location-by-id [_ id]
      (get locations id))
    (add-location [_ loc] (assoc loc :id 7))
    (update-location [_ id loc] (assoc loc :id id))))

(defn- stub-group-repo
  [& {:keys [member-groups groups-by-id]}]
  (reify gr/GroupRepository
    (find-groups-by-user [_ _] (or member-groups []))
    (find-group-by-id [_ id] (get groups-by-id id))))

(defn- stub-user-repo
  [users-by-id]
  (reify ur/UserRepository
    (find-user-by-id [_ id] (get users-by-id id))))

(defn- text
  [body]
  (str/replace body "&apos;" "'"))

(defn- unwrap-layout
  [model-or-content & _]
  (if (map? model-or-content)
    (:content model-or-content)
    model-or-content))

(defn- link-for-route
  [route & [params]]
  (case route
    :events "/events"
    :events/new "/events/new"
    :events/by-id (str "/events/" (:id params))
    :events/edit (str "/events/" (:id params) "/edit")
    :events/rsvp (str "/events/" (:id params) "/rsvp")
    :groups/by-id (str "/groups/" (:id params))
    :users/by-id (str "/users/" (:id params))
    :connect "/connect"
    :comments (str "/" (:entity-type params) "/" (:entity-id params) "/comments")
    (str "/" (name route))))

(defn- handler-deps
  [repo & {:keys [location-repo group-repo user-repo]}]
  {:render web-helpers/render-html
   :layout unwrap-layout
   :event-repo repo
   :location-repo (or location-repo (stub-location-repo))
   :group-repo (or group-repo (stub-group-repo))
   :user-repo (or user-repo (stub-user-repo {user-id {:id user-id :name "Creator" :avatar "public/avatar.png"}}))
   :asset-url (fn [k] (when (seq k) (str "/files/" k)))
   :clock (constantly fixed-now)
   :link-for-route link-for-route})

(defn- show
  [repo session & opts]
  (let [handler (partial handlers/show-event (apply handler-deps repo opts))]
    (handler (cond-> (assoc (mock/request :get (str "/events/" event-id))
                            :path-params {:id (str event-id)})
               session (assoc :session session)))))

(defn- rsvp-handler
  [repo method]
  (-> (case method
        :post (partial handlers/set-rsvp (handler-deps repo))
        :delete (partial handlers/cancel-rsvp (handler-deps repo)))
      wrap-keyword-params
      wrap-params))

(defn- rsvp-request
  [repo method params session]
  (let [request (cond-> (assoc (mock/request (if (= :delete method) :delete :post)
                                             (str "/events/" event-id "/rsvp")
                                             params)
                               :path-params {:id (str event-id)})
                  session (assoc :session session))]
    ((rsvp-handler repo method) request)))

(defn- stored-rsvp
  [companions]
  {:event-id event-id
   :user-id user-id
   :companions companions})

(defn- asset-key-fn []
  (:asset-key (asset-stores/new-file-storage {:type :disk
                                              :root-url "http://localhost:8081"})))

(defn- post-event
  [params & {:keys [member-groups]}]
  (let [saved (atom nil)
        locations (atom [])
        repo (stub-event-repo saved)
        deps {:render web-helpers/render-html
              :layout unwrap-layout
              :gen-uuid (constantly event-id)
              :asset-key (asset-key-fn)
              :asset-url (fn [k] (when (seq k) (str "/files/" k)))
              :location-repo (stub-location-repo)
              :group-repo (stub-group-repo :member-groups member-groups)
              :link-for-route link-for-route
              :add-event-use-case (partial add-event/add-event-use-case
                                           {:add-event (partial er/add-event repo)
                                            :add-location (fn [location]
                                                            (swap! locations conj location)
                                                            {:id 7})})
              :event-repo repo}
        handler (-> (partial handlers/create deps)
                    wrap-keyword-params
                    wrap-params)]
    {:response (handler (assoc (mock/request :post "/events" params)
                               :session {:user-id user-id}))
     :event @saved
     :locations @locations}))

(defn- saved-event [params]
  (:event (post-event params)))

(deftest a-blank-publish-at-stores-nil-for-immediate-publication
  (let [event (saved-event {"name" "Meetup"
                            "description" "Talk"
                            "start-time" "2026-11-01T18:00"
                            "publish-at" ""})]
    (is (contains? event :publish-at))
    (is (nil? (:publish-at event)))))

(deftest a-blank-end-time-stays-empty
  (let [event (saved-event {"name" "Meetup"
                            "description" "Talk"
                            "start-time" "2026-11-01T18:00"
                            "end-time" ""})]
    (is (nil? (:end-time event)))))

(deftest a-publish-at-from-the-form-is-parsed
  (let [event (saved-event {"name" "Meetup"
                            "description" "Talk"
                            "start-time" "2026-11-01T18:00"
                            "publish-at" "2026-11-01T09:30"})]
    (is (= (jt/local-date-time 2026 11 1 9 30) (:publish-at event)))))

(deftest creating-an-event-redirects-to-the-event-page
  (let [response (:response (post-event {"name" "Meetup"
                                         "description" "Talk"
                                         "start-time" "2026-11-01T18:00"}))]
    (is (= 303 (:status response)))
    (is (= (str "/events/" event-id) (get-in response [:headers "Location"])))))

(deftest creating-an-event-validates-required-and-online-fields
  (testing "missing description returns 400 and preserves name"
    (let [{:keys [response event]} (post-event {"name" "Keep Me"
                                                "description" ""
                                                "start-time" "2026-11-01T18:00"})]
      (is (= 400 (:status response)))
      (is (nil? event))
      (is (str/includes? (:body response) "Description is required"))
      (is (str/includes? (:body response) "Keep Me"))))

  (testing "online event without join-url is rejected"
    (let [{:keys [response event]} (post-event {"name" "Call"
                                                "description" "Agenda"
                                                "type" "online"
                                                "start-time" "2026-11-01T18:00"
                                                "join-url" ""})]
      (is (= 400 (:status response)))
      (is (nil? event))
      (is (str/includes? (:body response) "Join link is required"))))

  (testing "non-member group is rejected"
    (let [{:keys [response event]} (post-event {"name" "Call"
                                                "description" "Agenda"
                                                "start-time" "2026-11-01T18:00"
                                                "group-id" (str other-group-id)}
                                               :member-groups [{:id group-id :name "My Group"}])]
      (is (= 400 (:status response)))
      (is (nil? event))
      (is (str/includes? (:body response) "member of the selected group")))))

(deftest creating-an-event-with-a-member-group-saves-group-id
  (let [{:keys [response event]} (post-event {"name" "Salon"
                                              "description" "Agenda"
                                              "start-time" "2026-11-01T18:00"
                                              "group-id" (str group-id)}
                                             :member-groups [{:id group-id :name "My Group"}])]
    (is (= 303 (:status response)))
    (is (= group-id (:group-id event)))))

(defn- new-event-page []
  (let [deps {:render web-helpers/render-html
              :layout unwrap-layout
              :asset-url (fn [k] (when (seq k) (str "/files/" k)))
              :link-for-route link-for-route
              :group-repo (stub-group-repo :member-groups [{:id group-id :name "Tallinn Circle"}])
              :location-repo (stub-location-repo)}]
    (handlers/new-event deps {:session {:user-id user-id}})))

(deftest the-new-event-form-uploads-a-picture-and-shows-default-preview
  (let [body (:body (new-event-page))]
    (is (str/includes? body "enctype=\"multipart/form-data\""))
    (is (str/includes? body "name=\"uploaded-file\""))
    (is (str/includes? body "/files?module=events&amp;as=eventPictureUrl"))
    (is (str/includes? body "/assets/images/default-event-picture.png"))
    (is (str/includes? body "Tallinn Circle"))))

(deftest the-new-event-form-toggles-live-location-and-online-join-url
  (let [body (:body (new-event-page))]
    (is (str/includes? body "Event Format"))
    (is (str/includes? body "Estonia"))
    (is (str/includes? body "name=\"location-name\""))
    (is (str/includes? body "name=\"join-url\""))
    (is (str/includes? body "event-edit-map"))
    (is (str/includes? body "data-show=\"$eventType === &apos;live&apos;\""))
    (is (str/includes? body "data-show=\"$eventType === &apos;online&apos;\""))))

(deftest a-picture-is-stored-as-an-asset-key
  (let [event (saved-event {"name" "Meetup"
                            "description" "Talk"
                            "start-time" "2026-11-01T18:00"
                            "uploaded-url" "http://localhost:8081/files/public/abc.png"})]
    (is (= "public/abc.png" (:picture event)))))

(deftest an-event-without-a-picture-has-no-picture-key
  (is (nil? (:picture (saved-event {"name" "Meetup"
                                    "description" "Talk"
                                    "start-time" "2026-11-01T18:00"})))))

(deftest a-live-event-without-a-location-still-saves
  (let [{:keys [event locations]} (post-event {"name" "Meetup"
                                               "description" "Talk"
                                               "start-time" "2026-11-01T18:00"
                                               "type" "live"})]
    (is (nil? (:location-id event)))
    (is (empty? locations))))

(deftest an-online-event-has-no-location-and-saves-join-url
  (let [{:keys [event locations]} (post-event {"name" "Meetup"
                                               "description" "Talk"
                                               "start-time" "2026-11-01T18:00"
                                               "type" "online"
                                               "join-url" "https://meet.galt.network/room/1"
                                               "location-name" "Tartu"
                                               "latitude" "58.38"
                                               "longitude" "26.72"})]
    (is (nil? (:location-id event)))
    (is (= "https://meet.galt.network/room/1" (:join-url event)))
    (is (empty? locations))))

(deftest a-live-event-with-a-location-creates-it
  (let [{:keys [event locations]} (post-event {"name" "Meetup"
                                               "description" "Talk"
                                               "start-time" "2026-11-01T18:00"
                                               "type" "live"
                                               "location-name" "Tartu"
                                               "latitude" "58.38"
                                               "longitude" "26.72"
                                               "country-code" "EE"
                                               "city-id" "1"})]
    (is (= 7 (:location-id event)))
    (is (= [{:name "Tartu"
             :latitude 58.38
             :longitude 26.72
             :country-code "EE"
             :city-id 1}]
           locations))))

(deftest a-live-event-with-only-country-resolves-country-location
  (let [{:keys [event locations]} (post-event {"name" "Meetup"
                                               "description" "Talk"
                                               "start-time" "2026-11-01T18:00"
                                               "type" "live"
                                               "country-code" "EE"})]
    (is (= 7 (:location-id event)))
    (is (= [{:name "Estonia"
             :latitude 58.5953
             :longitude 25.0136
             :country-code "EE"
             :city-id nil}]
           locations))))

(deftest event-edit-mounts-the-shared-location-picker
  (let [existing (assoc future-event :location-id 10)
        repo (stub-event-repo (atom nil) :existing existing)
        deps (assoc (handler-deps repo
                                  :location-repo (stub-location-repo
                                                  :locations {10 {:id 10 :name "Tallinn"
                                                                  :country-code "EE" :city-id 42
                                                                  :latitude 59.437 :longitude 24.7536}}))
                    :update-event-use-case (partial update-event/update-event-use-case
                                                    {:get-event (partial er/get-event repo)
                                                     :update-event (partial er/update-event repo)
                                                     :add-location (constantly {:id 11})
                                                     :update-location (fn [id loc] (assoc loc :id id))}))
        {:keys [status body]} (handlers/edit-event deps {:path-params {:id (str event-id)}
                                                         :session {:user-id user-id}})]
    (is (= 200 status))
    (is (str/includes? body "window.GaltLocationMap"))
    (is (str/includes? body "id=\"event-edit-map\""))
    (is (str/includes? body "Clear location"))
    (is (str/includes? body "data-on:input__debounce.400ms"))
    (is (str/includes? body "name=\"city-id\""))
    (is (str/includes? body "59.4370, 24.7536"))
    (is (not (str/includes? body "Your location is shown with your name")))))

(deftest event-edit-loads-leaflet-2-and-the-shared-map-module
  (let [captured (atom nil)
        existing (assoc future-event :location-id 10)
        repo (stub-event-repo (atom nil) :existing existing)
        deps (assoc (handler-deps repo
                                  :location-repo (stub-location-repo
                                                  :locations {10 {:id 10 :name "Tallinn" :country-code "EE"
                                                                  :latitude 59.437 :longitude 24.7536}}))
                    :layout (fn [model & _] (reset! captured model) (:content model))
                    :update-event-use-case (partial update-event/update-event-use-case
                                                    {:get-event (partial er/get-event repo)
                                                     :update-event (partial er/update-event repo)
                                                     :add-location (constantly {:id 11})
                                                     :update-location (fn [id loc] (assoc loc :id id))}))]
    (handlers/edit-event deps {:path-params {:id (str event-id)}
                               :session {:user-id user-id}})
    (let [tags (web-helpers/render-html (into [:div] (:head-tags @captured)))]
      (is (str/includes? tags "leaflet@2.0.0-beta.6/dist/leaflet.css"))
      (is (str/includes? tags "<script type=\"importmap\">"))
      (is (str/includes? tags "leaflet@2.0.0-beta.6/dist/leaflet.js"))
      (is (str/includes? tags "/assets/js/location-map.js"))
      (is (not (str/includes? tags "scittle"))))))

(deftest event-edit-keeps-the-location-section-hidden-for-online-events
  (let [existing online-event
        repo (stub-event-repo (atom nil) :existing existing)
        deps (assoc (handler-deps repo)
                    :update-event-use-case (partial update-event/update-event-use-case
                                                    {:get-event (partial er/get-event repo)
                                                     :update-event (partial er/update-event repo)
                                                     :add-location (constantly {:id 11})
                                                     :update-location (fn [id loc] (assoc loc :id id))}))
        {:keys [status body]} (handlers/edit-event deps {:path-params {:id (str event-id)}
                                                         :session {:user-id user-id}})]
    (is (= 200 status))
    (is (str/includes? body "data-show=\"$eventType === &apos;live&apos;\""))
    (is (str/includes? body "&quot;eventType&quot;:&quot;online&quot;"))))

(defn- update-live-event
  [existing location-params]
  (let [updated (atom nil)
        locations (atom [])
        repo (stub-event-repo (atom nil) :existing existing :updated updated)
        deps (assoc (handler-deps repo)
                    :update-event-use-case (partial update-event/update-event-use-case
                                                    {:get-event (partial er/get-event repo)
                                                     :update-event (partial er/update-event repo)
                                                     :add-location (fn [location]
                                                                     (swap! locations conj [:add location])
                                                                     {:id 11})
                                                     :update-location (fn [id location]
                                                                        (swap! locations conj [:update id location])
                                                                        (assoc location :id id))}))
        handler (-> (partial handlers/update-event deps)
                    wrap-keyword-params
                    wrap-params)
        response (handler (-> (mock/request :put (str "/events/" event-id)
                                            (merge {"name" "Meetup"
                                                    "description" "Talk"
                                                    "type" "live"
                                                    "start-time" "2026-12-12T19:00"}
                                                   location-params))
                               (assoc :path-params {:id (str event-id)}
                                      :session {:user-id user-id})))]
    {:response response
     :updated @updated
     :locations @locations}))

(deftest refining-a-live-event-location-updates-the-existing-location
  (let [{:keys [response updated locations]}
        (update-live-event (assoc future-event :location-id 10)
                           {"country-code" "EE"
                            "city-id" "42"
                            "location-name" "Old Town"
                            "latitude" "59.437"
                            "longitude" "24.7536"})]
    (is (= 303 (:status response)))
    (is (= 10 (:location-id updated)))
    (is (= [[:update 10 {:name "Old Town"
                         :latitude 59.437
                         :longitude 24.7536
                         :country-code "EE"
                         :city-id 42}]]
           locations))))

(deftest clearing-a-live-event-location-saves-no-location-row
  (let [{:keys [response updated locations]}
        (update-live-event (assoc future-event :location-id 10)
                           {"country-code" ""
                            "city-id" ""
                            "location-name" ""
                            "latitude" ""
                            "longitude" ""})]
    (is (= 303 (:status response)))
    (is (nil? (:location-id updated)))
    (is (empty? locations))))

(deftest edit-event-is-creator-only-and-prefills-existing-values
  (let [existing (assoc future-event
                        :group-id other-group-id
                        :location-id 10
                        :publish-at (jt/local-date-time 2026 12 10 15 30))
        repo (stub-event-repo (atom nil) :existing existing)
        deps (assoc (handler-deps repo
                                  :location-repo (stub-location-repo
                                                  :locations {10 {:id 10 :name "Tallinn" :country-code "EE"
                                                                  :city-id 42 :latitude 59.437 :longitude 24.7536}})
                                  :group-repo (stub-group-repo
                                               :member-groups [{:id group-id :name "Current Group"}]
                                               :groups-by-id {other-group-id {:id other-group-id :name "Former Group"}}))
                    :update-event-use-case (partial update-event/update-event-use-case
                                                    {:get-event (partial er/get-event repo)
                                                     :update-event (partial er/update-event repo)
                                                     :add-location (constantly {:id 11})
                                                     :update-location (fn [id loc] (assoc loc :id id))}))]
    (testing "non-creator gets 403"
      (let [resp (handlers/edit-event deps {:path-params {:id (str event-id)}
                                            :session {:user-id other-user-id}})]
        (is (= 403 (:status resp)))))

    (testing "creator sees prefilled form including former attached group and publish-at"
      (let [{:keys [status body]} (handlers/edit-event deps {:path-params {:id (str event-id)}
                                                             :session {:user-id user-id}})]
        (is (= 200 status))
        (is (str/includes? body "Edit Event"))
        (is (str/includes? body "Former Group"))
        (is (str/includes? body "2026-12-10T15:30"))
        (is (str/includes? body "Tallinn"))
        (is (str/includes? body "name=\"_method\" type=\"hidden\" value=\"PUT\""))))))

(deftest updating-an-event-persists-changes-and-redirects
  (let [updated (atom nil)
        existing (assoc future-event :location-id 10)
        repo (stub-event-repo (atom nil) :existing existing :updated updated)
        deps (assoc (handler-deps repo)
                    :asset-key (asset-key-fn)
                    :update-event-use-case (partial update-event/update-event-use-case
                                                    {:get-event (partial er/get-event repo)
                                                     :update-event (partial er/update-event repo)
                                                     :add-location (constantly {:id 11})
                                                     :update-location (fn [id loc] (assoc loc :id id))}))
        handler (-> (partial handlers/update-event deps)
                    wrap-keyword-params
                    wrap-params)
        resp (handler (-> (mock/request :put (str "/events/" event-id)
                                        {"name" "Renamed"
                                         "description" "Updated description"
                                         "type" "online"
                                         "join-url" "https://meet.example/new"
                                         "start-time" "2026-12-12T19:00"
                                         "publish-at" ""})
                          (assoc :path-params {:id (str event-id)}
                                 :session {:user-id user-id})))]
    (is (= 303 (:status resp)))
    (is (= (str "/events/" event-id) (get-in resp [:headers "Location"])))
    (is (= "Renamed" (:name @updated)))
    (is (= "online" (:type @updated)))
    (is (= "https://meet.example/new" (:join-url @updated)))
    (is (nil? (:location-id @updated)))
    (is (nil? (:publish-at @updated)))))

(deftest show-event-renders-host-default-picture-edit-button-and-visibility
  (testing "personal event shows creator host, default picture, and Edit Event only for creator"
    (let [{:keys [status body]} (show (rsvp-repo {:event future-event :going-count 3})
                                      {:user-id user-id})
          other-body (:body (show (rsvp-repo {:event future-event :going-count 3})
                                  {:user-id other-user-id}))]
      (is (= 200 status))
      (is (str/includes? body "/assets/images/default-event-picture.png"))
      (is (str/includes? body "Hosted by"))
      (is (str/includes? body "src=\"/files/public/avatar.png\""))
      (is (str/includes? body "Creator"))
      (is (str/includes? body (str "/users/" user-id)))
      (is (str/includes? body (str "/events/" event-id "/edit")))
      (is (str/includes? body "Edit Event"))
      (is (not (str/includes? other-body "Edit Event")))))

  (testing "group event shows group as host"
    (let [event-with-group (assoc future-event :group-id group-id)
          {:keys [body]} (show (rsvp-repo {:event event-with-group :going-count 1})
                               nil
                               :group-repo (stub-group-repo
                                            :groups-by-id {group-id {:id group-id :name "Freedom Guild"}}))]
      (is (str/includes? body "Freedom Guild"))
      (is (str/includes? body (str "/groups/" group-id)))))

  (testing "user host without an avatar falls back to the default User avatar"
    (let [{:keys [status body]} (show (rsvp-repo {:event future-event :going-count 1})
                                      nil
                                      :user-repo (stub-user-repo
                                                  {user-id {:id user-id :name "No Avatar"}}))]
      (is (= 200 status))
      (is (str/includes? body "Hosted by"))
      (is (str/includes? body "src=\"/assets/images/default-user-avatar.png\""))))

  (testing "online join-url is visible only to logged-in users"
    (let [anon-body (:body (show (rsvp-repo {:event online-event}) nil))
          user-body (:body (show (rsvp-repo {:event online-event}) {:user-id other-user-id}))]
      (is (not (str/includes? anon-body "https://meet.galt.network/room/alpha")))
      (is (str/includes? anon-body "Log in to view the join link"))
      (is (str/includes? user-body "https://meet.galt.network/room/alpha"))
      (is (str/includes? user-body "target=\"_blank\""))))

  (testing "scheduled event returns 404 to non-creators and 200 with badge to creator"
    (let [scheduled (assoc future-event :publish-at (jt/plus fixed-now (jt/hours 4)))
          anon-resp (show (rsvp-repo {:event scheduled}) nil)
          creator-resp (show (rsvp-repo {:event scheduled}) {:user-id user-id})]
      (is (= 404 (:status anon-resp)))
      (is (= 200 (:status creator-resp)))
      (is (str/includes? (:body creator-resp) "Scheduled")))))

(deftest anonymous-visitors-see-the-going-count-without-an-rsvp-control
  (let [{:keys [status body]} (show (rsvp-repo {:event future-event
                                                :going-count 7})
                                    nil)]
    (is (= 200 status))
    (is (str/includes? body "7 going"))
    (is (not (str/includes? body "RSVP to Event")))
    (is (not (str/includes? body "rsvp-modal")))))

(deftest signed-in-users-see-the-rsvp-button-and-modal-controls
  (let [{:keys [status body]} (show (rsvp-repo {:event future-event
                                                :going-count 0})
                                    {:user-id other-user-id})]
    (is (= 200 status))
    (is (str/includes? body "0 going"))
    (is (str/includes? body "RSVP to Event"))
    (is (str/includes? body "rsvp-companions-slider"))
    (is (str/includes? body "Just me"))
    (is (str/includes? body "Me and 1 person"))
    (is (not (str/includes? body "Cancel RSVP")))))

(deftest a-going-user-sees-their-status-and-cancel-rsvp-in-the-modal
  (let [{:keys [body]} (show (rsvp-repo {:event future-event
                                         :going-count 4
                                         :rsvp (stored-rsvp 3)})
                             {:user-id user-id})]
    (is (str/includes? body "4 going"))
    (is (str/includes? body "Going (me + 3)"))
    (is (str/includes? body "value=\"3\""))
    (is (str/includes? body "Cancel RSVP"))
    (is (str/includes? body "name=\"_method\" type=\"hidden\" value=\"DELETE\""))))

(deftest the-rsvp-control-is-hidden-once-the-event-ended
  (let [{:keys [body]} (show (rsvp-repo {:event ended-event
                                         :going-count 2})
                             {:user-id user-id})]
    (is (str/includes? body "2 going"))
    (is (not (str/includes? body "RSVP to Event")))
    (is (not (str/includes? body "rsvp-modal")))))

(deftest an-event-without-an-end-time-ends-at-its-start
  (let [{:keys [body]} (show (rsvp-repo {:event (assoc future-event
                                                       :start-time (jt/minus fixed-now (jt/hours 1)))
                                         :going-count 1})
                             {:user-id user-id})]
    (is (str/includes? body "1 going"))
    (is (not (str/includes? body "RSVP to Event")))))

(deftest the-page-never-names-who-is-going
  (let [{:keys [body]} (show (rsvp-repo {:event future-event
                                         :going-count 1
                                         :rsvp {:event-id event-id :user-id other-user-id :companions 0}})
                             {:user-id other-user-id})]
    (is (not (str/includes? body (str other-user-id))))
    (is (not (str/includes? body "Alice")))))

(deftest setting-an-rsvp-stores-the-event-the-user-and-the-companions
  (let [saved (atom nil)
        response (rsvp-request (rsvp-repo {:event future-event
                                           :saved saved})
                               :post
                               {"companions" "2"}
                               {:user-id user-id})]
    (is (= 303 (:status response)))
    (is (= (str "/events/" event-id)
           (get-in response [:headers "Location"])))
    (is (= (stored-rsvp 2) @saved))))

(deftest changing-the-companions-updates-the-rsvp
  (let [saved (atom nil)
        response (rsvp-request (rsvp-repo {:event future-event
                                           :rsvp (stored-rsvp 1)
                                           :saved saved})
                               :post
                               {"companions" "5"}
                               {:user-id user-id})]
    (is (= 303 (:status response)))
    (is (= 5 (:companions @saved)))))

(deftest posting-the-same-companions-keeps-the-rsvp-saved
  (let [saved (atom nil)
        canceled (atom nil)
        response (rsvp-request (rsvp-repo {:event future-event
                                           :rsvp (stored-rsvp 3)
                                           :saved saved
                                           :canceled canceled})
                               :post
                               {"companions" "3"}
                               {:user-id user-id})]
    (is (= 303 (:status response)))
    (is (= (stored-rsvp 3) @saved))
    (is (nil? @canceled))))

(deftest canceling-the-rsvp-deletes-it
  (let [canceled (atom nil)
        response (rsvp-request (rsvp-repo {:event future-event
                                           :canceled canceled})
                               :delete
                               {}
                               {:user-id user-id})]
    (is (= 303 (:status response)))
    (is (= (str "/events/" event-id)
           (get-in response [:headers "Location"])))
    (is (= [event-id user-id] @canceled))))

(deftest a-form-post-with-the-method-override-cancels-the-rsvp
  (let [canceled (atom nil)
        handler (-> (partial handlers/cancel-rsvp
                             (handler-deps (rsvp-repo {:event future-event
                                                       :canceled canceled})))
                    middleware/wrap-method-override
                    wrap-keyword-params
                    wrap-params)
        response (handler (-> (mock/request :post
                                            (str "/events/" event-id "/rsvp")
                                            {"_method" "DELETE"})
                              (assoc :path-params {:id (str event-id)})
                              (assoc :session {:user-id user-id})))]
    (is (= 303 (:status response)))
    (is (= [event-id user-id] @canceled))))

(deftest invalid-companions-are-rejected-and-nothing-is-stored
  (doseq [companions ["" "-1" "10" "1.5" "abc" nil]]
    (let [saved (atom nil)
          response (rsvp-request (rsvp-repo {:event future-event
                                             :saved saved})
                                 :post
                                 (cond-> {} companions (assoc "companions" companions))
                                 {:user-id user-id})]
      (is (= 400 (:status response)) (pr-str companions))
      (is (str/includes? (:body response) "whole number") (pr-str companions))
      (is (nil? @saved) (pr-str companions)))))

(deftest a-malformed-companions-value-is-rejected
  (let [saved (atom nil)
        handler (partial handlers/set-rsvp (handler-deps (rsvp-repo {:event future-event
                                                                    :saved saved})))
        response (handler (-> (mock/request :post (str "/events/" event-id "/rsvp"))
                              (assoc :path-params {:id (str event-id)}
                                     :params {:companions ["3"]}
                                     :session {:user-id user-id})))]
    (is (= 400 (:status response)))
    (is (str/includes? (:body response) "whole number"))
    (is (nil? @saved))))

(deftest a-missing-event-rejects-an-rsvp
  (let [saved (atom nil)
        response (rsvp-request (rsvp-repo {:saved saved})
                               :post
                               {"companions" "2"}
                               {:user-id user-id})]
    (is (= 404 (:status response)))
    (is (str/includes? (:body response) "not found"))
    (is (nil? @saved))))

(deftest an-ended-event-rejects-an-rsvp
  (let [saved (atom nil)
        response (rsvp-request (rsvp-repo {:event ended-event
                                           :saved saved})
                               :post
                               {"companions" "2"}
                               {:user-id user-id})]
    (is (= 400 (:status response)))
    (is (str/includes? (:body response) "ended"))
    (is (nil? @saved))))

(deftest an-ended-event-rejects-a-cancellation
  (let [canceled (atom nil)
        response (rsvp-request (rsvp-repo {:event ended-event
                                           :canceled canceled})
                               :delete
                               {}
                               {:user-id user-id})]
    (is (= 400 (:status response)))
    (is (str/includes? (:body response) "ended"))
    (is (nil? @canceled))))

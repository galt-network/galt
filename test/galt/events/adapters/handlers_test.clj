(ns galt.events.adapters.handlers-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is]]
   [galt.core.infrastructure.asset-stores :as asset-stores]
   [galt.core.infrastructure.web.helpers :as web-helpers]
   [galt.core.infrastructure.web.middleware :as middleware]
   [galt.events.adapters.handlers :as handlers]
   [galt.events.domain.event-repository :as er :refer [EventRepository]]
   [galt.events.domain.use-cases.add-event :as add-event]
   [galt.locations.domain.location-repository :as lr]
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

(def ^:private future-event
  {:id event-id
   :name "Meetup"
   :description "Talk"
   :start-time (jt/local-date-time 2026 12 11 18 0)})

(def ^:private ended-event
  (assoc future-event
         :start-time (jt/local-date-time 2026 12 9 18 0)
         :end-time (jt/local-date-time 2026 12 9 20 0)))

(defn- stub-event-repo [saved]
  (reify EventRepository
    (add-event [_ event] (reset! saved event) event)
    (get-event [_ _] nil)
    (update-event [_ _ _] nil)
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

(defn- text
  [body]
  (str/replace body "&apos;" "'"))

(defn- shows-going?
  [body companions]
  (str/includes? body (str "<strong>" companions "</strong> going")))

(defn- handler-deps
  [repo]
  {:render web-helpers/render-html
   :layout identity
   :content identity
   :event-repo repo
   :clock (constantly fixed-now)
   :link-for-route (fn [route & [params]]
                     (case route
                       :events/by-id (str "/events/" (:id params))
                       :events/rsvp (str "/events/" (:id params) "/rsvp")
                       :comments "/comments"
                       (str "/" (name route))))})

(defn- show
  [repo session]
  (let [handler (partial handlers/show-event (handler-deps repo))]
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

(defn- post-event [params]
  (let [saved (atom nil)
        locations (atom [])
        repo (stub-event-repo saved)
        deps {:render identity
              :layout identity
              :gen-uuid (constantly #uuid "01900000-0000-7000-8000-000000000001")
              :asset-key (asset-key-fn)
              :add-event-use-case (partial add-event/add-event-use-case
                                           {:add-event (partial er/add-event repo)
                                            :add-location (fn [location]
                                                            (swap! locations conj location)
                                                            {:id 7})})
              :event-repo repo}
        handler (-> (partial handlers/create deps)
                    wrap-keyword-params
                    wrap-params)]
    {:response (handler (mock/request :post "/events" params))
     :event @saved
     :locations @locations}))

(defn- saved-event [params]
  (:event (post-event params)))

(deftest a-blank-publish-at-is-left-to-the-database
  (let [event (saved-event {"name" "Meetup"
                            "description" "Talk"
                            "start-time" "2026-11-01T18:00"
                            "publish-at" ""})]
    (is (not (contains? event :publish-at)))))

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

(deftest creating-an-event-responds-created
  (is (= 201 (:status (:response (post-event {"name" "Meetup"
                                              "description" "Talk"
                                              "start-time" "2026-11-01T18:00"}))))))

(defn- new-event-page []
  (let [deps {:render web-helpers/render-html
              :layout (fn [model-or-content]
                        (if (map? model-or-content)
                          (:content model-or-content)
                          model-or-content))
              :location-repo (reify lr/LocationRepository
                               (all-countries [_] [{:code "EE"
                                                    :emoji "🇪🇪"
                                                    :name "Estonia"}]))}]
    (handlers/new-event deps {})))

(deftest the-new-event-form-uploads-a-picture
  (let [body (:body (new-event-page))]
    (is (str/includes? body "enctype=\"multipart/form-data\""))
    (is (str/includes? body "name=\"uploaded-file\""))
    (is (str/includes? body "@post(&apos;/files&apos;"))
    (is (str/includes? body "data-attr:src=\"$uploaded-url\""))))

(deftest the-new-event-form-asks-for-a-location-only-for-live-events
  (let [body (:body (new-event-page))]
    (is (str/includes? body "Estonia"))
    (is (str/includes? body "name=\"location-name\""))
    (is (str/includes? body "data-show=\"$type === &apos;live&apos;\""))
    (is (str/includes? body "data-attr:disabled=\"$type !== &apos;live&apos;\""))))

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

(deftest an-online-event-has-no-location
  (let [{:keys [event locations]} (post-event {"name" "Meetup"
                                               "description" "Talk"
                                               "start-time" "2026-11-01T18:00"
                                               "type" "online"
                                               "location-name" "Tartu"
                                               "latitude" "58.38"
                                               "longitude" "26.72"})]
    (is (nil? (:location-id event)))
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

(deftest anonymous-visitors-see-the-going-count-without-an-rsvp-control
  (let [{:keys [status body]} (show (rsvp-repo {:event future-event
                                                :going-count 7})
                                    nil)]
    (is (= 200 status))
    (is (shows-going? body 7))
    (is (not (str/includes? (text body) "I'm going")))
    (is (not (str/includes? body "name=\"companions\"")))))

(deftest signed-in-users-see-the-companions-choice-and-going-button
  (let [{:keys [status body]} (show (rsvp-repo {:event future-event
                                                :going-count 0})
                                    {:user-id user-id})]
    (is (= 200 status))
    (is (shows-going? body 0))
    (is (str/includes? (text body) "I'm going"))
    (is (str/includes? body "name=\"companions\""))
    (doseq [n (range 10)]
      (is (str/includes? body (str "value=\"" n "\"")) (str "companions option " n)))))

(deftest a-going-user-sees-their-companions-and-a-cancel-control
  (let [{:keys [body]} (show (rsvp-repo {:event future-event
                                         :going-count 4
                                         :rsvp (stored-rsvp 3)})
                             {:user-id user-id})]
    (is (shows-going? body 4))
    (is (re-find #"(?s)<option[^>]*selected[^>]*value=\"3\"" body))
    (is (str/includes? body "Cancel"))
    (is (str/includes? body "_method"))
    (is (str/includes? body "DELETE"))))

(deftest the-rsvp-control-is-hidden-once-the-event-ended
  (let [{:keys [body]} (show (rsvp-repo {:event ended-event
                                         :going-count 2})
                             {:user-id user-id})]
    (is (shows-going? body 2))
    (is (not (str/includes? (text body) "I'm going")))
    (is (not (str/includes? body "name=\"companions\"")))))

(deftest an-event-without-an-end-time-ends-at-its-start
  (let [{:keys [body]} (show (rsvp-repo {:event (assoc future-event
                                                       :start-time (jt/minus fixed-now (jt/hours 1)))
                                         :going-count 1})
                             {:user-id user-id})]
    (is (shows-going? body 1))
    (is (not (str/includes? (text body) "I'm going")))))

(deftest the-page-never-names-who-is-going
  (let [{:keys [body]} (show (rsvp-repo {:event future-event
                                         :going-count 1
                                         :rsvp (stored-rsvp 0)})
                             {:user-id user-id})]
    (is (not (str/includes? body (str user-id))))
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

(deftest anonymous-users-cannot-set-or-cancel-an-rsvp
  (let [saved (atom nil)
        canceled (atom nil)
        set-response (rsvp-request (rsvp-repo {:event future-event
                                               :saved saved})
                                   :post
                                   {"companions" "2"}
                                   nil)
        cancel-response (rsvp-request (rsvp-repo {:event future-event
                                                  :canceled canceled})
                                      :delete
                                      {}
                                      nil)]
    (is (= 302 (:status set-response)))
    (is (= 302 (:status cancel-response)))
    (is (str/starts-with? (get-in set-response [:headers "Location"]) "/login"))
    (is (str/starts-with? (get-in cancel-response [:headers "Location"]) "/login"))
    (is (nil? @saved))
    (is (nil? @canceled))))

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

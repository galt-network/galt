(ns galt.events.external.routes-test
  (:require
   [clojure.test :refer [deftest is]]
   [galt.core.infrastructure.web.helpers :as web-helpers]
   [galt.core.infrastructure.web.routes :as sut]
   [galt.events.domain.event-repository :refer [EventRepository]]
   [galt.events.domain.use-cases.update-event :as update-event]
   [galt.events.external.routes :as routes]
   [galt.locations.domain.location-repository :as lr]
   [java-time.api :as jt]
   [ring.middleware.session.memory :as memory]
   [ring.middleware.session.store :as ss]
   [ring.mock.request :as mock]))

(def ^:private fixed-now
  (jt/local-date-time 2026 12 10 12 0))

(def ^:private event-id
  #uuid "01900000-0000-7000-8000-000000000001")

(def ^:private user-id
  #uuid "01900000-0000-7000-8000-000000000002")

(def ^:private other-user-id
  #uuid "01900000-0000-7000-8000-000000000003")

(def ^:private event
  {:id event-id
   :name "Meetup"
   :description "Talk"
   :type "live"
   :author-id user-id
   :start-time (jt/local-date-time 2026 12 11 18 0)})

(defn- event-repo
  [{:keys [rsvp saved canceled updated]}]
  (reify EventRepository
    (add-event [_ event] event)
    (get-event [_ id] (when (= id event-id) event))
    (update-event [_ _ attrs]
      (when updated (reset! updated attrs))
      (merge event attrs))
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
    (count-going [_ _] 0)
    (list-events [_ _] [])))

(defn- deps
  [repo]
  {:with-new-layout (fn [d handler] (fn [req] (handler d req)))
   :render web-helpers/render-html
   :layout (fn [x & _] (if (map? x) (:content x) x))
   :event-repo repo
   :location-repo (reify lr/LocationRepository
                    (all-countries [_] [])
                    (find-location-by-id [_ _] nil))
   :asset-key identity
   :asset-url identity
   :clock (constantly fixed-now)
   :update-event-use-case (partial update-event/update-event-use-case
                                   {:get-event (fn [id] (.get-event repo id))
                                    :update-event (fn [id attrs] (.update-event repo id attrs))
                                    :add-location (constantly {:id 1})
                                    :update-location (fn [id loc] (assoc loc :id id))})
   :link-for-route (fn [route & [params]]
                     (case route
                       :events "/events"
                       :events/by-id (str "/events/" (:id params))
                       :events/edit (str "/events/" (:id params) "/edit")
                       :events/rsvp (str "/events/" (:id params) "/rsvp")
                       :connect "/connect"
                       (str "/" (name route))))})

(defn- request
  [repo method path params session-user-id]
  (let [store (memory/memory-store)]
    (when session-user-id
      (ss/write-session store "test-session" {:user-id session-user-id}))
    (let [handler (sut/handler store
                               (routes/router (deps repo))
                               {:find-user-by-id (fn [id] {:id id :admin false})})]
      (handler (cond-> (mock/request method path params)
                 session-user-id (assoc-in [:cookies "ring-session"] {:value "test-session"}))))))

(defn- signed-in-rsvp-request
  [repo method params]
  (request repo method (str "/events/" event-id "/rsvp") params user-id))

(deftest posting-to-the-rsvp-route-saves-an-rsvp
  (let [saved (atom nil)
        response (signed-in-rsvp-request (event-repo {:saved saved})
                                         :post
                                         {"companions" "2"})]
    (is (= 303 (:status response)))
    (is (= {:event-id event-id :user-id user-id :companions 2} @saved))))

(deftest a-method-override-post-to-the-rsvp-route-cancels
  (let [canceled (atom nil)
        response (signed-in-rsvp-request (event-repo {:canceled canceled})
                                         :post
                                         {"_method" "DELETE"})]
    (is (= 303 (:status response)))
    (is (= [event-id user-id] @canceled))))

(deftest posting-the-same-companions-again-keeps-the-rsvp
  (let [saved (atom nil)
        canceled (atom nil)
        response (signed-in-rsvp-request (event-repo {:rsvp {:event-id event-id
                                                             :user-id user-id
                                                             :companions 2}
                                                      :saved saved
                                                      :canceled canceled})
                                         :post
                                         {"companions" "2"})]
    (is (= 303 (:status response)))
    (is (= {:event-id event-id :user-id user-id :companions 2} @saved))
    (is (nil? @canceled))))

(deftest anonymous-requests-to-the-rsvp-route-are-rejected
  (let [saved (atom nil)
        canceled (atom nil)]
    (doseq [[method params] [[:post {"companions" "2"}]
                             [:delete {}]]]
      (let [response (request (event-repo {:saved saved :canceled canceled})
                              method
                              (str "/events/" event-id "/rsvp")
                              params
                              nil)]
        (is (= 302 (:status response)))
        (is (re-find #"^/login" (get-in response [:headers "Location"])))))
    (is (nil? @saved))
    (is (nil? @canceled))))

(deftest edit-and-update-routes-require-login-and-creator
  (let [updated (atom nil)
        repo (event-repo {:updated updated})]
    (is (= 302 (:status (request repo :get (str "/events/" event-id "/edit") {} nil))))
    (is (= 403 (:status (request repo :get (str "/events/" event-id "/edit") {} other-user-id))))
    (is (= 200 (:status (request repo :get (str "/events/" event-id "/edit") {} user-id))))

    (let [resp (request repo :post (str "/events/" event-id)
                        {"_method" "PUT"
                         "name" "Updated Meetup"
                         "description" "Updated talk"
                         "type" "live"
                         "start-time" "2026-12-12T18:00"}
                        user-id)]
      (is (= 303 (:status resp)))
      (is (= "Updated Meetup" (:name @updated))))))

(deftest get-events-is-not-handled
  (is (= 405 (:status (request (event-repo {}) :get "/events" {} nil)))))

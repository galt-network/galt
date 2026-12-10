(ns galt.events.external.routes-test
  (:require
   [clojure.test :refer [deftest is]]
   [galt.core.infrastructure.web.routes :as sut]
   [galt.events.domain.event-repository :refer [EventRepository]]
   [galt.events.external.routes :as routes]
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

(def ^:private event
  {:id event-id
   :name "Meetup"
   :description "Talk"
   :start-time (jt/local-date-time 2026 12 11 18 0)})

(defn- event-repo
  [{:keys [rsvp saved canceled]}]
  (reify EventRepository
    (add-event [_ event] event)
    (get-event [_ id] (when (= id event-id) event))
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
    (count-going [_ _] 0)
    (list-events [_ _] [])))

(defn- deps
  [repo]
  {:with-layout (fn [deps handler] (fn [req] (handler deps req)))
   :event-repo repo
   :clock (constantly fixed-now)
   :link-for-route (fn [route & [params]]
                     (case route
                       :events/by-id (str "/events/" (:id params))
                       :events/rsvp (str "/events/" (:id params) "/rsvp")
                       (str "/" (name route))))})

(defn- request
  [repo method path params session]
  (let [handler (sut/handler (memory/memory-store)
                             (routes/router (deps repo))
                             {:find-user-by-id (constantly {:id user-id :admin false})})]
    (handler (cond-> (mock/request method path params)
               session (assoc-in [:cookies "ring-session"] {:value session})))))

(defn- signed-in-request
  [repo method params]
  (let [store (memory/memory-store)]
    (ss/write-session store "test-session" {:user-id user-id})
    (let [handler (sut/handler store
                               (routes/router (deps repo))
                               {:find-user-by-id (constantly {:id user-id :admin false})})]
      (handler (-> (mock/request method (str "/events/" event-id "/rsvp") params)
                   (assoc-in [:cookies "ring-session"] {:value "test-session"}))))))

(deftest posting-to-the-rsvp-route-saves-an-rsvp
  (let [saved (atom nil)
        response (signed-in-request (event-repo {:saved saved})
                                    :post
                                    {"companions" "2"})]
    (is (= 303 (:status response)))
    (is (= {:event-id event-id :user-id user-id :companions 2} @saved))))

(deftest a-method-override-post-to-the-rsvp-route-cancels
  (let [canceled (atom nil)
        response (signed-in-request (event-repo {:canceled canceled})
                                    :post
                                    {"_method" "DELETE"})]
    (is (= 303 (:status response)))
    (is (= [event-id user-id] @canceled))))

(deftest posting-the-same-companions-again-cancels-the-rsvp
  (let [saved (atom nil)
        canceled (atom nil)
        response (signed-in-request (event-repo {:rsvp {:event-id event-id
                                                        :user-id user-id
                                                        :companions 2}
                                                 :saved saved
                                                 :canceled canceled})
                                    :post
                                    {"companions" "2"})]
    (is (= 303 (:status response)))
    (is (= [event-id user-id] @canceled))
    (is (nil? @saved))))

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

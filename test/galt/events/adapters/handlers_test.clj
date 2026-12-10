(ns galt.events.adapters.handlers-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is]]
   [galt.core.infrastructure.asset-stores :as asset-stores]
   [galt.core.infrastructure.web.helpers :as web-helpers]
   [galt.events.adapters.handlers :as handlers]
   [galt.events.domain.event-repository :as er]
   [galt.events.domain.event-repository :refer [EventRepository]]
   [galt.events.domain.use-cases.add-event :as add-event]
   [galt.locations.domain.location-repository :as lr]
   [java-time.api :as jt]
   [ring.middleware.keyword-params :refer [wrap-keyword-params]]
   [ring.middleware.params :refer [wrap-params]]
   [ring.mock.request :as mock]))

(defn- stub-event-repo [saved]
  (reify EventRepository
    (add-event [_ event] (reset! saved event) event)
    (get-event [_ _] nil)
    (update-event [_ _ _] nil)
    (delete-event [_ _] nil)
    (rsvp-event [_ _ _] nil)
    (list-events [_ _] [])))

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

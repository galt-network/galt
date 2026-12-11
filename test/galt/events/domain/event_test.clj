(ns galt.events.domain.event-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.events.domain.event :as event]
   [galt.events.domain.use-cases.update-event :as update-event]
   [java-time.api :as jt]))

(def ^:private now (jt/local-date-time 2026 12 10 12 0))
(def ^:private creator-id #uuid "01900000-0000-7000-8000-000000000010")
(def ^:private other-user-id #uuid "01900000-0000-7000-8000-000000000011")
(def ^:private event-id #uuid "01900000-0000-7000-8000-000000000012")
(def ^:private group-id #uuid "01900000-0000-7000-8000-000000000013")

(deftest visibility-hides-scheduled-and-hidden-events-from-non-creators
  (let [published {:author-id creator-id :hidden false :publish-at nil}
        scheduled {:author-id creator-id :hidden false :publish-at (jt/plus now (jt/hours 2))}
        hidden {:author-id creator-id :hidden true :publish-at nil}]
    (is (event/visible-to? published nil now))
    (is (event/visible-to? published other-user-id now))
    (is (not (event/visible-to? scheduled nil now)))
    (is (not (event/visible-to? scheduled other-user-id now)))
    (is (event/visible-to? scheduled creator-id now))
    (is (not (event/visible-to? hidden nil now)))
    (is (not (event/visible-to? hidden other-user-id now)))
    (is (event/visible-to? hidden creator-id now))))

(deftest join-url-validation-accepts-only-http-and-https-with-host
  (is (event/valid-join-url? "https://meet.galt.network/room/abc"))
  (is (event/valid-join-url? "http://example.com/call"))
  (is (not (event/valid-join-url? "")))
  (is (not (event/valid-join-url? nil)))
  (is (not (event/valid-join-url? "javascript:alert(1)")))
  (is (not (event/valid-join-url? "ftp://example.com/room")))
  (is (not (event/valid-join-url? "https://")))
  (is (not (event/valid-join-url? "meet.galt.network/room"))))

(deftest validate-event-checks-required-and-format-specific-fields
  (let [valid-live {:name "Salon"
                    :description "Details"
                    :type "live"
                    :start-time (jt/plus now (jt/hours 2))
                    :raw-start-time "2026-12-10T14:00"}]
    (is (= {} (event/validate-event valid-live {:allowed-group-ids #{}})))

    (testing "requires name, description, and start time"
      (let [errs (event/validate-event {:name "" :description " " :type "live" :raw-start-time ""}
                                       {:allowed-group-ids #{}})]
        (is (contains? errs :name))
        (is (contains? errs :description))
        (is (contains? errs :start-time))))

    (testing "end time must be after start time"
      (let [errs (event/validate-event (assoc valid-live
                                              :end-time (:start-time valid-live)
                                              :raw-end-time "2026-12-10T14:00")
                                       {:allowed-group-ids #{}})]
        (is (contains? errs :end-time))))

    (testing "online events require valid join url"
      (let [missing (event/validate-event (assoc valid-live :type "online" :join-url nil)
                                          {:allowed-group-ids #{}})
            bad (event/validate-event (assoc valid-live :type "online" :join-url "javascript:void(0)")
                                      {:allowed-group-ids #{}})
            ok (event/validate-event (assoc valid-live :type "online" :join-url "https://example.com/")
                                     {:allowed-group-ids #{}})]
        (is (contains? missing :join-url))
        (is (contains? bad :join-url))
        (is (= {} ok))))

    (testing "group must be in allowed set"
      (is (contains? (event/validate-event (assoc valid-live :group-id group-id)
                                           {:allowed-group-ids #{}})
                     :group-id))
      (is (= {} (event/validate-event (assoc valid-live :group-id group-id)
                                      {:allowed-group-ids #{group-id}}))))))

(deftest update-event-use-case-enforces-creator-and-manages-location-and-join-url
  (let [existing {:id event-id :author-id creator-id :location-id 5 :type "live"}
        updated-attrs (atom nil)
        updated-loc (atom nil)
        added-loc (atom nil)
        uc (partial update-event/update-event-use-case
                    {:get-event (fn [id] (when (= id event-id) existing))
                     :update-event (fn [_ attrs] (reset! updated-attrs attrs) (merge existing attrs))
                     :update-location (fn [id loc] (reset! updated-loc [id loc]) (assoc loc :id id))
                     :add-location (fn [loc] (reset! added-loc loc) (assoc loc :id 99))})]
    (testing "rejects unknown event"
      (let [[status _ errs] (uc {:event-id #uuid "01900000-0000-7000-8000-000000000099"
                                 :user-id creator-id
                                 :event {}})]
        (is (= :error status))
        (is (:not-found errs))))

    (testing "forbids non-creator"
      (let [[status _ errs] (uc {:event-id event-id :user-id other-user-id :event {}})]
        (is (= :error status))
        (is (:forbidden errs))))

    (testing "updates existing location in place and clears join-url for live event"
      (let [[status] (uc {:event-id event-id
                          :user-id creator-id
                          :event {:name "Updated" :type "live" :join-url "https://ignored.example/" :publish-at nil}
                          :location {:name "Tartu" :latitude 58.38 :longitude 26.72 :country-code "EE" :city-id 2}})]
        (is (= :ok status))
        (is (= [5 {:name "Tartu" :latitude 58.38 :longitude 26.72 :country-code "EE" :city-id 2}] @updated-loc))
        (is (= 5 (:location-id @updated-attrs)))
        (is (nil? (:join-url @updated-attrs)))
        (is (contains? @updated-attrs :publish-at))
        (is (nil? (:publish-at @updated-attrs)))))

    (testing "switching to online clears location-id and stores join-url"
      (reset! updated-attrs nil)
      (let [[status] (uc {:event-id event-id
                          :user-id creator-id
                          :event {:name "Online Now" :type "online" :join-url "https://meet.example/room"}
                          :location {:name "Tartu" :latitude 58.38 :longitude 26.72}})]
        (is (= :ok status))
        (is (nil? (:location-id @updated-attrs)))
        (is (= "https://meet.example/room" (:join-url @updated-attrs)))))))

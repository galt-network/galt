(ns galt.events.external.routes
  (:require
   [reitit.ring :as rr]
   [galt.events.adapters.handlers :as events]))

(defn router
  [deps]
  (let [with-deps-layout (partial (:with-layout deps) deps)
        with-deps-new-layout (partial (:with-new-layout deps) deps)]
    (rr/router
      [["/events" {:id :events
                   :name :events
                   :post {:handler (with-deps-new-layout events/create)
                          :min-role :user}
                   :get (with-deps-layout events/list-events)}]
       ["/events/new" {:id :events
                       :conflicting true
                       :name :events/new
                       :min-role :user
                       :get (with-deps-new-layout events/new-event)}]
       ["/events/:id" {:id :events
                       :conflicting true
                       :name :events/by-id
                       :get (with-deps-new-layout events/show-event)
                       :put {:handler (with-deps-new-layout events/update-event)
                             :min-role :user}}]
       ["/events/:id/edit" {:id :events
                            :conflicting true
                            :name :events/edit
                            :min-role :user
                            :get (with-deps-new-layout events/edit-event)}]
       ["/events/:id/rsvp" {:id :events
                            :conflicting true
                            :name :events/rsvp
                            :post {:handler (with-deps-new-layout events/set-rsvp)
                                   :min-role :user}
                            :delete {:handler (with-deps-new-layout events/cancel-rsvp)
                                     :min-role :user}}]])))

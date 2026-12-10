(ns galt.events.external.routes
  (:require
    [reitit.ring :as rr]
    [galt.events.adapters.handlers :as events]))

(defn router
  [deps]
  (let [with-layout (:with-layout deps)
        with-deps-layout (partial with-layout deps)]
    (rr/router
      [["/events" {:id :events
                   :name :events
                   :post {:handler (with-deps-layout events/create)
                          :min-role :user}
                   :get (with-deps-layout events/list-events)}]
       ["/events/new" {:id :events
                       :conflicting true
                        :name :events/new
                        :min-role :user
                        :get (with-deps-layout events/new-event)}]
       ["/events/:id" {:id :events
                       :conflicting true
                       :name :events/by-id
                       :get (with-deps-layout events/show-event)}]
       ["/events/:id/rsvp" {:id :events
                            :conflicting true
                            :name :events/rsvp
                            :post {:handler (with-deps-layout events/set-rsvp)
                                   :min-role :user}
                            :delete {:handler (with-deps-layout events/cancel-rsvp)
                                     :min-role :user}}]])))

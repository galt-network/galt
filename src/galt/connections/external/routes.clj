(ns galt.connections.external.routes
  (:require
   [galt.connections.adapters.handlers :as handlers]
   [reitit.ring :as rr]))

(defn router
  [deps]
  (rr/router
   [["/users/me/connections/people"
     {:name :users.connections/me-people
      :conflicting true
      :get {:handler (partial handlers/show-profile-people deps)
            :min-role :user}}]
    ["/users/me/connection-requests"
     {:name :users.connections/requests
      :conflicting true
      :get {:handler (partial handlers/show-connection-requests deps)
            :min-role :user}}]
    ["/users/me/connection-requests/accept-all"
     {:name :users.connections/accept-all
      :post {:handler (partial handlers/accept-all-connection-requests deps)
             :min-role :user}}]
    ["/users/me/connection-requests/deny-all"
     {:name :users.connections/deny-all
      :post {:handler (partial handlers/deny-all-connection-requests deps)
             :min-role :user}}]
    ["/users/me/connection-requests/:requester-id/accept"
     {:name :users.connections/request-accept
      :post {:handler (partial handlers/accept-connection-request deps)
             :min-role :user}}]
    ["/users/me/connection-requests/:requester-id/decline"
     {:name :users.connections/request-decline
      :post {:handler (partial handlers/decline-connection-request deps)
             :min-role :user}}]
    ["/users/:id/connections/people"
     {:name :users.connections/people
      :conflicting true
      :get (partial handlers/show-profile-people deps)}]
    ["/users/:id/connection"
     {:name :users.connections/status
      :get (partial handlers/show-profile-connection deps)}]
    ["/users/:id/connect"
     {:name :users.connections/connect
      :post {:handler (partial handlers/connect-profile deps)
             :min-role :user}}]
    ["/users/:id/connection/accept"
     {:name :users.connections/accept
      :post {:handler (partial handlers/accept-profile-connection deps)
             :min-role :user}}]
    ["/users/:id/connection/deny"
     {:name :users.connections/deny
      :post {:handler (partial handlers/deny-profile-connection deps)
             :min-role :user}}]]))

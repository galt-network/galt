(ns galt.groups.external.routes
  (:require
    [reitit.ring :as rr]
    [galt.groups.adapters.handlers :as groups]))

(defn router
  [deps]
  (let [with-layout (:with-layout deps)
        with-new-layout (:with-new-layout deps)
        with-deps-layout (partial with-layout deps)
        with-deps-new-layout (partial with-new-layout deps)]
    (rr/router
      [["/groups" {:id :groups
                   :name :groups
                   :get (with-deps-layout groups/list-groups)
                   :post {:handler (with-deps-new-layout groups/create-group)
                          :min-role :user}}]
       ["/groups/new" {:id :groups
                       :name :groups/new
                       :conflicting true
                       :get (with-deps-new-layout groups/new-group)
                       :post {:handler (with-deps-new-layout groups/create-group)
                              :min-role :user}
                       :min-role :user}]
       ["/groups/:id" {:id :groups
                       :name :groups/by-id
                       :conflicting true
                       :get (with-deps-new-layout groups/show-group)
                       :put {:handler (with-deps-new-layout groups/update-group)
                             :min-role :user}}]
       ["/groups/:id/edit" {:id :groups
                            :name :groups/edit-group
                            :conflicting true
                            :min-role :user
                            :get (with-deps-new-layout groups/edit-group)
                            :put {:handler (with-deps-new-layout groups/update-group)}}]
       ["/groups/:id/delete" {:id :groups
                              :name :groups/delete-group
                              :conflicting true
                              :min-role :user
                              :post (with-deps-new-layout groups/delete-group)}]
       ["/groups/:id/reestablish" {:id :groups
                                   :name :groups/reestablish-group
                                   :conflicting true
                                   :min-role :user
                                   :post (with-deps-new-layout groups/reestablish-group)}]
       ["/groups/:id/invitations" {:id :groups
                                   :name :groups/invite-user
                                   :min-role :user
                                   :post (with-deps-new-layout groups/invite-user)}]
       ["/groups/:id/invitation/accept" {:id :groups
                                         :name :groups/accept-invitation
                                         :min-role :user
                                         :post (with-deps-new-layout groups/accept-invitation)}]
       ["/groups/:id/invitation/decline" {:id :groups
                                          :name :groups/decline-invitation
                                          :min-role :user
                                          :post (with-deps-new-layout groups/decline-invitation)}]
       ["/groups/:id/join-request" {:id :groups
                                    :name :groups/join-request
                                    :min-role :user
                                    :post (with-deps-new-layout groups/request-to-join)
                                    :delete (with-deps-new-layout groups/cancel-join-request)}]
       ["/groups/:id/join-requests/:user-id/approve"
        {:id :groups
         :name :groups/approve-join-request
         :min-role :user
         :post (with-deps-new-layout groups/approve-join-request)}]
       ["/groups/:id/join-requests/:user-id/decline"
        {:id :groups
         :name :groups/decline-join-request
         :min-role :user
         :post (with-deps-new-layout groups/decline-join-request)}]
       ["/groups/:id/leave" {:id :groups
                             :name :groups/leave
                             :min-role :user
                             :post (with-deps-new-layout groups/leave-group)}]
       ["/groups/:id/members/:user-id/remove"
        {:id :groups
         :name :groups/remove-member
         :min-role :user
         :post (with-deps-new-layout groups/remove-member)}]])))

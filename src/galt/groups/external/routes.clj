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
                       :get {:handler (with-deps-layout groups/show-group)}
                       :put {:handler (with-deps-new-layout groups/update-group)
                             :min-role :user}
                       :delete {:handler (with-deps-layout groups/delete-group)
                                :min-role :user}}]
       ["/groups/:id/edit" {:id :groups
                            :name :groups/edit-group
                            :conflicting true
                            :min-role :user
                            :get (with-deps-new-layout groups/edit-group)
                            :put {:handler (with-deps-new-layout groups/update-group)}}]])))

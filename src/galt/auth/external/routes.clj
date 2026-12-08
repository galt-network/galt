(ns galt.auth.external.routes
  (:require
   [galt.auth.adapters.handlers :as auth]
   [reitit.ring :as rr]))

(defn- page
  "A `[deps req]` handler as a ring handler rendered in the new layout."
  [deps handler]
  ((:with-new-layout deps) deps handler))

(defn router
  [deps]
  (let [page (partial page deps)
        action (fn [handler] (partial handler deps))]
    (rr/router
      [["/login" {:id :auth :name :login :get (page auth/show-login-selection)}]
       ["/login/success" {:id :auth :name :login/success :get (page auth/show-login-success)}]
       ["/login/lightning" {:id :auth :name :login/lightning :get (page auth/show-lightning-login)}]
       ["/login/lightning/link" {:id :auth :name :login/lightning/link
                                 :purpose :link :min-role :user
                                 :get (page auth/show-lightning-login)}]
       ["/login/lightning/challenge" {:id :auth :name :login/lightning/challenge
                                      :get (auth/lightning-challenge deps)}]
       ["/login/lightning/callback" {:id :auth :name :login/lightning/callback
                                     :get (action auth/lightning-callback)}]
       ["/login/nostr" {:id :auth :name :login/nostr :get (page auth/show-nostr-login)}]
       ["/login/nostr/link" {:id :auth :name :login/nostr/link
                             :purpose :link :min-role :user
                             :get (page auth/show-nostr-login)}]
       ["/login/nostr/challenge" {:id :auth :name :login/nostr/challenge
                                  :get (auth/nostr-challenge deps)}]
       ["/login/nostr/connect-qr" {:id :auth :name :login/nostr/connect-qr
                                   :get (auth/nostr-connect-qr deps)}]
       ["/login/nostr/verify" {:id :auth :name :login/nostr/verify
                               :post (action auth/nostr-verify)}]
       ["/logout" {:id :auth :name :logout :post (action auth/logout)}]
       ["/users/me/identities" {:id :auth :name :users.me/identities :min-role :user
                                :get (page auth/show-linked-identities)}]
       ["/users/me/identities/:method/unlink" {:id :auth :name :users.me.identities/unlink :min-role :user
                                               :post (action auth/unlink-identity)}]])))

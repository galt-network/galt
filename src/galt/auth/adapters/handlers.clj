(ns galt.auth.adapters.handlers
  (:require [clojure.string :as str]
            [clojure.walk :as walk]
            [galt.auth.adapters.presentation.lightning-login :as lightning-view]
            [galt.auth.adapters.presentation.linked-identities :as identities-view]
            [galt.auth.adapters.presentation.login-selection :as selection-view]
            [galt.auth.adapters.presentation.login-success :as success-view]
            [galt.auth.adapters.presentation.nostr-login :as nostr-view]
            [galt.auth.adapters.rate-limit :as rate-limit]
            [galt.auth.adapters.view-models :as view-models]
            [galt.auth.domain.login-challenge :as lc]
            [galt.core.adapters.qr-code :as qr]
            [galt.core.adapters.sse-helpers :as sse]
            [galt.core.adapters.url-helpers :as url-helpers :refer [add-query-params]]
            [galt.core.infrastructure.web.helpers :refer [->json read-json]]
            [galt.core.infrastructure.web.sse-connection-store :as sse-store]
            [galt.core.views.datastar-helpers :as datastar]
            [starfederation.datastar.clojure.api :as d*]))

(def ^:private challenge-rate-limit 30)

(defn- json
  [status body]
  {:status status :headers {"Content-Type" "application/json"} :body (->json body)})

(defn- after-login-url
  [purpose]
  (if (= :link purpose) "/users/me/identities" "/login/success"))

(defn- challenge-url
  [path purpose]
  (if (= :link purpose) (str path "?purpose=link") path))

(defn- auth-page
  "A login page. Gives the browser a session cookie and remembers a same-origin return target."
  [{:keys [layout render]} req content]
  (let [target (url-helpers/safe-return-to (get-in req [:query-params "return_to"]))
        response {:status 200 :body (render (layout {:auth? true :content content}))}]
    (if (or target (nil? (:session/key req)))
      (assoc response :session (cond-> (or (:session req) {}) target (assoc :return-to target)))
      response)))

(defn- purpose-of
  "Link mode comes with the route of a login page or the query of a challenge request."
  [req]
  (if (or (= :link (get-in req [:reitit.core/match :data :purpose]))
          (= "link" (get-in req [:query-params "purpose"])))
    :link
    :login))

(defn- page-model
  [{:keys [root-url nostr-relays]} req path]
  (let [purpose (purpose-of req)]
    (cond-> {:link-mode? (= :link purpose)
             :cancel-url (after-login-url purpose)
             :challenge-url (challenge-url path purpose)}
      (= "/login/nostr/challenge" path)
      (assoc :relays (str/join "," nostr-relays)
             :origin (str/replace root-url #"/+$" "")
             :verify-url "/login/nostr/verify"
             :connect-qr-url "/login/nostr/connect-qr"))))

(defn- issue-challenge
  [{:keys [issue-challenge-use-case]} req method]
  (issue-challenge-use-case {:method method
                             :purpose (purpose-of req)
                             :user-id (get-in req [:session :user-id])
                             :session-key (:session/key req)}))

(defn- challenge-response
  "Issues a Challenge for the browser session and hands it to `send`. Link Challenges need a signed-in User."
  [deps req method send]
  (if (or (nil? (:session/key req))
          (and (= :link (purpose-of req)) (nil? (get-in req [:session :user-id]))))
    {:status 403 :body "Start from the login page"}
    (let [[_ {challenge :challenge}] (issue-challenge deps req method)]
      (send challenge))))

(defn- rate-limited
  [handler]
  (rate-limit/wrap-rate-limit handler {:limit challenge-rate-limit}))

(defn- tell-browser
  "Sends events to the page that is waiting for this Challenge, if it still listens."
  [challenge & events]
  (when-let [connection (sse-store/get-connection (:session-key challenge))]
    (doseq [[type data] events]
      (sse/send! connection type data))))

(defn show-login-selection
  [deps req]
  (if (get-in req [:session :user-id])
    {:status 302 :headers {"Location" (or (url-helpers/safe-return-to (get-in req [:query-params "return_to"])) "/")}}
    (auth-page deps req (selection-view/login-selection {}))))

(defn show-lightning-login
  [deps req]
  (auth-page deps req (lightning-view/lightning-login (page-model deps req "/login/lightning/challenge"))))

(defn show-nostr-login
  [deps req]
  (auth-page deps req (nostr-view/nostr-login (page-model deps req "/login/nostr/challenge"))))

(defn lightning-challenge
  "Datastar GET: replaces `#qr-code` with the QR of a fresh Challenge."
  [{:keys [generate-lnurl] :as deps}]
  (rate-limited
    (fn [req]
      (challenge-response
        deps req :lightning
        (fn [challenge]
          (some-> (sse-store/get-connection (:session/key req)) sse/close!)
          (let [purpose (purpose-of req)
                lnurl (:lnurl (generate-lnurl "/login/lightning/callback"
                                              {:k1 challenge :action (name purpose)}))]
            (sse/with-sse
              req
              (fn [send!]
                (send! :html
                       (lightning-view/qr-fragment
                        {:stream-action (datastar/d*-backend-action "/datastar-sse"
                                                                     :post
                                                                     {:connection-id (:session/key req)})
                         :expires-in lc/lifetime-seconds
                         :qr-png (qr/qr-png lnurl)
                         :lnurl (str "lightning:" lnurl)
                         :lnurl-text lnurl
                         :challenge-url (challenge-url "/login/lightning/challenge" purpose)})
                       {:selector "#qr-code" :patch-mode "replace"})))))))))

(defn nostr-challenge
  "Datastar GET: signals with a fresh Challenge and its lifetime in seconds."
  [deps]
  (rate-limited
    (fn [req]
      (challenge-response deps req :nostr
                          (fn [challenge]
                            (sse/with-sse req
                              (fn [send!]
                                (send! :signals {:challenge challenge :expiresIn lc/lifetime-seconds}))))))))

(defn lightning-callback
  "The wallet's LUD-04 callback. Answers the wallet and tells the waiting page where to go."
  [{:keys [verify-lightning-login-use-case find-challenge]} req]
  (let [[status result] (verify-lightning-login-use-case (select-keys (:params req) [:k1 :key :sig]))]
    (if (= :ok status)
      (do (tell-browser result [:to-url (after-login-url (:purpose result))])
          (json 200 {:status "OK"}))
      (do (some-> (find-challenge (get-in req [:params :k1]))
                  (tell-browser [:signals {:feedback result}]))
          (json 400 {:status "ERROR" :reason result})))))

(defn nostr-verify
  "POST of the signed NIP-42 event. Answers the browser with the page to continue to."
  [{:keys [verify-nostr-login-use-case]} req]
  (let [event (try (some-> (read-json (slurp (:body req))) walk/keywordize-keys :event) (catch Exception _ nil))
        [status result] (verify-nostr-login-use-case {:event event})]
    (if (= :ok status)
      (json 200 {:status "OK" :redirect (after-login-url (:purpose result))})
      (json 400 {:status "ERROR" :reason result}))))

(defn nostr-connect-qr
  "QR of a `nostrconnect://` URI, for pairing a NIP-46 bunker from another device."
  [_]
  (rate-limited
    (fn [req]
      (let [uri (get-in req [:query-params "uri"])]
        (if (and uri (str/starts-with? uri "nostrconnect://"))
          {:status 200 :headers {"Content-Type" "image/png"} :body (qr/png-bytes uri)}
          {:status 400 :body "Expected a nostrconnect URI"})))))

(defn show-login-success
  "Completes the login of this browser session once, rotates its session and sends the User on."
  [{:keys [complete-login-use-case] :as deps} req]
  (let [[status challenge] (complete-login-use-case {:session-key (:session/key req)})]
    (if (= :error status)
      {:status 302 :headers {"Location" "/login"}}
      (let [target (or (url-helpers/safe-return-to (get-in req [:query-params "return_to"]))
                       (url-helpers/safe-return-to (get-in req [:session :return-to]))
                       "/")
            created? (:created-user challenge)
            welcome-url (add-query-params "/users/me/welcome" {:return_to target})
            edit-url (add-query-params "/users/me/edit" {:return_to target})
            profile-url (if created? welcome-url edit-url)
            session (with-meta (assoc (select-keys (:session req) [:globo-anon-id]) :user-id (:user-id challenge))
                      {:recreate true})]
        (-> (auth-page deps req (success-view/login-success
                                 (view-models/login-success challenge
                                                            {:continue-url (if created? welcome-url target)
                                                             :profile-url profile-url})))
            (assoc :session session))))))

(defn logout
  [_ req]
  (merge {:session nil :session-cookie-attrs {:max-age 0}}
         (if (d*/datastar-request? req)
           (sse/with-sse req (fn [send!] (send! :to-url "/")))
           {:status 303 :headers {"Location" "/"}})))

(defn show-linked-identities
  [{:keys [linked-identities-use-case layout render]} req]
  (let [[_ identities] (linked-identities-use-case {:user-id (get-in req [:session :user-id])})]
    {:status 200
     :body (render (layout {:content (identities-view/linked-identities
                                       (view-models/linked-identities identities
                                                                      (get-in req [:query-params "error"])))}))}))

(defn unlink-identity
  [{:keys [unlink-identity-use-case]} req]
  (let [[status reason] (unlink-identity-use-case {:user-id (get-in req [:session :user-id])
                                                   :method (keyword (get-in req [:path-params :method]))})
        location (if (= :ok status)
                   "/users/me/identities"
                   (add-query-params "/users/me/identities" {:error reason}))]
    (if (d*/datastar-request? req)
      (sse/with-sse req (fn [send!] (send! :to-url location)))
      {:status 303 :headers {"Location" location}})))

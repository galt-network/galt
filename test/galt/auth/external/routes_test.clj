(ns galt.auth.external.routes-test
  (:require
   [charred.api :as json]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.auth.domain.identity :as id]
   [galt.auth.support :as support :refer [alice bob charlie]]
   [galt.core.infrastructure.name-generator :as name-generator]
   [galt.users.domain.handle :as handle]
   [galt.users.domain.profile :as profile]))

(defn- with-app
  "Serves the app on in-memory stores for `f`, with alice's Lightning key as the admin bootstrap key."
  [f]
  (let [stores (support/stores)
        {:keys [root-url stop]} (support/start-app stores {:admin-keys [(:lightning alice)]})
        client (support/client)]
    (try
      (f {:stores stores
          :root-url root-url
          :client client
          :browser (support/browser client root-url)})
      (finally (stop)))))

(defn- browser
  [app]
  (support/browser (support/client) (:root-url app)))

(defn- query-string
  [params]
  (str/join "&" (map (fn [[k v]] (str (name k) "=" v)) params)))

(defn- ask-challenge
  "The browser asks the page at `path` for a Lightning Challenge."
  [app & [path]]
  ((:browser app) :get (str (or path "/login/lightning") "/challenge") (support/datastar-headers)))

(defn- scan
  "`keys` answers the Lightning challenge of the QR `response` like a wallet. Returns the wallet's answer."
  [{:keys [client root-url]} keys response]
  (support/request client :get (str root-url "/login/lightning/callback?"
                                       (query-string (support/lightning-callback-params (support/lnurl-of (:body response)) keys)))))

(defn- lightning-login
  "The browser loads a Lightning login page and `keys` signs its Challenge."
  [app keys & [path]]
  (is (= 200 (:status ((:browser app) :get (or path "/login/lightning")))))
  (let [answer (scan app keys (ask-challenge app path))]
    (is (= 200 (:status answer)))
    answer))

(defn- complete-lightning-login
  "Signs a new browser in with Lightning and finishes on the Login Success page."
  [app keys]
  (lightning-login app keys)
  ((:browser app) :get "/login/success"))

(defn- link-challenge
  [app]
  ((:browser app) :get "/login/lightning/challenge?purpose=link" (support/datastar-headers)))

(defn- nostr-event
  [app keys challenge created-at]
  (support/nostr-auth-event keys {:challenge challenge
                                  :created-at created-at
                                  :relay (:root-url app)}))

(defn- nostr-verify
  [app event]
  ((:browser app) :post "/login/nostr/verify"
    {:headers {"Content-Type" "application/json"}
     :body (json/write-json-str {:event event})}))

(defn- nostr-challenge
  [app & [query]]
  (let [{:keys [status body]} ((:browser app) :get (str "/login/nostr/challenge" query) (support/datastar-headers))]
    (is (= 200 status))
    (get (support/signals-of body) :challenge)))

(defn- nostr-login
  "Signs a new browser in with Nostr and finishes on the Login Success page."
  [app keys]
  (is (= 200 (:status ((:browser app) :get "/login/nostr"))))
  (is (= 200 (:status (nostr-verify app (nostr-event app keys (nostr-challenge app)
                                                      (quot (System/currentTimeMillis) 1000))))))
  ((:browser app) :get "/login/success"))

(defn- users
  [{:keys [stores]}]
  (vals @(:rows (:users stores))))

(defn- identities
  [{:keys [stores]}]
  (vals @(:rows (:identities stores))))

(deftest a-new-visitor-logs-in-with-lightning
  (with-app
    (fn [{:keys [stores browser root-url] :as app}]
      (let [{:keys [status body cookie]} (browser :get "/login")]
        (is (= 200 status))
        (is (re-find #"Login with Lightning" body))
        (is (re-find #"Login with Nostr" body))
        (is (some? cookie)))
      (let [{:keys [status body]} (browser :get "/login/lightning")]
        (is (= 200 status))
        (is (re-find #"Scan with your Lightning wallet" body)))
      (let [qr (ask-challenge app)
            session-key (subs (:cookie qr) (count "ring-session="))
            callback-url (support/decode-lnurl (support/lnurl-of (:body qr)))]
        (is (str/includes? (:body qr) "data-on-interval__duration.1s"))
        (is (str/starts-with? callback-url (str root-url "/login/lightning/callback?")))
        (is (str/includes? callback-url "tag=login"))
        (testing "the session of the browser stays out of the QR"
          (is (not (str/includes? callback-url session-key)))))
      (let [answer (scan app alice (ask-challenge app))]
        (is (= 200 (:status answer)))
        (is (= {"status" "OK"} (support/json-of (:body answer)))))
      (let [{:keys [status body cookie]} (browser :get "/login/success")]
        (is (= 200 status))
        (is (re-find #"Logged in" body))
        (is (str/includes? body "data-on-interval__duration.1s"))
        (is (str/includes? body "data-init"))
        (is (str/includes? body "href=\"/users/me/welcome?return_to=%2F\""))
        (is (= 2 (count (re-seq #"href=\"/users/me/welcome\?return_to=%2F\"" body)))
            "both the Continue button and the profile link lead to Profile Completion")
        (is (some? cookie)))
      (let [{:keys [status body]} (browser :get "/users/me/identities")]
        (is (= 200 status))
        (is (str/includes? body (id/key-label (:lightning alice)))))
      (let [created (users app)]
        (is (= 1 (count created)))
        (is (true? (:admin (first created))))
        (is (= (name-generator/generate (str (:id (first created))))
               (:name (first created))))
        (is (profile/valid-name? (:name (first created))))
        (is (= (handle/derive-handle (:name (first created)))
               (:handle (first created))))
        (is (profile/valid-handle? (:handle (first created)))))
      (is (= [[:lightning (:lightning alice)]]
             (sort (map (juxt :method :pub-key) (identities app))))
          "one Lightning Identity")
      (is (pos? (:last-used-at (first (identities app))))))))

(deftest a-returning-user-signs-in-to-the-same-account
  (with-app
    (fn [app]
      (is (= 200 (:status (complete-lightning-login app alice))))
      (let [[created] (users app)]
        (let [second (browser app)
              _ (lightning-login (assoc app :browser second) alice)
              {:keys [status body]} (second :get "/login/success")]
          (is (= 200 status))
          (is (re-find #"Logged in" body))
          (is (str/includes? body "Continue"))
          (is (str/includes? body (id/key-label (:lightning alice))))
          (is (str/includes? body "href=\"/\""))
          (is (str/includes? body "href=\"/users/me/edit?return_to=%2F\""))
          (is (not (str/includes? body "/users/me/welcome"))
              "a returning User skips Profile Completion"))
        (is (= 1 (count (users app))))
        (is (= 1 (count (identities app))))
        (is (= [(:name created) (:handle created)]
               [(:name (first (users app))) (:handle (first (users app)))])
            "a returning login keeps the generated Name and Handle")))))

(deftest a-challenge-cannot-be-used-after-a-minute
  (with-app
    (fn [{:keys [stores] :as app}]
      ((:browser app) :get "/login/lightning")
      (let [challenge (ask-challenge app)
            params (support/lightning-callback-params (support/lnurl-of (:body challenge)) alice)]
        (reset! (:now stores) (+ (System/currentTimeMillis) (* 61 1000)))
        (let [answer (support/request (:client app) :get
                                      (str (:root-url app) "/login/lightning/callback?" (query-string params)))]
          (is (= 400 (:status answer)))
          (is (= "Challenge expired" (get (support/json-of (:body answer)) "reason"))))))))

(deftest a-challenge-can-be-used-once
  (with-app
    (fn [app]
      ((:browser app) :get "/login/lightning")
      (let [challenge (ask-challenge app)
            params (support/lightning-callback-params (support/lnurl-of (:body challenge)) alice)]
        (is (= 200 (:status (support/request (:client app) :get
                                             (str (:root-url app) "/login/lightning/callback?" (query-string params))))))
        (let [replayed (support/request (:client app) :get
                                        (str (:root-url app) "/login/lightning/callback?" (query-string params)))]
          (is (= 400 (:status replayed)))
          (is (= "Challenge already used" (get (support/json-of (:body replayed)) "reason"))))))))

(deftest a-bad-signature-does-not-use-the-challenge
  (with-app
    (fn [app]
      ((:browser app) :get "/login/lightning")
      (let [challenge (ask-challenge app)
            lnurl (support/lnurl-of (:body challenge))
            bad (support/lightning-callback-params lnurl {:secret (:secret alice)
                                                          :lightning (:lightning bob)})]
        (let [answer (support/request (:client app) :get
                                      (str (:root-url app) "/login/lightning/callback?" (query-string bad)))]
          (is (= 400 (:status answer)))
          (is (= "Invalid signature" (get (support/json-of (:body answer)) "reason")))))
      (let [answer (scan app alice (ask-challenge app))]
        (is (= 200 (:status answer))))
      (is (= 1 (count (users app)))))))

(deftest a-nostr-key-creates-a-user-and-can-link-the-other-method
  (with-app
    (fn [{:keys [stores] :as app}]
      (let [{:keys [status body]} (complete-lightning-login app alice)]
        (is (= 200 status))
        (is (re-find #"Logged in" body))
        (is (str/includes? body "return_to=%2F")))
      (let [{:keys [status body]} ((:browser app) :get "/login/nostr/link")]
        (is (= 200 status))
        (is (re-find #"Link Nostr" body)))
      (let [challenge (nostr-challenge app "?purpose=link")
            answer (nostr-verify app (nostr-event app alice challenge (quot (System/currentTimeMillis) 1000)))]
        (is (= 200 (:status answer)))
        (is (= "/users/me/identities" (get (support/json-of (:body answer)) "redirect"))))
      (let [{:keys [status body]} ((:browser app) :get "/users/me/identities")]
        (is (= 200 status))
        (is (str/includes? body (id/key-label (:lightning alice))))
        (is (str/includes? body (id/key-label (:nostr alice)))))
      (is (= #{[:lightning (:lightning alice)] [:nostr (:nostr alice)]}
             (set (map (juxt :method :pub-key) (identities app)))))
      (is (= 1 (count (users app)))))))

(deftest return-to-from-the-login-is-honoured
  (with-app
    (fn [app]
      (let [b (:browser app)]
        (is (= 200 (:status (b :get "/login/lightning?return_to=%2Fgroups%3Fx%3D1"))))
        (is (= 200 (:status (scan app alice (ask-challenge app)))))
        (let [{:keys [status body]} (b :get "/login/success")]
          (is (= 200 status))
          (is (str/includes? body "href=\"/users/me/welcome?return_to=%2Fgroups%3Fx%3D1\"")))))))

(deftest off-site-return-to-is-ignored
  (with-app
    (fn [app]
      (let [b (:browser app)]
        (is (= 200 (:status (b :get "/login/lightning?return_to=%2F%2Fevil.example"))))
        (is (= 200 (:status (scan app alice (ask-challenge app)))))
        (let [{:keys [status body]} (b :get "/login/success")]
          (is (= 200 status))
          (is (str/includes? body "href=\"/users/me/welcome?return_to=%2F\""))
          (is (not (str/includes? body "evil.example"))))))))

(deftest linking-a-key-owned-by-another-user-is-refused
  (with-app
    (fn [{:keys [stores] :as app}]
      (support/seed-user stores false bob)
      (complete-lightning-login app alice)
      (let [challenge (link-challenge app)
            answer (scan app bob challenge)]
        (is (= 400 (:status answer)))
        (is (= "This key is already linked to another account"
               (get (support/json-of (:body answer)) "reason"))))
      (is (= 2 (count (users app)))))))

(deftest the-last-identity-cannot-be-unlinked
  (with-app
    (fn [app]
      (complete-lightning-login app alice)
      (is (= 200 (:status (nostr-verify app (nostr-event app alice (nostr-challenge app "?purpose=link")
                                                         (quot (System/currentTimeMillis) 1000))))))
      (let [{:keys [status headers]} ((:browser app) :post "/users/me/identities/nostr/unlink")]
        (is (= 303 status))
        (is (= "/users/me/identities" (get headers "location"))))
      (let [{:keys [status headers]} ((:browser app) :post "/users/me/identities/lightning/unlink")]
        (is (= 303 status))
        (is (str/includes? (get headers "location") "error=Keep+at+least+one+identity+linked")))
      (let [{:keys [status body]} ((:browser app) :get "/users/me/identities")]
        (is (= 200 status))
        (is (str/includes? body "Keep at least one identity linked"))))))

(deftest logout-ends-the-session
  (with-app
    (fn [app]
      (complete-lightning-login app alice)
      (let [{:keys [status headers cookie]} ((:browser app) :post "/logout")]
        (is (= 303 status))
        (is (= "/" (get headers "location")))
        (is (nil? cookie)))
      (let [{:keys [status headers]} ((:browser app) :get "/users/me/identities")]
        (is (= 302 status))
        (is (= "/login?return_to=%2Fusers%2Fme%2Fidentities" (get headers "location")))))))

(deftest signed-in-visitors-skip-the-login-page
  (with-app
    (fn [app]
      (complete-lightning-login app alice)
      (let [{:keys [status headers]} ((:browser app) :get "/login")]
        (is (= 302 status))
        (is (= "/" (get headers "location"))))
      (let [{:keys [status headers]} ((:browser app) :get "/login?return_to=%2Fgroups%3Fx%3D1")]
        (is (= 302 status))
        (is (= "/groups?x=1" (get headers "location")))))))

(deftest anonymous-visitors-cannot-open-a-challenge
  (with-app
    (fn [{:keys [client root-url] :as app}]
      (is (= 403 (:status (support/request client :get (str root-url "/login/lightning/challenge")
                                                  (support/datastar-headers)))))
      (is (= 403 (:status (support/request client :get (str root-url "/login/nostr/challenge")
                                                  (support/datastar-headers)))))
      ((:browser app) :get "/login")
      (is (= 403 (:status (link-challenge app)))))))

(deftest nostr-events-have-to-be-fresh
  (with-app
    (fn [app]
      (let [b (:browser app)
            _ (b :get "/login/nostr")
            challenge (nostr-challenge app)
            now (quot (System/currentTimeMillis) 1000)
            stale (nostr-verify app (nostr-event app bob challenge (- now 301)))
            fresh (nostr-verify app (nostr-event app bob challenge (quot (System/currentTimeMillis) 1000)))]
        (is (= 400 (:status stale)))
        (is (= "Invalid signature" (get (support/json-of (:body stale)) "reason")))
        (is (= 200 (:status fresh)))
        (let [{:keys [status body]} (b :get "/login/success")]
          (is (= 200 status))
          (is (str/includes? body "return_to=%2F")))
        (is (= [[:nostr (:nostr bob)]] (map (juxt :method :pub-key) (identities app))))
        (is (= 1 (count (users app))))))))

(deftest a-challenge-only-works-for-the-method-that-issued-it
  (with-app
    (fn [app]
      (let [b (:browser app)]
        (is (= 200 (:status (b :get "/login/nostr"))))
        (let [challenge (nostr-challenge app)
              params {:k1 challenge :key (:lightning alice) :sig (support/lightning-sign alice challenge)}
              answer (support/request (:client app) :get
                                      (str (:root-url app) "/login/lightning/callback?" (query-string params)))]
          (is (= 400 (:status answer)))
          (is (= "Unknown challenge" (get (support/json-of (:body answer)) "reason"))))
        (is (empty? (users app))))))
  (with-app
    (fn [app]
      (let [b (:browser app)]
        (is (= 200 (:status (b :get "/login/lightning"))))
        (let [challenge (support/k1-of (support/lnurl-of (:body (ask-challenge app))))
              event (support/nostr-auth-event alice {:challenge challenge
                                                     :created-at (quot (System/currentTimeMillis) 1000)
                                                     :relay (:root-url app)})
              answer (support/request (:client app) :post (str (:root-url app) "/login/nostr/verify")
                                      {:headers {"Content-Type" "application/json"}
                                       :body (json/write-json-str {:event event})})]
          (is (= 400 (:status answer)))
          (is (= "Unknown challenge" (get (support/json-of (:body answer)) "reason"))))
        (is (empty? (users app)))))))

(deftest a-second-identity-of-the-same-method-is-refused
  (with-app
    (fn [app]
      (complete-lightning-login app alice)
      (let [challenge (link-challenge app)
            answer (scan app bob challenge)]
        (is (= 400 (:status answer)))
        (is (= "This account already has a Lightning identity"
               (get (support/json-of (:body answer)) "reason"))))
      (is (= 1 (count (identities app)))))))

(deftest challenges-are-rate-limited
  (with-app
    (fn [{:keys [client root-url]}]
      (let [b (support/browser client root-url)]
        (is (= 200 (:status (b :get "/login/nostr"))))
        (is (= (repeat 30 200)
               (for [_ (range 30)]
                 (:status (b :get "/login/nostr/challenge" (support/datastar-headers))))))
        (is (= 429 (:status (b :get "/login/nostr/challenge" (support/datastar-headers)))))))))

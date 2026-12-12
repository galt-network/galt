(ns galt.auth.support
  "In-memory stores, keys and signing for the login tests."
  (:require
   [clojure.string :as str]
   [clojure.walk :as walk]
   [galt.auth.bip340-vectors :as bip340]
   [galt.auth.domain.identity :as id]
   [galt.auth.domain.identity-repository :as identity-repo]
   [galt.auth.domain.login-challenge :as lc]
   [galt.auth.domain.login-challenge-repository :as challenge-repo]
   [galt.auth.domain.nostr-event :as nostr-event]
   [galt.auth.domain.schnorr :as schnorr]
   [galt.auth.domain.use-cases.complete-login :as complete-login]
   [galt.auth.domain.use-cases.issue-challenge :as issue-challenge]
   [galt.auth.domain.use-cases.linked-identities :as linked-identities]
   [galt.auth.domain.use-cases.verify-login :as verify-login]
   [galt.auth.external.routes :as auth-routes]
   [charred.api :as charred]
   [galt.core.infrastructure.bitcoin.bouncy-castle-verify :as bitcoin]
   [galt.core.infrastructure.bitcoin.encoding :as encoding]
   [galt.core.infrastructure.bitcoin.lnurl :as lnurl]
   [galt.core.infrastructure.name-generator :as name-generator]
   [galt.core.infrastructure.web.helpers :as web-helpers]
   [galt.core.infrastructure.web.routes :as core-routes]
   [galt.users.domain.user-repository :as users]
   [org.httpkit.server :as hk-server]
   [ring.middleware.session.memory :refer [memory-store]])
  (:import
   [java.math BigInteger]
   [java.net URI]
   [java.net.http HttpClient HttpClient$Redirect HttpClient$Version HttpRequest HttpRequest$BodyPublishers HttpResponse$BodyHandlers]
   [java.security MessageDigest]
   [java.util Arrays UUID]
   [org.bouncycastle.asn1 ASN1Encodable ASN1Integer DLSequence]
   [org.bouncycastle.asn1.sec SECNamedCurves]
   [org.bouncycastle.crypto.params ECDomainParameters ECPrivateKeyParameters]
   [org.bouncycastle.crypto.signers ECDSASigner]
   [org.bouncycastle.util BigIntegers]))

(def ^:private curve (SECNamedCurves/getByName "secp256k1"))
(def ^:private read-json (charred/parse-json-fn {:async? false :bufsize 1024}))
(def ^:private generator (.getG curve))
(def ^:private order (.getN curve))
(def ^:private domain (ECDomainParameters. (.getCurve curve) generator order (.getH curve)))

(defn- tagged-hash
  ^bytes [tag ^bytes data]
  (let [sha256 (MessageDigest/getInstance "SHA-256")
        tag-hash (.digest sha256 (.getBytes tag "UTF-8"))]
    (.digest sha256 (byte-array (concat tag-hash tag-hash data)))))

(defn- x-only
  ^bytes [point]
  (Arrays/copyOfRange (.getEncoded point false) 1 33))

(defn- even-y?
  [point]
  (zero? (bit-and 1 (aget ^bytes (.getEncoded point false) 64))))

(defn- int->32-bytes
  ^bytes [value]
  (BigIntegers/asUnsignedByteArray 32 (.toBigInteger ^clojure.lang.BigInt value)))

(defn schnorr-sign
  "BIP-340 signature of the 32-byte `message` by the 32-byte `seckey`, deterministic in the 32-byte `aux`."
  ^bytes [^bytes seckey ^bytes message ^bytes aux]
  (let [secret (bigint (BigInteger. 1 seckey))
        public (.multiply generator (.toBigInteger secret))
        d (if (even-y? public) secret (-' order secret))
        t (byte-array (map bit-xor (int->32-bytes d) (tagged-hash "BIP0340/aux" aux)))
        k' (rem (bigint (BigInteger. 1 (tagged-hash "BIP0340/nonce" (byte-array (concat t (x-only public) message))))) order)
        big-r (.multiply generator (.toBigInteger k'))
        k (if (even-y? big-r) k' (-' order k'))
        e (rem (bigint (BigInteger. 1 (tagged-hash "BIP0340/challenge" (byte-array (concat (x-only big-r) (x-only public) message))))) order)
        big-s (rem (+' k (*' e d)) order)]
    (byte-array (concat (x-only big-r) (int->32-bytes big-s)))))

(doseq [[seckey aux message signature] bip340/signing]
  (when-not (Arrays/equals (encoding/hex-decode signature)
                           (schnorr-sign (encoding/hex-decode seckey) (encoding/hex-decode message) (encoding/hex-decode aux)))
    (throw (ex-info "schnorr-sign does not reproduce the BIP-340 signing vectors" {:seckey seckey}))))

(defn keys-for
  "The keys of a 32-byte `secret`: `:lightning` is the compressed public key hex, `:nostr` the x-only one."
  [secret]
  (let [point (.normalize (.multiply generator (BigInteger. 1 ^bytes secret)))
        public (byte-array (concat [(if (even-y? point) 2 3)] (x-only point)))]
    {:secret secret
     :lightning (encoding/hex-encode public)
     :nostr (encoding/hex-encode (x-only point))}))

(def alice (keys-for (byte-array (concat (byte-array 31) [(byte 1)]))))
(def bob (keys-for (byte-array (concat (byte-array 31) [(byte 2)]))))
(def charlie (keys-for (byte-array (concat (byte-array 31) [(byte 3)]))))

(defn lightning-sign
  "DER-hex ECDSA signature of the raw challenge `k1-hex`, as a wallet signs LUD-04."
  [{:keys [secret]} k1-hex]
  (let [signer (doto (ECDSASigner.)
                 (.init true (ECPrivateKeyParameters. (BigInteger. 1 ^bytes secret) domain)))
        [r s] (.generateSignature signer (encoding/hex-decode k1-hex))]
    (encoding/hex-encode (.getEncoded (DLSequence. (into-array ASN1Encodable [(ASN1Integer. r) (ASN1Integer. s)]))))))

(let [k1 (lnurl/random-hex)]
  (when-not (bitcoin/verify-signature k1 (:lightning alice) (lightning-sign alice k1))
    (throw (ex-info "lightning-sign produces signatures the verifier rejects" {}))))

(def ^:private bech32-gen [0x3b6a57b2 0x26508e6d 0x1ea119fa 0x3d4233dd 0x2a1462b3])

(defn- bech32-polymod
  [values]
  (reduce (fn [checksum value]
            (let [top (bit-shift-right checksum 25)
                  checksum (bit-xor (bit-shift-left (bit-and checksum 0x1ffffff) 5) value)]
              (reduce (fn [checksum i] (if (bit-test top i) (bit-xor checksum (nth bech32-gen i)) checksum))
                      checksum (range 5))))
          1 values))

(defn- from-5-bits
  "The bytes of the 5-bit `values` (BIP-173), nil unless the padding is canonical."
  [values]
  (let [[bytes acc bits] (reduce (fn [[bytes acc bits] value]
                                   (let [acc (+ (* acc 32) value)
                                         bits (+ bits 5)]
                                     (if (>= bits 8)
                                       [(conj bytes (bit-and (bit-shift-right acc (- bits 8)) 255))
                                        (bit-and acc (dec (bit-shift-left 1 (- bits 8))))
                                        (- bits 8)]
                                       [bytes acc bits])))
                                 [[] 0 0] values)]
    (when (and (< bits 5) (zero? (bit-and acc (bit-shift-left 255 (- 8 bits)))))
      bytes)))

(defn decode-lnurl
  "The URL inside a bech32 `lnurl` (LUD-01), nil when the string is not one."
  [lnurl]
  (let [s (str/lower-case lnurl)
        split (str/last-index-of s "1")
        hrp (subs s 0 split)
        data (mapv #(str/index-of "qpzry9x8gf2tvdw0s3jn54khce6mua7l" %) (subs s (inc split)))
        expanded (concat (map #(bit-shift-right (int %) 5) hrp) [0] (map #(bit-and (int %) 31) hrp))
        bytes (and (= "lnurl" hrp) (every? some? data) (= 1 (bech32-polymod (concat expanded data)))
                   (from-5-bits (drop-last 6 data)))]
    (when bytes (String. (byte-array bytes) "UTF-8"))))

(defn k1-of
  "The Challenge inside a Lightning `lnurl`."
  [lnurl]
  (second (re-find #"[?&]k1=([0-9a-f]+)" (decode-lnurl lnurl))))

(defn lightning-callback-params
  "What a wallet sends after scanning `lnurl`: query params with `k1` and the signature of `keys`."
  [lnurl keys]
  (let [k1 (k1-of lnurl)]
    {:k1 k1 :key (:lightning keys) :sig (lightning-sign keys k1)}))

(defn nostr-auth-event
  "A signed NIP-42 authentication event of `keys` for `challenge`."
  [{:keys [secret nostr]} {:keys [challenge created-at relay]}]
  (let [template {:pubkey nostr :created_at created-at :kind nostr-event/authentication-kind
                  :tags [["relay" relay]] :content challenge}
        event-id (nostr-event/event-id template)]
    (assoc template
           :id event-id
           :sig (encoding/hex-encode (schnorr-sign secret (encoding/hex-decode event-id) (byte-array 32))))))

(defn- handle-matches?
  [user handle exclude-user-id]
  (and (some? (:handle user))
       (some? handle)
       (= (str/lower-case (:handle user)) (str/lower-case handle))
       (not= exclude-user-id (:id user))))

(defrecord MemoryUsers [rows]
  users/UserRepository
  (add-user [_ user]
    (let [row (merge {:created-at (java.util.Date.)} user)]
      (swap! rows assoc (:id user) row)
      row))
  (update-user [_ user-id attributes]
    (swap! rows update user-id merge attributes)
    (get @rows user-id))
  (find-user-by-id [_ user-id] (get @rows user-id))
  (find-user-by-handle [_ handle]
    (first (filter #(handle-matches? % handle nil) (vals @rows))))
  (find-user-by-handle [_ handle exclude-user-id]
    (first (filter #(handle-matches? % handle exclude-user-id) (vals @rows))))
  (handle-available? [_ handle]
    (not-any? #(handle-matches? % handle nil) (vals @rows)))
  (handle-available? [_ handle exclude-user-id]
    (not-any? #(handle-matches? % handle exclude-user-id) (vals @rows)))
  (find-users-by-name [_ _] [])
  (find-users-by-name [_ _ _] [])
  (list-users [_] (vals @rows))
  (list-users [_ _] (vals @rows))
  (fuzzy-find-user [_ _] [])
  (fuzzy-find-user [_ _ _] []))

(defrecord MemoryIdentities [rows]
  identity-repo/IdentityRepository
  (find-identity [_ method pub-key] (get @rows [method (id/normalize-key pub-key)]))
  (identities-by-user [_ user-id] (filter #(= user-id (:user-id %)) (vals @rows)))
  (add-identity! [_ identity]
    (swap! rows assoc [(:method identity) (id/normalize-key (:pub-key identity))]
           (merge {:created-at (lc/now-ms) :last-used-at 0} identity))
    nil)
  (touch-identity! [_ method pub-key used-at]
    (swap! rows assoc-in [[method (id/normalize-key pub-key)] :last-used-at] used-at)
    nil)
  (remove-identity! [_ user-id method]
    (swap! rows (fn [rows] (into {} (remove #(and (= user-id (:user-id (val %)))
                                                 (= method (:method (val %))))
                                            rows))))
    nil))

(defn- claimable?
  [session-key now-ms challenge]
  (and (= session-key (:session-key challenge))
       (= :login (:purpose challenge))
       (some? (:used-at challenge))
       (nil? (:completed-at challenge))
       (> (:used-at challenge) (- now-ms lc/completion-window-ms))))

(defrecord MemoryChallenges [rows]
  challenge-repo/LoginChallengeRepository
  (find-challenge [_ challenge] (first (filter #(= challenge (:challenge %)) (vals @rows))))
  (add-challenge! [_ challenge]
    (swap! rows assoc (:id challenge) challenge)
    nil)
  (consume-challenge! [_ challenge-id {:keys [user-id used-at created-user]}]
    (let [claimed (volatile! nil)]
      (swap! rows (fn [rows]
                    (if-let [record (when (nil? (:used-at (get rows challenge-id))) (get rows challenge-id))]
                      (do (vreset! claimed (merge record {:used-at used-at :user-id user-id :created-user created-user}))
                          (assoc rows challenge-id @claimed))
                      rows)))
      @claimed))
  (set-challenge-user! [_ challenge-id user-id]
    (swap! rows update challenge-id assoc :user-id user-id)
    nil)
  (claim-challenge! [_ session-key now-ms]
    (let [claimed (volatile! nil)]
      (swap! rows (fn [rows]
                    (if-let [[id record] (->> rows
                                              (filter (comp #(claimable? session-key now-ms %) val))
                                              (sort-by (comp :used-at val) >)
                                              first)]
                      (do (vreset! claimed (assoc record :completed-at now-ms))
                          (assoc rows id @claimed))
                      rows)))
      @claimed)))

(defn stores
  "Fresh in-memory stores. `:now` holds nil (real clock) or the time the login code should see, in ms."
  []
  {:users (->MemoryUsers (atom {}))
   :identities (->MemoryIdentities (atom {}))
   :challenges (->MemoryChallenges (atom {}))
   :now (atom nil)})

(defn seed-user
  "A User that already exists, with one Lightning and one Nostr Identity when given `keys` maps."
  [{:keys [users identities]} admin? & keys]
  (let [user-id (UUID/randomUUID)]
    (users/add-user users {:id user-id :admin admin?})
    (doseq [{:keys [lightning nostr]} keys
            [method pub-key] [[:lightning lightning] [:nostr nostr]]]
      (identity-repo/add-identity! identities (id/->Identity user-id method pub-key nil 0)))
    user-id))

(defn route-deps
  "What the auth routes and the page layouts need, on in-memory stores."
  [{:keys [users identities challenges now] :as _stores} {:keys [root-url admin-keys]}]
  (let [use-cases {:challenges challenges
                   :identities identities
                   :users users
                   :gen-id #(UUID/randomUUID)
                   :generate-name name-generator/generate
                   :admin-keys (set (map id/normalize-key admin-keys))
                   :verify-signature bitcoin/verify-signature
                   :generate-challenge lnurl/random-hex
                   :now (fn [] (or @now (lc/now-ms)))}
        deps (merge {:user-repo users
                     :asset-url identity
                     :root-url root-url
                      :render web-helpers/render-html
                     :nostr-relays ["wss://relay.example"]
                     :generate-lnurl (partial lnurl/generate-lnurl root-url)
                     :find-challenge (partial challenge-repo/find-challenge challenges)
                     :issue-challenge-use-case (partial issue-challenge/issue-challenge-use-case use-cases)
                     :verify-lightning-login-use-case (partial verify-login/verify-lightning-login-use-case use-cases)
                     :verify-nostr-login-use-case (partial verify-login/verify-nostr-login-use-case use-cases)
                     :complete-login-use-case (partial complete-login/complete-login-use-case use-cases)
                     :linked-identities-use-case (partial linked-identities/linked-identities-use-case use-cases)
                     :unlink-identity-use-case (partial linked-identities/unlink-identity-use-case use-cases)})]
    (assoc deps :with-layout web-helpers/with-layout
                :with-new-layout web-helpers/with-new-layout)))

(defn app
  "The real HTTP stack of the app on in-memory stores: core and auth routes, guards, session cookie."
  [stores {:keys [root-url admin-keys]}]
  (core-routes/handler
    (memory-store (atom {}))
    (core-routes/merge-routers (auth-routes/router (route-deps stores {:root-url root-url :admin-keys admin-keys}))
                               (core-routes/router (route-deps stores {:root-url root-url :admin-keys admin-keys})))
    {:root-url root-url
     :find-user-by-id (partial users/find-user-by-id (:users stores))}))

(defn start-app
  "Serves `(app stores options)` on a free port. Returns a map with `:root-url` and `:stop`."
  [stores options]
  (let [handler (promise)
        server (hk-server/run-server (fn [req] ((deref handler) req)) {:port 0 :legacy-return-value? false})]
    (deliver handler (app stores (assoc options :root-url (str "http://localhost:" (hk-server/server-port server)))))
    {:root-url (str "http://localhost:" (hk-server/server-port server))
     :stop (fn []
             (deref (hk-server/server-stop! server) 5000 nil)
             nil)}))

(defn client
  []
  (-> (HttpClient/newBuilder) (.version HttpClient$Version/HTTP_1_1) (.followRedirects HttpClient$Redirect/NEVER) .build))

(defn request
  "One HTTP request. `options`: `:cookie` (Cookie header value), `:headers`, `:body`. Returns `:status`, `:headers` (the
  few names the tests read, lower-case), `:body` and `:set-cookie`."
  ([client method url]
   (request client method url nil))
  ([client method url {:keys [cookie headers body]}]
   (let [builder (doto (HttpRequest/newBuilder)
                   (.uri (URI/create url))
                   (.method (str/upper-case (name method))
                            (if body (HttpRequest$BodyPublishers/ofString body) (HttpRequest$BodyPublishers/noBody))))
         builder (reduce (fn [builder [name value]] (.header builder name value)) builder headers)
         builder (if cookie (.header builder "Cookie" cookie) builder)
         response (.send client (.build builder) (HttpResponse$BodyHandlers/ofString))]
     {:status (.statusCode response)
       :headers (into {} (keep (fn [k] (when-let [v (.orElse (.firstValue (.headers response) k) nil)] [(.toLowerCase k) v]))
                            ["location" "content-type" "max-age"]))
       :body (.body response)
       :set-cookie (first (.allValues (.headers response) "set-cookie"))})))

(defn session-cookie
  "The Cookie header that `set-cookie` asks for, nil when it ends the session."
  [set-cookie]
  (when-let [value (and set-cookie (not (str/includes? set-cookie "Max-Age=0"))
                        (re-find #"ring-session=[^;]*" set-cookie))]
    value))

(defn browser
  "Sends requests that keep the session cookie, like a browser. Returns the response with `:cookie`, the
  Cookie header the browser holds afterwards."
  [client root-url]
  (let [cookie (atom nil)]
    (fn send
      ([method path]
        (send method path nil))
      ([method path options]
       (let [response (request client method (str root-url path) (cond-> options @cookie (assoc :cookie @cookie)))
             next (if (:set-cookie response) (session-cookie (:set-cookie response)) @cookie)]
         (reset! cookie next)
         (assoc response :cookie next))))))

(defn datastar-headers
  []
  {:headers {"Datastar-Request" "true"}})

(defn lnurl-of
  "The LNURL in the `body` of a Lightning challenge response."
  [body]
  (some-> (re-find #"lightning:(lnurl1[a-z0-9]+)" body) second))

(defn json-of
  [text]
  (read-json text))

(defn signals-of
  "The signals of the first `datastar-patch-signals` event in an SSE `body`."
  [body]
  (some-> (re-find #"data: signals (.*)" body) second json-of walk/keywordize-keys))

(defn wait-for
  "Derefs `thunk` until it returns truthy, at most `timeout-ms`."
  [thunk timeout-ms]
  (let [deadline (+ (System/currentTimeMillis) timeout-ms)]
    (loop []
      (or (thunk)
          (when (< (System/currentTimeMillis) deadline)
            (Thread/sleep 20)
            (recur))))))

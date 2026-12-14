(ns galt.auth.domain.use-cases.verify-login
  (:require [galt.auth.domain.identity :as id]
            [galt.auth.domain.identity-repository :as identities]
            [galt.auth.domain.login-challenge :as lc]
            [galt.auth.domain.login-challenge-repository :as challenges]
            [galt.auth.domain.nostr-event :as nostr-event]
            [galt.users.domain.handle :as handle]
            [galt.users.domain.user-repository :as users]))

(defn- key-outcome
  "What accepting this verified key would do, before any write: `[:ok outcome]` or `[:error reason]`."
  [{:keys [identities gen-id admin-keys]} {:keys [method purpose user-id]} key]
  (let [key (id/normalize-key key)
        owner (:user-id (identities/find-identity identities method key))
        admin? (and (= :lightning method) (contains? admin-keys key))]
    (cond
      (= :link purpose)
      (cond
        (and owner (not= owner user-id)) [:error :auth/err-key-already-linked]
        (and (nil? owner) (some #(= method (:method %)) (identities/identities-by-user identities user-id)))
        [:error (if (= :lightning method) :auth/err-already-has-lightning :auth/err-already-has-nostr)]
        :else [:ok {:kind :link :user-id user-id :key key}])

      (some? owner)
      [:ok {:kind :existing :user-id owner :key key :promote-admin? admin?}]

      :else
      [:ok {:kind :new :user-id (gen-id) :key key :admin? admin?}])))

(defn- add-user-with-generated-profile!
  "Creates the User with a generated name and a Handle derived from it. A concurrent
  insert may claim the Handle between the availability check and the insert; the
  repository reports that as `users/handle-conflict`, then the next numeric suffix
  is tried."
  [{:keys [users generate-name]} user-id admin?]
  (let [name (generate-name (str user-id))
        base (handle/derive-handle name)]
    (loop [claimed #{}]
      (let [candidate (handle/unique-handle
                       base
                       #(or (contains? claimed %)
                            (not (users/handle-available? users %))))
            outcome (users/add-user users {:id user-id :admin admin? :name name :handle candidate})]
        (when (= users/handle-conflict outcome)
          (recur (conj claimed candidate)))))))

(defn- apply-outcome!
  "Creates, links or promotes once the Challenge is claimed."
  [{:keys [identities users] :as deps} {:keys [kind user-id method key admin? promote-admin?]}]
  (case kind
    :link (identities/add-identity! identities (id/->Identity user-id method key nil nil))
    :new (do (add-user-with-generated-profile! deps user-id admin?)
             (identities/add-identity! identities (id/->Identity user-id method key nil nil)))
    :existing (when promote-admin?
                (users/update-user users user-id {:admin true})))
  nil)

(defn- verify-and-accept!
  [{:keys [challenges identities now] :or {now lc/now-ms} :as deps} challenge-hex method verified-key]
  (if-let [{:keys [used-at] :as record} (challenges/find-challenge challenges challenge-hex)]
    (let [now-ms (now)]
      (cond
        (not= method (:method record)) [:error :auth/err-unknown-challenge]
        (some? used-at) [:error :auth/err-challenge-used]
        (> now-ms (:expires-at record)) [:error :auth/err-challenge-expired]
        (nil? verified-key) [:error :auth/err-invalid-signature]
        :else
        (let [[status outcome] (key-outcome deps record verified-key)]
          (if (= :error status)
            [:error outcome]
            (let [created? (= :new (:kind outcome))]
              (if (challenges/consume-challenge! challenges (:id record)
                                                   (cond-> {:used-at now-ms :created-user created?}
                                                     (not created?) (assoc :user-id (:user-id outcome))))
                (do (apply-outcome! deps (assoc outcome :method (:method record)))
                    (when created?
                      (challenges/set-challenge-user! challenges (:id record) (:user-id outcome)))
                    (identities/touch-identity! identities (:method record) (:key outcome) now-ms)
                    [:ok record])
                [:error :auth/err-challenge-used]))))))
    [:error :auth/err-unknown-challenge]))

(defn verify-lightning-login-use-case
  "Accepts the LUD-04 callback of a wallet: proves control of `key` over the Challenge `k1` with `sig`."
  [{:keys [verify-signature] :as deps} {:keys [k1 key sig]}]
  (verify-and-accept! deps
                      k1
                      :lightning
                      (when (and (id/valid-key? :lightning key) (string? k1) (string? sig)
                                 (verify-signature k1 key sig))
                        key)))

(defn verify-nostr-login-use-case
  "Accepts a signed NIP-42 event whose content is the Challenge."
  [{:keys [now] :or {now lc/now-ms} :as deps} {:keys [event]}]
  (if (and (map? event) (string? (:content event)))
    (verify-and-accept! deps (:content event) :nostr
                        (nostr-event/verified-pubkey event (:content event) (now)))
    [:error :auth/err-invalid-event]))

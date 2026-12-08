(ns galt.auth.domain.use-cases.verify-login
  (:require [galt.auth.domain.identity :as id]
            [galt.auth.domain.identity-repository :as identities]
            [galt.auth.domain.login-challenge :as lc]
            [galt.auth.domain.login-challenge-repository :as challenges]
            [galt.auth.domain.nostr-event :as nostr-event]
            [galt.users.domain.user-repository :as users]))

(defn- accept-key!
  "Makes the verified key belong to a User. Returns [user-id created?] or the reason it was refused."
  [{:keys [identities users gen-id admin-keys]} {:keys [method purpose user-id]} key]
  (let [key (id/normalize-key key)
        owner (:user-id (identities/find-identity identities method key))]
    (cond
      (= :link purpose)
      (cond
        (nil? owner) (do (identities/add-identity! identities (id/->Identity user-id method key nil nil))
                         [user-id false])
        (= owner user-id) [user-id false]
        :else "This key is already linked to another account")

      (some? owner)
      (do (when (and (= :lightning method) (contains? admin-keys key))
            (users/update-user users owner {:admin true}))
          [owner false])

      :else
      (let [new-id (gen-id)]
        (users/add-user users {:id new-id
                               :admin (and (= :lightning method) (contains? admin-keys key))})
        (identities/add-identity! identities (id/->Identity new-id method key nil nil))
        [new-id true]))))

(defn- verify-and-accept!
  [{:keys [challenges identities now] :or {now lc/now-ms} :as deps} challenge-hex verified-key]
  (if-let [{:keys [used-at] :as record} (challenges/find-challenge challenges challenge-hex)]
    (let [now-ms (now)]
      (cond
        (some? used-at) [:error "Challenge already used"]
        (> now-ms (:expires-at record)) [:error "Challenge expired"]
        (nil? verified-key) [:error "Invalid signature"]
        :else
        (let [accepted (accept-key! deps record verified-key)]
          (if (string? accepted)
            [:error accepted]
            (let [[user-id created?] accepted]
              (if (challenges/consume-challenge! challenges (:id record) {:user-id user-id
                                                                          :used-at now-ms
                                                                          :created-user created?})
                (do (identities/touch-identity! identities (:method record) (id/normalize-key verified-key) now-ms)
                    [:ok record])
                [:error "Challenge already used"]))))))
    [:error "Unknown challenge"]))

(defn verify-lightning-login-use-case
  "Accepts the LUD-04 callback of a wallet: proves control of `key` over the Challenge `k1` with `sig`."
  [{:keys [verify-signature now] :or {now lc/now-ms} :as deps} {:keys [k1 key sig]}]
  (verify-and-accept! deps
                      k1
                      (when (and (id/valid-key? :lightning key) (string? k1) (string? sig)
                                 (verify-signature k1 key sig))
                        key)))

(defn verify-nostr-login-use-case
  "Accepts a signed NIP-42 event whose content is the Challenge."
  [{:keys [now] :or {now lc/now-ms} :as deps} {:keys [event]}]
  (if (and (map? event) (string? (:content event)))
    (verify-and-accept! deps (:content event) (nostr-event/verified-pubkey event (:content event) (now)))
    [:error "Invalid event"]))

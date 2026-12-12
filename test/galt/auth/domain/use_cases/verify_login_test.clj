(ns galt.auth.domain.use-cases.verify-login-test
  (:require
   [clojure.test :refer [deftest is]]
   [galt.auth.domain.login-challenge-repository :as challenge-repo]
   [galt.auth.domain.use-cases.issue-challenge :as issue-challenge]
   [galt.auth.domain.use-cases.verify-login :as verify-login]
   [galt.auth.support :as support :refer [alice]]
   [galt.core.infrastructure.bitcoin.bouncy-castle-verify :as bitcoin]
   [galt.core.infrastructure.bitcoin.lnurl :as lnurl]
   [galt.users.domain.profile :as profile]
   [galt.users.domain.user-repository :as users]))

(defn- use-cases
  [{:keys [challenges identities users]} & [overrides]]
  (merge {:challenges challenges
          :identities identities
          :users users
          :gen-id (fn [] (random-uuid))
          :generate-name (fn [_] "Spotless Source")
          :generate-challenge lnurl/random-hex
          :admin-keys #{}
          :verify-signature bitcoin/verify-signature}
         overrides))

(defn- login!
  [deps]
  (let [[_ {:keys [challenge]}] (issue-challenge/issue-challenge-use-case
                                 deps
                                 {:method :lightning :purpose :login :session-key "session"})]
    (verify-login/verify-lightning-login-use-case
     deps
     {:k1 challenge
      :key (:lightning alice)
      :sig (support/lightning-sign alice challenge)})))

(defn- created-users
  [stores]
  (vals @(:rows (:users stores))))

(defn- fk-enforcing-challenges
  "The production login_challenges.user_id foreign key, for the in-memory stores."
  [users challenges]
  (reify challenge-repo/LoginChallengeRepository
    (find-challenge [_ challenge] (challenge-repo/find-challenge challenges challenge))
    (add-challenge! [_ challenge] (challenge-repo/add-challenge! challenges challenge))
    (consume-challenge! [_ challenge-id claimed]
      (when-let [user-id (:user-id claimed)]
        (is (users/find-user-by-id users user-id)
            "Challenge user_id must reference an existing User"))
      (challenge-repo/consume-challenge! challenges challenge-id claimed))
    (set-challenge-user! [_ challenge-id user-id]
      (is (users/find-user-by-id users user-id)
          "Challenge user_id must reference an existing User")
      (challenge-repo/set-challenge-user! challenges challenge-id user-id))
    (claim-challenge! [_ session-key now-ms]
      (challenge-repo/claim-challenge! challenges session-key now-ms))))

(deftest a-new-user-exists-before-the-challenge-references-them
  (let [stores (support/stores)
        deps (use-cases (assoc stores :challenges
                               (fk-enforcing-challenges (:users stores) (:challenges stores))))
        [status] (login! deps)
        created (created-users stores)
        challenge (-> stores :challenges :rows deref vals first)]
    (is (= :ok status))
    (is (= 1 (count created)))
    (is (= (:id (first created)) (:user-id challenge)))))

(deftest lightning-login-does-not-need-an-injected-clock
  (let [stores (support/stores)
        deps (use-cases stores)]
    (is (= :ok (first (login! deps))))
    (is (= 1 (count (created-users stores))))))

(deftest a-new-user-persists-the-generated-name-and-derived-handle
  (let [stores (support/stores)
        [status] (login! (use-cases stores))
        [user] (created-users stores)]
    (is (= :ok status))
    (is (= "Spotless Source" (:name user)))
    (is (= "SpotlessSource" (:handle user)))
    (is (profile/valid-name? (:name user)))
    (is (profile/valid-handle? (:handle user)))))

(deftest a-colliding-handle-gets-the-lowest-free-numeric-suffix
  (let [stores (support/stores)
        _ (users/add-user (:users stores) {:id (random-uuid)
                                           :name "Existing"
                                           :handle "spotlesssource"})
        [status] (login! (use-cases stores))
        created (first (filter #(= "Spotless Source" (:name %)) (created-users stores)))]
    (is (= :ok status))
    (is (= "SpotlessSource2" (:handle created)))))

(defn- flaky-add-user
  [users attempts]
  (reify users/UserRepository
    (add-user [_ user]
      (swap! attempts conj (:handle user))
      (if (= 1 (count @attempts))
        users/handle-conflict
        (users/add-user users user)))
    (update-user [_ user-id attributes] (users/update-user users user-id attributes))
    (find-user-by-id [_ id] (users/find-user-by-id users id))
    (find-user-by-handle [_ handle] (users/find-user-by-handle users handle))
    (find-user-by-handle [_ handle exclude-user-id]
      (users/find-user-by-handle users handle exclude-user-id))
    (handle-available? [_ handle] (users/handle-available? users handle))
    (handle-available? [_ handle exclude-user-id]
      (users/handle-available? users handle exclude-user-id))
    (find-users-by-name [_ s] (users/find-users-by-name users s))
    (find-users-by-name [_ s group-id] (users/find-users-by-name users s group-id))
    (list-users [_] (users/list-users users))
    (list-users [_ params] (users/list-users users params))
    (fuzzy-find-user [_ s] (users/fuzzy-find-user users s))
    (fuzzy-find-user [_ s group-id] (users/fuzzy-find-user users s group-id))))

(deftest a-concurrent-handle-conflict-retries-with-the-next-suffix
  (let [stores (support/stores)
        attempts (atom [])
        flaky (flaky-add-user (:users stores) attempts)
        [status] (login! (use-cases stores {:users flaky}))
        [user] (created-users stores)]
    (is (= :ok status))
    (is (= ["SpotlessSource" "SpotlessSource2"] @attempts))
    (is (= "Spotless Source" (:name user)))
    (is (= "SpotlessSource2" (:handle user)))))

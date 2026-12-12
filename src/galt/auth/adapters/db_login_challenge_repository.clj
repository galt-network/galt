(ns galt.auth.adapters.db-login-challenge-repository
  (:require [galt.auth.domain.login-challenge :as lc]
            [galt.auth.domain.login-challenge-repository :refer [LoginChallengeRepository]]
            [galt.core.adapters.db-access :refer [query-one]]
            [galt.core.adapters.db-result-transformations :refer [plain-row]]))

(defn- row->challenge
  [row]
  (some-> row
          plain-row
          (update :method keyword)
           (update :purpose keyword)
           lc/map->LoginChallenge))

(defn- newest-verified-login
  [session-key now-ms]
  {:select [:id]
   :from [:login_challenges]
   :where [:and
           [:= :session_key session-key]
           [:= :purpose "login"]
           [:!= :used_at nil]
           [:is :completed_at nil]
           [:> :used_at (- now-ms lc/completion-window-ms)]]
   :order-by [[:used_at :desc]]
   :limit 1})

(defrecord DbLoginChallengeRepository [db-access]
  LoginChallengeRepository

  (find-challenge [_ challenge]
    (->> {:select [:*] :from [:login_challenges] :where [:= :challenge challenge]}
         (query-one db-access ,,,)
         row->challenge))

  (add-challenge! [_ {:keys [id method purpose challenge user-id session-key expires-at]}]
    (when (zero? (rand-int 100))
      (query-one db-access {:delete-from :login_challenges
                            :where [:< :expires_at (- expires-at (* 60 60 1000))]}))
    (query-one db-access {:insert-into [:login_challenges]
                          :values [{:id id
                                    :method (name method)
                                    :purpose (name purpose)
                                    :challenge challenge
                                    :user-id user-id
                                    :session-key session-key
                                    :expires-at expires-at}]})
    nil)

  (consume-challenge! [_ challenge-id {:keys [user-id used-at created-user]}]
    (->> {:update :login_challenges
          :set {:used_at used-at :user_id user-id :created_user created-user}
          :where [:and [:= :id challenge-id] [:is :used_at nil]]
          :returning [:*]}
         (query-one db-access ,,,)
         row->challenge))

  (set-challenge-user! [_ challenge-id user-id]
    (query-one db-access {:update :login_challenges
                          :set {:user_id user-id}
                          :where [:= :id challenge-id]})
    nil)

  (claim-challenge! [_ session-key now-ms]
    (->> {:update :login_challenges
          :set {:completed_at now-ms}
          :where [:in :id (newest-verified-login session-key now-ms)]
          :returning [:*]}
         (query-one db-access ,,,)
         row->challenge)))

(defn new-db-login-challenge-repository
  [db-access]
  (->DbLoginChallengeRepository db-access))

(ns galt.auth.domain.login-challenge-repository
  (:require [galt.auth.domain.login-challenge]))

(defprotocol LoginChallengeRepository
  (find-challenge [this challenge])
  (add-challenge! [this challenge])
  (consume-challenge! [this challenge-id {:keys [user-id used-at created-user]}])
  (set-challenge-user! [this challenge-id user-id])
  (claim-challenge! [this session-key now-ms]))

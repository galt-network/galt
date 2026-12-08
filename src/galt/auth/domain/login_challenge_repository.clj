(ns galt.auth.domain.login-challenge-repository
  (:require [galt.auth.domain.login-challenge]))

(defprotocol LoginChallengeRepository
  (find-challenge [this challenge])
  (add-challenge! [this challenge])
  (consume-challenge! [this challenge-id {:keys [user-id used-at created-user]}])
  (claim-challenge! [this session-key now-ms]))

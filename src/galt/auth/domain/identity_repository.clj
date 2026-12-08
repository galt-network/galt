(ns galt.auth.domain.identity-repository
  (:require [galt.auth.domain.identity]))

(defprotocol IdentityRepository
  (find-identity [this method pub-key])
  (identities-by-user [this user-id])
  (add-identity! [this identity])
  (touch-identity! [this method pub-key used-at])
  (remove-identity! [this user-id method]))

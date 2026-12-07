(ns galt.users.domain.entities.user)

(defrecord User [id pub-key name slug avatar description location-id admin created-at])

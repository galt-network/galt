(ns galt.core.domain.entities.asset)

(defrecord Asset [id
                 sha256
                 content-type
                 size
                 original-filename
                 storage-key
                 visibility
                 owner-user-id
                 module
                 created-at])

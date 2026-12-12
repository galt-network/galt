(ns galt.groups.domain.entities.group-join-request
  "A pending ask from a User to become a Member of a Group.")

(defrecord GroupJoinRequest [group-id user-id created-at])

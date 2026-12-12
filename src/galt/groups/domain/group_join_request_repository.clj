(ns galt.groups.domain.group-join-request-repository)

(defprotocol GroupJoinRequestRepository
  (add-join-request
    [this group-id user-id]
    "Record a pending request from a User to join a Group. Idempotent: asking
    again leaves exactly one request.")
  (find-join-request [this group-id user-id])
  (delete-join-request
    [this group-id user-id]
    "Clear the pending request, if any. Approving and declining both use this.")
  (list-join-requests
    [this group-id]
    "Every pending requester of the Group with :id, :name, :handle, :avatar and
    :requested-at, oldest first."))

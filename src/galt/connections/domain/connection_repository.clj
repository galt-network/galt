(ns galt.connections.domain.connection-repository)

(defprotocol ConnectionRepository
  (find-connection
    [this user-id other-user-id]
    "The single row for the unordered pair of Users, whichever of them asked.
    nil when they have no relationship.")
  (request-connection
    [this requester-id addressee-id]
    [this requester-id addressee-id note]
    "Create a pending Connection request with an optional note. If the addressee
    already has a pending request to the requester, promote that existing row to
    accepted instead of inserting a duplicate. Returns the resulting Connection row.")
  (accept-connection
    [this requester-id addressee-id]
    "Accept a pending request from requester-id to addressee-id. Returns the
    accepted row, or nil when addressee-id is not the recipient of such a
    pending request.")
  (deny-connection
    [this requester-id addressee-id]
    "Delete a pending request from requester-id to addressee-id so the requester
    may ask again later. Returns the deleted row, or nil when addressee-id is
    not the recipient of such a pending request.")
  (accept-all-incoming
    [this addressee-id]
    "Accept every pending incoming request addressed to addressee-id. Returns
    the accepted rows.")
  (deny-all-incoming
    [this addressee-id]
    "Delete every pending incoming request addressed to addressee-id. Returns
    the deleted rows.")
  (list-people
    [this params]
    "A page of accepted Connections of :user-id as other Users, ordered by name.
    Supports :viewer-id for :mutual? flags, :query over name/@handle,
    :common-only? for mutual-only filtering, and :offset/:limit.")
  (count-people
    [this params]
    "The number of accepted Connections matching the same filters as
    list-people (without pagination).")
  (list-incoming-requests
    [this params]
    "A page of pending incoming requests for :addressee-id, newest first, with
    each requester's Profile details. Supports :offset/:limit.")
  (count-incoming-requests
    [this addressee-id]
    "The number of pending incoming requests addressed to addressee-id."))

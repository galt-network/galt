(ns galt.groups.domain.group-invitation-repository)

(defprotocol GroupInvitationRepository
  (add-invitation
    [this group-id user-id inviter-id]
    "Record a pending invitation from a Founder or Admin to a User. Idempotent:
    inviting the same User again leaves exactly one invitation.")
  (find-invitation [this group-id user-id])
  (delete-invitation
    [this group-id user-id]
    "Clear the pending invitation, if any. Accepting, declining and approving a
    join request all use this.")
  (list-invitations
    [this group-id]
    "Every pending invitee of the Group with :id, :name, :handle, :avatar and
    :invited-at, oldest first."))

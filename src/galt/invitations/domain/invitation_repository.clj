(ns galt.invitations.domain.invitation-repository)

(defprotocol InvitationRepository
  (invitation-by-id [this id])
  (invitations-by-user [this user-id])
  (add-invitation [this invitation]))

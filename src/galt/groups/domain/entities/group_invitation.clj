(ns galt.groups.domain.entities.group-invitation
  "A pending ask from a Group's Founder or Admin to a User to become a Member
  of that Group. It is not a platform Invitation, which admits a person to
  GALT itself.")

(defrecord GroupInvitation [group-id user-id inviter-id created-at])

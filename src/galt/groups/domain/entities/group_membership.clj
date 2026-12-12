(ns galt.groups.domain.entities.group-membership
  "A User's membership of a Group and the role matrix for Group actions.")

(defrecord GroupMembership [user-id group-id role])

(defn new-group-membership [user-id group-id role]
  (->GroupMembership user-id group-id (keyword role)))

(def roles [:founder :admin :member])

(def ^:private founder-or-admin #{:founder :admin})
(def ^:private member-roles #{:admin :member})
(def ^:private removable-by-founder #{:admin :member})

(defn- role-of
  [membership-or-role]
  (cond
    (keyword? membership-or-role) membership-or-role
    (map? membership-or-role) (:role membership-or-role)))

(defn allowed-action?
  "True when `membership` may perform `action` on its Group.

  `membership` is nil for a signed-in User who is not a Member; anonymous
  visitors are handled by the handler, which sends them to log in. For
  :remove-member, `target` is the GroupMembership (or role keyword) of the User
  being removed.

  Founder: edit, delete/reestablish, invite, manage join requests, remove
  Admins and Members; cannot leave.
  Admin: edit, invite, manage join requests, leave, remove Members only.
  Member: view and leave.
  Non-member: view and request to join."
  ([membership action]
   (allowed-action? membership action nil))
  ([membership action target]
   (let [role (role-of membership)
         target-role (role-of target)]
     (case action
       :view true
       :edit (contains? founder-or-admin role)
       :delete (= :founder role)
       :reestablish (= :founder role)
       :invite (contains? founder-or-admin role)
       :manage-join-requests (contains? founder-or-admin role)
       :leave (contains? member-roles role)
       :remove-member (or (and (= :founder role)
                               (contains? removable-by-founder target-role))
                          (and (= :admin role) (= :member target-role)))
       :request-join (nil? role)
       false))))

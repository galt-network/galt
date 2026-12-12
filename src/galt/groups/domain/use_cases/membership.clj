(ns galt.groups.domain.use-cases.membership
  "Join requests, invitations, leaving a Group and removing Members.

  Every decision reads the actor's and the target's roles from the
  repositories; nothing about either role comes from the request."
  (:require
    [galt.groups.domain.entities.group-membership :refer [allowed-action?]]))

(defn- manager?
  [membership]
  (allowed-action? membership :edit))

(defn- hidden-from?
  "A soft-deleted Group is visible and operable only by its Founder."
  [group membership]
  (and (:deleted-at group)
       (not (allowed-action? membership :reestablish))))

(defn request-to-join-use-case
  "A signed-in non-member asks to join an existing Group. Asking again is
  idempotent and leaves one pending request."
  [{:keys [find-group-by-id find-membership-by-user find-join-request add-join-request]}
   {:keys [group-id user-id]}]
  (if-let [group (find-group-by-id group-id)]
    (let [membership (find-membership-by-user group-id user-id)]
      (cond
        (hidden-from? group membership)
        [:error nil {:not-found true}]

        (not (allowed-action? membership :request-join))
        [:error nil {:forbidden true
                     :message "You are already a Member of this Group"}]

        :else
        (if-let [request (find-join-request group-id user-id)]
          [:ok request nil]
          [:ok (add-join-request group-id user-id) nil])))
    [:error nil {:not-found true}]))

(defn approve-join-request-use-case
  "A Founder or Admin turns a pending request into a :member membership. An
  overlapping pending invitation for the same Group and User is cleared in the
  same step."
  [{:keys [find-group-by-id find-membership-by-user find-join-request
           add-user-to-group delete-join-request delete-invitation]}
   {:keys [group-id actor-id user-id]}]
  (if-let [group (find-group-by-id group-id)]
    (let [actor (find-membership-by-user group-id actor-id)]
      (cond
        (hidden-from? group actor)
        [:error nil {:not-found true}]

        (not (manager? actor))
        [:error nil {:forbidden true
                     :message "You are not allowed to manage join requests"}]

        (find-membership-by-user group-id user-id)
        [:error nil {:conflict :already-member
                     :message "This User is already a Member of the Group"}]

        (nil? (find-join-request group-id user-id))
        [:error nil {:not-found true
                     :message "There is no pending join request from this User"}]

        :else
        (do
          (add-user-to-group group-id user-id :member)
          (delete-join-request group-id user-id)
          (delete-invitation group-id user-id)
          [:ok {:group-id group-id :user-id user-id} nil])))
    [:error nil {:not-found true}]))

(defn invite-user-use-case
  "A Founder or Admin invites an existing non-member User. Inviting the same
  User again leaves the pending invitation and its first inviter unchanged."
  [{:keys [find-group-by-id find-membership-by-user find-user-by-id
           find-invitation add-invitation]}
   {:keys [group-id actor-id user-id]}]
  (if-let [group (find-group-by-id group-id)]
    (let [actor (find-membership-by-user group-id actor-id)]
      (cond
        (hidden-from? group actor)
        [:error nil {:not-found true}]

        (not (allowed-action? actor :invite))
        [:error nil {:forbidden true
                     :message "You are not allowed to invite Users to this Group"}]

        (nil? (find-user-by-id user-id))
        [:error nil {:not-found true
                     :message "User not found"}]

        (find-membership-by-user group-id user-id)
        [:error nil {:conflict :already-member
                     :message "This User is already a Member of the Group"}]

        :else
        (if-let [invitation (find-invitation group-id user-id)]
          [:ok invitation nil]
          [:ok (add-invitation group-id user-id actor-id) nil])))
    [:error nil {:not-found true}]))

(defn accept-invitation-use-case
  "The invited User joins as a :member. Any pending invitation and join request
  for the same Group and User are cleared, even when the User already joined by
  another path."
  [{:keys [find-group-by-id find-membership-by-user find-invitation
           add-user-to-group delete-invitation delete-join-request]}
   {:keys [group-id user-id]}]
  (if-let [group (find-group-by-id group-id)]
    (cond
      (hidden-from? group (find-membership-by-user group-id user-id))
      [:error nil {:not-found true}]

      (find-invitation group-id user-id)
      (do
        (add-user-to-group group-id user-id :member)
        (delete-invitation group-id user-id)
        (delete-join-request group-id user-id)
        [:ok {:group-id group-id :user-id user-id} nil])

      :else
      [:error nil {:not-found true
                   :message "There is no pending invitation for this User"}])
    [:error nil {:not-found true}]))

(defn decline-invitation-use-case
  "The invited User clears their pending invitation without joining."
  [{:keys [find-group-by-id find-membership-by-user find-invitation
           delete-invitation]}
   {:keys [group-id user-id]}]
  (if-let [group (find-group-by-id group-id)]
    (cond
      (hidden-from? group (find-membership-by-user group-id user-id))
      [:error nil {:not-found true}]

      (find-invitation group-id user-id)
      (do
        (delete-invitation group-id user-id)
        [:ok {:group-id group-id :user-id user-id} nil])

      :else
      [:error nil {:not-found true
                   :message "There is no pending invitation for this User"}])
    [:error nil {:not-found true}]))

(defn decline-join-request-use-case
  "A Founder or Admin clears a pending request without adding the User."
  [{:keys [find-group-by-id find-membership-by-user delete-join-request]}
   {:keys [group-id actor-id user-id]}]
  (if-let [group (find-group-by-id group-id)]
    (let [actor (find-membership-by-user group-id actor-id)]
      (cond
        (hidden-from? group actor)
        [:error nil {:not-found true}]

        (not (manager? actor))
        [:error nil {:forbidden true
                     :message "You are not allowed to manage join requests"}]

        :else
        (do
          (delete-join-request group-id user-id)
          [:ok {:group-id group-id :user-id user-id} nil])))
    [:error nil {:not-found true}]))

(defn leave-group-use-case
  "An Admin or Member removes their own membership. The Founder cannot leave."
  [{:keys [find-group-by-id find-membership-by-user remove-user-from-group]}
   {:keys [group-id user-id]}]
  (if-let [group (find-group-by-id group-id)]
    (let [membership (find-membership-by-user group-id user-id)]
      (cond
        (hidden-from? group membership)
        [:error nil {:not-found true}]

        (nil? membership)
        [:error nil {:forbidden true
                     :message "You are not a Member of this Group"}]

        (not (allowed-action? membership :leave))
        [:error nil {:forbidden true
                     :message "The Founder cannot leave the Group"}]

        :else
        (do
          (remove-user-from-group group-id user-id)
          [:ok {:group-id group-id :user-id user-id} nil])))
    [:error nil {:not-found true}]))

(defn remove-member-use-case
  "A Founder removes an Admin or Member; an Admin removes a Member only. The
  target role is read from the Group's membership record."
  [{:keys [find-group-by-id find-membership-by-user remove-user-from-group]}
   {:keys [group-id actor-id user-id]}]
  (if-let [group (find-group-by-id group-id)]
    (let [actor (find-membership-by-user group-id actor-id)
          target (find-membership-by-user group-id user-id)]
      (cond
        (hidden-from? group actor)
        [:error nil {:not-found true}]

        (not (manager? actor))
        [:error nil {:forbidden true
                     :message "You are not allowed to remove Members"}]

        (nil? target)
        [:error nil {:not-found true
                     :message "This User is not a Member of the Group"}]

        (not (allowed-action? actor :remove-member target))
        [:error nil {:forbidden true
                     :message "You are not allowed to remove this Member"}]

        :else
        (do
          (remove-user-from-group group-id user-id)
          [:ok {:group-id group-id :user-id user-id} nil])))
    [:error nil {:not-found true}]))

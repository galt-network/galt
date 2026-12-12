(ns galt.groups.domain.use-cases.membership
  "Join requests, leaving a Group and removing Members.

  Every decision reads the actor's and the target's roles from the
  repositories; nothing about either role comes from the request."
  (:require
    [galt.groups.domain.entities.group-membership :refer [allowed-action?]]))

(defn- manager?
  [membership]
  (allowed-action? membership :edit))

(defn request-to-join-use-case
  "A signed-in non-member asks to join an existing Group. Asking again is
  idempotent and leaves one pending request."
  [{:keys [find-group-by-id find-membership-by-user find-join-request add-join-request]}
   {:keys [group-id user-id]}]
  (if-not (find-group-by-id group-id)
    [:error nil {:not-found true}]
    (let [membership (find-membership-by-user group-id user-id)]
      (cond
        (not (allowed-action? membership :request-join))
        [:error nil {:forbidden true
                     :message "You are already a Member of this Group"}]

        :else
        (if-let [request (find-join-request group-id user-id)]
          [:ok request nil]
          [:ok (add-join-request group-id user-id) nil])))))

(defn cancel-join-request-use-case
  "A User clears their own pending request. Cancelling nothing is harmless."
  [{:keys [find-group-by-id delete-join-request]}
   {:keys [group-id user-id]}]
  (if-not (find-group-by-id group-id)
    [:error nil {:not-found true}]
    (do
      (delete-join-request group-id user-id)
      [:ok {:group-id group-id :user-id user-id} nil])))

(defn approve-join-request-use-case
  "A Founder or Admin turns a pending request into a :member membership.

  When #65 adds Group invitations, approving must also clear an overlapping
  invitation for the same Group and User in the same step."
  [{:keys [find-group-by-id find-membership-by-user find-join-request
           add-user-to-group delete-join-request]}
   {:keys [group-id actor-id user-id]}]
  (if-not (find-group-by-id group-id)
    [:error nil {:not-found true}]
    (let [actor (find-membership-by-user group-id actor-id)]
      (cond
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
          [:ok {:group-id group-id :user-id user-id} nil])))))

(defn decline-join-request-use-case
  "A Founder or Admin clears a pending request without adding the User."
  [{:keys [find-group-by-id find-membership-by-user delete-join-request]}
   {:keys [group-id actor-id user-id]}]
  (if-not (find-group-by-id group-id)
    [:error nil {:not-found true}]
    (let [actor (find-membership-by-user group-id actor-id)]
      (if-not (manager? actor)
        [:error nil {:forbidden true
                     :message "You are not allowed to manage join requests"}]
        (do
          (delete-join-request group-id user-id)
          [:ok {:group-id group-id :user-id user-id} nil])))))

(defn leave-group-use-case
  "An Admin or Member removes their own membership. The Founder cannot leave."
  [{:keys [find-group-by-id find-membership-by-user remove-user-from-group]}
   {:keys [group-id user-id]}]
  (if-not (find-group-by-id group-id)
    [:error nil {:not-found true}]
    (let [membership (find-membership-by-user group-id user-id)]
      (cond
        (nil? membership)
        [:error nil {:forbidden true
                     :message "You are not a Member of this Group"}]

        (not (allowed-action? membership :leave))
        [:error nil {:forbidden true
                     :message "The Founder cannot leave the Group"}]

        :else
        (do
          (remove-user-from-group group-id user-id)
          [:ok {:group-id group-id :user-id user-id} nil])))))

(defn remove-member-use-case
  "A Founder removes an Admin or Member; an Admin removes a Member only. The
  target role is read from the Group's membership record."
  [{:keys [find-group-by-id find-membership-by-user remove-user-from-group]}
   {:keys [group-id actor-id user-id]}]
  (if-not (find-group-by-id group-id)
    [:error nil {:not-found true}]
    (let [actor (find-membership-by-user group-id actor-id)
          target (find-membership-by-user group-id user-id)]
      (cond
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
          [:ok {:group-id group-id :user-id user-id} nil])))))

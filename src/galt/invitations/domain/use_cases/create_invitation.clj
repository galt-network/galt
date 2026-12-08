(ns galt.invitations.domain.use-cases.create-invitation)

(defn create-invitation-use-case
  [{:keys [add-invitation]}
   {:keys [invitation]}]
  [:ok (add-invitation invitation)])

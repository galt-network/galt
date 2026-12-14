(ns galt.invitations.adapters.presentation.invitation
  (:require
    [galt.shared.translation :as translation]))

(defn present
  [{:keys [translator locale] :as model}]
  (let [t (translation/translator-fn translator locale)]
    [:div
     [:h1.title.is-1 (t :invitations/invited-heading)]
     [:div.content
      (get-in model [:invitation :content])]]))

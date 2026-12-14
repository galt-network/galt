(ns galt.invitations.adapters.presentation.new-invitation
  (:require
    [galt.core.views.components.dropdown-search :refer [dropdown-search]]
    [galt.shared.translation :as translation]))

(defn present
  [{:keys [form expiration-min expiration-max form-action translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    [:div
     [:h1.title.is-2 (t :invitations/new-title)]
     [:form {:action form-action :method "POST"}
      [:div.field
       [:label.label (t :invitations/group-to-invite)]
       (dropdown-search {:name "group-name"
                         :value (:group-name form)
                         :id (:group-name-id form)
                         :endpoint "/invitations/search-group"})]
      [:div.field
       [:label.label (t :invitations/valid-until)]
       [:div.control
        [:input.input {:type "date" :name "expires-at" :min expiration-min :max expiration-max}]]]
      [:div.field
       [:label.label (t :invitations/max-usages)]
       [:div.control
        [:input.input {:type "number" :min 1 :max 100 :step 1 :name "max-usages"}]]
       [:p (t :invitations/max-usages-help)]]
      [:div.field
       [:label.label (t :invitations/content)]
       [:div.control
        [:textarea.textarea {:name "content"}]]
       [:p (t :invitations/content-help)]]
      [:div.field
       [:div.control
        [:button.button.is-primary (t :invitations/create)]]]]]))

(ns galt.invitations.adapters.presentation.invitations-dashboard
  (:require
    [galt.core.adapters.time-helpers :as th]
    [galt.shared.translation :as translation]
    [java-time.api :as jt]))

(defn new-invitation-section
  [t]
  [:section.section
   [:div.content
    [:blockquote
     [:p [:i (t :invitations/intro-1)]]
     [:p [:i (t :invitations/intro-2)]]]]
   [:a.button.is-primary.is-medium {:href "/invitations/new"} (t :invitations/create-new)]])

(defn active-invitations [t translator locale invitations]
  [:section {:class "section"}
    [:h1 {:class "title"} (t :invitations/active-heading)]
    [:table {:class "table is-striped is-hoverable is-fullwidth"}
     [:thead
      [:tr
       [:th (t :invitations/col-inviting-user)]
       [:th (t :invitations/col-to-group)]
       [:th (t :invitations/col-created-at)]
       [:th (t :invitations/col-expires-at)]
       [:th (t :invitations/col-max-usages)]
       [:th (t :invitations/col-current-usages)]
       [:th (t :invitations/col-actions)]]]
     [:tbody
      (for [inv invitations]
        [:tr
         [:td (:inviting-user inv)]
         [:td (:to-group inv)]
         [:td (th/short-format (:created-at inv))]
         [:td (th/relative-time (:expires-at inv) (jt/zoned-date-time) translator locale)]
         [:td.has-text-centered (:max-usages inv)]
         [:td.has-text-centered (:current-usages inv)]
         [:td
          [:div.buttons
           [:a {:class "button is-info" :href (:href inv) :target "_blank"} (t :invitations/view)]
           [:button {:class "button is-danger"} (t :invitations/revoke)]]]])]]])

(defn inactive-invitations [t translator locale invitations]
  [:section {:class "section"}
    [:h1 {:class "title"} (t :invitations/inactive-heading)]
    [:table {:class "table is-striped is-hoverable is-fullwidth"}
     [:thead
      [:tr
       [:th (t :invitations/col-inviting-user)]
       [:th (t :invitations/col-to-group)]
       [:th (t :invitations/col-created-at)]
       [:th (t :invitations/col-expires-at)]
       [:th (t :invitations/col-max-usages)]
       [:th (t :invitations/col-current-usages)]]]
     [:tbody
      (for [inv invitations]
        [:tr
         [:td (:inviting-user inv)]
         [:td (:to-group inv)]
         [:td (th/short-format (:created-at inv))]
         [:td (th/relative-time (:expires-at inv) (jt/zoned-date-time) translator locale)]
         [:td.has-text-centered (:max-usages inv)]
         [:td.has-text-centered (:current-usages inv)]])]]])

(defn present
  [{:keys [active inactive translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    [:div {:class "container"}
     (new-invitation-section t)
     (active-invitations t translator locale active)
     (inactive-invitations t translator locale inactive)]))

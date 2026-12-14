(ns galt.invitations.adapters.presentation.steps
  (:require
   [galt.core.adapters.presentation-helpers :refer [render-markdown]]
   [galt.core.adapters.qr-code :refer [qr-code-img]]
   [galt.shared.translation :as translation]))

(defn step-navbar-element
  [step]
  [:li {:class [(when (:active? step) "is-active")]}
   [:a (:name step)]])

(defn steps-progress
  [model]
  [:div.columns
   [:div.column.is-offset-one-quarter.is-half
    [:nv.breadcrumb.has-arrow-separator.is-medium
     [:ul
      (map step-navbar-element model)]]]])

(defn start
  [{:keys [translator locale] :as model}]
  (let [t (translation/translator-fn translator locale)]
    [:div
     (steps-progress (:steps model))
     [:h1.title.is-2 (t :invitations/step-start)]
     [:div.content (render-markdown (t :invitations/start-instructions))]
     [:a.button.is-medium.is-primary {:href (:next-step model)} (t :invitations/next-step)]]))

(defn payment
  [_model]
  [:div
   (qr-code-img "Nothing here")])

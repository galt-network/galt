(ns galt.events.adapters.presentation.show-event
  (:require
    [galt.core.adapters.presentation-helpers :refer [render-markdown]]))

(def ^:private companion-counts
  (range 10))

(defn- companions-select
  [selected]
  [:div.control
   [:div.select
    [:select {:name "companions"}
     (for [companions companion-counts]
       [:option {:value companions :selected (= companions selected)}
        (str companions)])]]])

(defn- rsvp-form
  [model]
  [:form {:method "POST" :action (:rsvp-action model)}
   [:div.field
    [:label.label "Companions"]
    (companions-select (get-in model [:rsvp :companions]))]
   [:div.field
    [:div.control
     [:button.button.is-primary "I'm going"]]]])

(defn- cancel-form
  [model]
  [:form {:method "POST" :action (:rsvp-action model)}
   [:input {:type "hidden" :name "_method" :value "DELETE"}]
   [:button.button.is-danger "Cancel RSVP"]])

(defn- rsvp
  [model]
  [:div.box
   [:p [:strong (str (:going-count model 0))] " going"]
   (when (:error model)
     [:div.notification.is-danger (:error model)])
   (when (and (:signed-in? model) (not (:ended? model)))
     [:div
      (rsvp-form model)
      (when (:rsvp model)
        (cancel-form model))])])

(defn present
  [{:keys [event comment-action] :as model}]
  [:div
   [:h1.title.is-2 (:name event)]
   [:div {:class "content"} (render-markdown (:description event))]
   (rsvp model)
   [:div#comments {:data-init comment-action}]])

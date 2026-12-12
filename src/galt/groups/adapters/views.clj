(ns galt.groups.adapters.views
  (:require
    [cheshire.core :as json]
    [clojure.string :as str]
    [galt.groups.adapters.presentation :as group-presentation]
    [galt.locations.adapters.presentation :as location-views]))

(defn- initial-signals
  [{:keys [avatar]} {:keys [latitude longitude country-code city-id name]}]
  (json/generate-string
    {"files" []
     "uploaded-url" (or avatar "")
     "latitude" (if latitude (str latitude) "")
     "longitude" (if longitude (str longitude) "")
     "country-code" (or country-code "")
     "city-id" (if city-id (str city-id) "")
     "search" (or name "")}))

(defn hidden-form-method
  [method]
  (let [allowed-methods #{"GET" "PUT" "POST" "DELETE" "PATCH"}
        normalized-method (str/upper-case (name (or method :post)))]
    (if (allowed-methods normalized-method)
      [:input {:type "hidden" :name "_method" :value normalized-method}]
      (throw (Exception. (str "Unrecognized form method: " method))))))

(defn group-form
  [{:keys [form countries group location]}]
  [:form
   {:id "group-form",
    :enctype "multipart/form-data",
    :action (:action-target form),
    :method "POST",
    :data-signals (initial-signals group location)
    :onkeydown "if (event.keyCode === 13 && event.target.type !== 'textarea') { event.preventDefault(); }"}
   (hidden-form-method (:action-method form))
   [:input
    {:type "hidden",
     :name "uploaded-url",
     :data-attr:value "$uploaded-url"}]
   [:div.field
    [:label.label {:for :group-name} "Group name"]
    [:div.control
     [:input#group-name.input
      {:type :text, :name :group-name, :value (:name group)}]]]
   [:div.columns
    [:div.column.is-one-third
     [:div.field
      [:label.label "Avatar"]
      [:div.control
       [:div.file
        [:label.file-label
         [:input.file-input
          {:type "file",
           :name "uploaded-file",
           :data-bind "files",
           :data-on:change "$files && @post('/files', {contentType: 'form'})"
           }]
         [:span.file-cta
          [:span.file-icon [:i.fas.fa-upload]]
          [:span.file-label "Choose a file..."]]]]]
      [:figure.image.is-128x128
       [:img#group-avatar
        {:src (or (:avatar group) group-presentation/default-group-avatar)
         :data-attr:src "$uploaded-url"
         :data-show "$uploaded-url"}]]]]
    [:div.column (when location
                   {:data-init__delay.500ms
                    (str "if (window.galtMoveMarker) { galtMoveMarker(" (:latitude location)  "," (:longitude location) ") }")})
     ;; the location picker follows the new design, so it sits on its own card inside the legacy box
     [:div {:class ["p-4" "rounded-xl" "border" "border-border" "bg-surface-container-low"]}
      (location-views/searchable-map {:countries countries
                                     :location location
                                     :output-params
                                     {:city-id "city-id"
                                     :country-code "country-code"
                                     :location-name "location-name"
                                     :latitude "latitude"
                                     :longitude "longitude"}})]]]
   [:div.field
    [:label.label {:for :group-description} "Group description"]
    [:div.control
     [:textarea#group-description.textarea {:name :group-description}
      (:description group)]]]
   [:button.button.is-primary (:action-name form)]])

(defn new-group
  [model]
  [:div.box
   [:div.block
    [:h2.is-size-2 "Create a new group"]
    (group-form model)]])

(defn delete-modal
  [{:keys [delete-action name]}]
  [:div {:class "modal" :data-class:is-active "$modal-show"}
   [:div {:class "modal-background"}]
   [:div {:class "modal-card"}
    [:header {:class "modal-card-head"}
     [:p {:class "modal-card-title"} "Are you sure?"]
     [:button {:class "delete" :aria-label "close" :data-on:click "$modal-show = false"}]]
    [:section {:class "modal-card-body"}
     [:div.content
      "You're about to delete the group "
      [:strong name]
      " This action is permanent. "
      "If this is what you want, please confirm it by clicking the [Confirm delete] button"]]
    [:footer {:class "modal-card-foot"}
     [:div {:class "buttons"}
      [:button {:class [:button :is-danger] :data-on:click delete-action}
       "Confirm delete"]
      [:button {:class [:button] :data-on:click "$modal-show = false"} "Cancel"]]]]])

(defn edit-group
  [{:keys [form] :as model}]
  [:div.box
   [:div.block
    [:h2.is-size-2 "Edit group"]
    (group-form model)
    [:div.control [:button.button.is-danger {:data-on:click "$modal-show = true"} "Delete group"]]]
   (delete-modal form)])


(defn error-messages
  [errors]
  [:article.message.is-danger
   [:div.message-header [:p "Errors in creating group"]]
   [:div.message-body [:ul (map (fn [e] [:li e]) errors)]]])

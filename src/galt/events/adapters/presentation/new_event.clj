(ns galt.events.adapters.presentation.new-event
  (:require
   [galt.locations.adapters.presentation :as location-views]))

(defn present
  [{:keys [countries]}]
  [:div
   [:form {:method "POST"
           :action "/events"
           :enctype "multipart/form-data"
           :data-signals:files "[]"
           :onkeydown "if (event.keyCode === 13 && event.target.type !== 'textarea') { event.preventDefault(); }"}
    [:input {:type "hidden" :name "uploaded-url" :data-attr:value "$uploaded-url"}]
    [:div.field
     [:label.label "Name"]
     [:div.control
      [:input.input {:name "name"}]]]
    [:div.field
     [:label.label "Start time"]
     [:div.control
      [:input.input {:name "start-time" :type "datetime-local"}]]]
    [:div.field
     [:label.label "End time"]
     [:div.control
      [:input.input {:name "end-time" :type "datetime-local"}]]]
    [:div.field
     [:label.label "Type"]
     [:div.control
      [:div.radios
       [:label.radio
        [:input {:name "type" :type "radio" :value "live" :data-bind "type"}]
        "Live"]
       [:label.radio
        [:input {:name "type"
                 :type "radio"
                 :value "online"
                 :data-bind "type"
                 :data-on:change "$latitude = undefined; $longitude = undefined; $location-name = undefined; $city-id = undefined; $search = undefined; $country-code = undefined"}]
        "Online"]]]]
    [:div.field
     [:label.label "Picture"]
     [:div.control
      [:div.file
       [:label.file-label
        [:input.file-input {:type "file"
                            :name "uploaded-file"
                            :data-bind "files"
                            :data-on:change "$files && @post('/files', {contentType: 'form'})"}]
        [:span.file-cta
         [:span.file-icon [:i.fas.fa-upload]]
         [:span.file-label "Choose a file..."]]]]]
     [:figure.image.is-128x128
      [:img {:src "/assets/images/avatar-128x128.png"
             :alt "Event picture"
             :data-attr:src "$uploaded-url"
             :data-show "$uploaded-url"}]]]
    [:fieldset {:data-show "$type === 'live'"
                :data-attr:disabled "$type !== 'live'"}
     [:legend.label "Location"]
     (location-views/searchable-map
      {:countries countries
       :location nil
       :output-params {:city-id "city-id"
                       :country-code "country-code"
                       :location-name "location-name"
                       :latitude "latitude"
                       :longitude "longitude"}})]
    [:div.field
     [:label.label "Publish at"]
     [:div.control
      ; TODO default to now, disable past dates
      [:input.input {:name "publish-at" :type "datetime-local"}]]]
    [:div.field
     [:label.label "Description"]
     [:div.control
      [:textarea.textarea {:name "description"}]]
     [:p.help "Can use Markdown"]]
    [:div.field
     [:div.control
      [:button.button.is-primary "Save"]]]]])

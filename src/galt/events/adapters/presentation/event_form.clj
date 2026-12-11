(ns galt.events.adapters.presentation.event-form
  (:require
   [cheshire.core :as json]
   [clojure.string :as str]
   [galt.core.views.datastar-helpers :refer [d*-backend-action js-regex]]
   [galt.core.views.new-layout :as layout]
   [galt.locations.adapters.presentation :as location-views]))

(def ^:private upload-form-id "event-picture-upload-form")

(def ^:private card-classes
  ["rounded-xl" "bg-surface-container-low" "border" "border-border" "p-5" "sm:p-6" "space-y-5"])

(def ^:private label-classes
  ["block" "font-label" "text-label-sm" "uppercase" "tracking-wider" "text-on-surface-variant"])

(def ^:private input-classes
  ["w-full" "px-3.5" "py-2.5" "rounded" "bg-surface-container-lowest"
   "border" "border-border-subtle" "focus:border-primary" "focus:outline-none"
   "font-body" "text-body-md" "text-on-surface" "placeholder:text-text-muted"
   "transition-colors"])

(def ^:private error-text-classes
  ["font-body" "text-body-sm" "text-status-error"])

(def ^:private primary-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-5" "py-2.5" "rounded-lg"
   "bg-primary" "hover:bg-primary-fixed" "text-on-primary"
   "font-label" "text-label-sm" "font-bold" "uppercase" "tracking-wider"
   "transition-colors" "cursor-pointer"])

(def ^:private secondary-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-4" "py-2.5" "rounded-lg"
   "bg-surface-container-high" "hover:bg-surface-container-highest"
   "border" "border-border" "text-text-primary"
   "font-label" "text-label-sm" "uppercase" "tracking-wider"
   "transition-colors" "cursor-pointer"])

(defn- field-error
  [errors k]
  (when-let [msg (get errors k)]
    [:p {:class error-text-classes} msg]))

(defn- format-coords-preview
  [lat lng]
  (let [lat-n (some-> lat not-empty parse-double)
        lng-n (some-> lng not-empty parse-double)]
    (if (and lat-n lng-n)
      (format "%.4f, %.4f" lat-n lng-n)
      "No pin placed")))

(defn- picture-section
  [{:keys [values default-picture-url]}]
  (let [picture-url (or (:picture-url values) "")
        preview-src (if (str/blank? picture-url) default-picture-url picture-url)]
    [:div {:class ["lg:col-span-5" "space-y-2"]}
     [:span {:class label-classes} "Picture"]
     [:div {:class ["relative" "h-48" "sm:h-52" "w-full" "rounded-lg" "overflow-hidden"
                    "bg-surface-container-lowest" "border" "border-border-subtle"]}
      [:img {:id "event-picture-preview"
             :src preview-src
             :data-attr:src (str "$eventPictureUrl || " (json/generate-string default-picture-url))
             :alt "Event cover preview"
             :class ["w-full" "h-full" "object-cover"]}]
      [:button {:type "button"
                :id "remove-event-picture"
                :aria-label "Remove cover photo"
                :title "Remove cover photo"
                :data-show "$eventPictureUrl !== ''"
                :data-on:click "$eventPictureUrl = ''; const inp = document.getElementById('event-picture-input'); if (inp) inp.value = ''"
                :class ["absolute" "top-2.5" "right-2.5" "p-2" "rounded-lg"
                        "bg-surface-container-lowest/90" "hover:bg-surface-container-high"
                        "border" "border-border" "text-status-error"
                        "transition-colors" "cursor-pointer"]}
       (layout/icon ["text-[18px]"] "delete")]]
     [:div {:class ["flex" "items-center" "justify-between" "gap-2"]}
      [:label {:class (into secondary-button-classes ["w-full" "py-2"])}
       (layout/icon ["text-[17px]" "text-primary-fixed"] "upload")
       [:span "Upload Cover Photo"]
       [:input {:id "event-picture-input"
                :type "file"
                :name "uploaded-file"
                :form upload-form-id
                :accept "image/*"
                :data-indicator:picture-uploading ""
                :data-on:change (str "el.files && el.files.length && @post('/files?module=events&as=eventPictureUrl', "
                                     "{contentType: 'form', selector: '#" upload-form-id "'})")
                :class ["sr-only"]}]]]
     [:p {:class ["font-label" "text-label-xs" "text-text-muted"]
          :data-show "$pictureUploading"}
      "Uploading cover photo..."]
     [:input {:type "hidden"
              :name "uploaded-url"
              :value picture-url
              :data-attr:value "$eventPictureUrl"}]]))

(defn- group-picker
  [{:keys [groups values errors selected-group]}]
  [:div {:class ["pt-4" "border-t" "border-border-subtle" "space-y-2"]}
   [:div {:class ["flex" "items-center" "justify-between" "gap-2"]}
    [:span {:class label-classes} "Group (Optional)"]
    [:button {:type "button"
              :data-show "$selectedGroupId !== ''"
              :data-on:click "$selectedGroupId = ''; $selectedGroupName = 'None (Personal Event)'; $selectedGroupAvatar = ''; $groupDropdownOpen = false; $groupSearch = ''"
              :class ["font-label" "text-label-xs" "uppercase" "tracking-wider"
                      "text-text-muted" "hover:text-primary-fixed" "transition-colors" "cursor-pointer"]}
     "Clear"]]
   [:input {:type "hidden"
            :name "group-id"
            :value (or (:group-id values) "")
            :data-attr:value "$selectedGroupId"}]
   [:div {:class ["relative"]
          :data-on:click__outside "$groupDropdownOpen = false"}
    [:button {:type "button"
              :id "group-picker-trigger"
              :aria-haspopup "listbox"
              :data-on:click "$groupDropdownOpen = !$groupDropdownOpen"
              :class ["w-full" "flex" "items-center" "justify-between" "gap-3"
                      "px-3.5" "py-2.5" "rounded" "bg-surface-container-lowest"
                      "border" "border-border-subtle" "hover:border-primary"
                      "text-left" "transition-colors" "cursor-pointer"]}
     [:span {:class ["flex" "items-center" "gap-2.5" "min-w-0"]}
      [:img {:src (or (:avatar-url selected-group) "")
             :alt ""
             :data-show "$selectedGroupAvatar !== ''"
             :data-attr:src "$selectedGroupAvatar"
             :class ["w-6" "h-6" "rounded-full" "object-cover" "border" "border-border-subtle" "shrink-0"]}]
      [:span {:data-show "$selectedGroupAvatar === ''"
              :class ["inline-flex" "items-center" "justify-center" "w-6" "h-6" "rounded-full"
                      "bg-surface-container" "text-text-muted" "shrink-0"]}
       (layout/icon ["text-[15px]"] "person")]
      [:span {:class ["font-body" "text-body-md" "text-on-surface" "truncate"]
              :data-text "$selectedGroupName"}
       (or (:name selected-group) "None (Personal Event)")]]
     (layout/icon ["text-[20px]" "text-text-muted" "shrink-0"] "expand_more")]
    [:div {:id "group-picker-menu"
           :role "listbox"
           :data-show "$groupDropdownOpen"
           :class ["absolute" "top-full" "left-0" "right-0" "z-30" "mt-1.5"
                   "rounded-xl" "bg-surface-container" "border" "border-border-gold"
                   "shadow-[0_4px_24px_rgba(0,0,0,0.6)]" "p-2" "space-y-2"]}
     [:div {:class ["flex" "items-center" "gap-2" "px-3" "py-2" "rounded-lg"
                    "bg-surface-container-lowest" "border" "border-border-subtle"]}
      (layout/icon ["text-[16px]" "text-outline"] "search")
      [:input {:type "text"
               :autocomplete "off"
               :placeholder "Search groups..."
               :data-bind:group-search ""
               :class ["w-full" "bg-transparent" "border-0" "p-0"
                       "font-body" "text-body-sm" "text-on-surface"
                       "placeholder:text-text-muted" "focus:outline-none"]}]]
     [:div {:class ["max-h-52" "overflow-y-auto" "space-y-1"]}
      [:button {:type "button"
                :role "option"
                :data-show "$groupSearch === '' || 'none (personal event)'.includes($groupSearch.toLowerCase())"
                :data-on:click "$selectedGroupId = ''; $selectedGroupName = 'None (Personal Event)'; $selectedGroupAvatar = ''; $groupDropdownOpen = false; $groupSearch = ''"
                :class ["w-full" "flex" "items-center" "justify-between" "gap-2.5"
                        "px-3" "py-2" "rounded-lg" "hover:bg-surface-container-high"
                        "data-[selected=true]:bg-surface-container"
                        "text-left" "transition-colors" "cursor-pointer"]
                :data-attr:data-selected "$selectedGroupId === '' ? 'true' : 'false'"}
       [:span {:class ["flex" "items-center" "gap-2.5" "min-w-0"]}
        [:span {:class ["inline-flex" "items-center" "justify-center" "w-6" "h-6" "rounded-full"
                        "bg-surface-container-highest" "text-text-muted" "shrink-0"]}
         (layout/icon ["text-[14px]"] "block")]
        [:span {:class ["font-body" "text-body-sm" "text-on-surface-variant" "truncate"]}
         "None (Personal Event)"]]
       [:span {:data-show "$selectedGroupId === ''" :class ["text-primary-fixed"]}
        (layout/icon ["text-[18px]"] "check")]]
      (for [{:keys [id name avatar-url]} groups]
        (let [id-js (json/generate-string id)
              name-js (json/generate-string name)
              avatar-js (json/generate-string avatar-url)
              lower-js (json/generate-string (str/lower-case name))]
          [:button {:type "button"
                    :role "option"
                    :data-show (str "$groupSearch === '' || " lower-js ".includes($groupSearch.toLowerCase())")
                    :data-on:click (str "$selectedGroupId = " id-js
                                        "; $selectedGroupName = " name-js
                                        "; $selectedGroupAvatar = " avatar-js
                                        "; $groupDropdownOpen = false; $groupSearch = ''")
                    :class ["w-full" "flex" "items-center" "justify-between" "gap-2.5"
                            "px-3" "py-2" "rounded-lg" "hover:bg-surface-container-high"
                            "data-[selected=true]:bg-surface-container"
                            "text-left" "transition-colors" "cursor-pointer"]
                    :data-attr:data-selected (str "$selectedGroupId === " id-js " ? 'true' : 'false'")}
           [:span {:class ["flex" "items-center" "gap-2.5" "min-w-0"]}
            [:img {:src avatar-url
                   :alt name
                   :class ["w-6" "h-6" "rounded-full" "object-cover" "border" "border-border-gold" "shrink-0"]}]
            [:span {:class ["font-body" "text-body-sm" "text-text-primary" "truncate"]} name]]
           [:span {:data-show (str "$selectedGroupId === " id-js) :class ["text-primary-fixed"]}
            (layout/icon ["text-[18px]"] "check")]]))]]]
   (field-error errors :group-id)])

(defn- core-details-card
  [{:keys [values errors] :as model}]
  [:section {:class (conj card-classes "relative" "z-20")}
   [:div {:class ["grid" "grid-cols-1" "lg:grid-cols-12" "gap-6"]}
    [:div {:class ["lg:col-span-7" "space-y-4"]}
     [:div {:class ["space-y-1.5"]}
      [:label {:for "event-name" :class label-classes} "Event Name"]
      [:input {:id "event-name"
               :type "text"
               :name "name"
               :required true
               :value (:name values)
               :placeholder "e.g., Sovereign Architecture Salon"
               :class input-classes}]
      (field-error errors :name)]
     [:div {:class ["space-y-1.5"]}
      [:div {:class ["flex" "items-center" "justify-between" "gap-2"]}
       [:label {:for "event-description" :class label-classes} "Description"]
       [:span {:class ["px-2" "py-0.5" "rounded" "bg-surface-container" "border" "border-border-subtle"
                       "font-label" "text-label-xs" "text-text-muted"]}
        "Markdown"]]
      [:textarea {:id "event-description"
                  :name "description"
                  :rows 7
                  :required true
                  :placeholder "Describe what attendees can expect, agenda, speakers, or preparation notes..."
                  :class (conj input-classes "resize-y")}
       (:description values)]
      (field-error errors :description)]]
    (picture-section model)]
   (group-picker model)])

(defn- format-button
  [fmt icon-name label]
  (let [fmt-js (json/generate-string fmt)
        active-str (str "$eventType === " fmt-js " ? 'true' : 'false'")]
    [:button {:type "button"
              :role "radio"
              :data-attr:aria-checked active-str
              :data-attr:data-active active-str
              :data-on:click (str "$eventType = " fmt-js)
              :class ["flex-1" "inline-flex" "items-center" "justify-center" "gap-2"
                      "px-4" "py-2.5" "rounded-lg" "border"
                      "data-[active=false]:border-border-subtle"
                      "data-[active=false]:bg-surface-container-lowest"
                      "data-[active=false]:text-on-surface-variant"
                      "data-[active=true]:bg-primary-container"
                      "data-[active=true]:border-border-gold"
                      "data-[active=true]:text-on-primary-container"
                      "font-label" "text-label-sm" "uppercase" "tracking-wider"
                      "transition-colors" "cursor-pointer"]}
     (layout/icon ["text-[18px]"] icon-name)
     label]))

(defn- location-section
  [{:keys [countries values errors]}]
  (let [country-change (str "if (!$country-code) { $city-id = ''; $search = ''; $latitude = ''; $longitude = ''; } "
                            "else { $city-id = ''; "
                            (d*-backend-action "/locations/coordinates"
                                               :get
                                               {:type "country"}
                                               {:filter-signals {:include (js-regex "/^country-code$/")}})
                            " }")
        city-search (d*-backend-action "/locations/search-cities"
                                       :get
                                       {}
                                       {:filter-signals {:include (js-regex "/^(search|country-code)$/")}})]
    [:section {:class (conj card-classes "relative" "z-10")}
     [:div {:class ["space-y-2"]}
      [:span {:class label-classes} "Event Format"]
      [:input {:type "hidden"
               :name "type"
               :value (or (not-empty (:type values)) "live")
               :data-attr:value "$eventType"}]
      [:div {:role "radiogroup"
             :aria-label "Event Format"
             :class ["grid" "grid-cols-2" "gap-3" "max-w-md"]}
       (format-button "live" "location_on" "Live")
       (format-button "online" "videocam" "Online")]
      (field-error errors :type)]

     [:div {:id "live-location-fields"
            :data-show "$eventType === 'live'"
            :class ["pt-4" "border-t" "border-border-subtle" "space-y-4"]}
      [:div {:class ["grid" "grid-cols-1" "sm:grid-cols-2" "gap-4"]}
       [:div {:class ["space-y-1.5"]}
        [:label {:for "country-code" :class label-classes} "Country"]
        [:select {:id "country-code"
                  :name "country-code"
                  :data-bind "country-code"
                  :data-on:change country-change
                  :class (conj input-classes "appearance-auto")}
         [:option {:value ""} "Choose a country"]
         (for [c countries]
           (location-views/country-option c (= (:code c) (:country-code values))))]]
       [:div {:class ["space-y-1.5"]
              :data-on:click__outside "$show-results = false"}
        [:label {:for "city-search" :class label-classes} "City"]
        [:div {:id "city-dropdown" :class ["relative" "z-20"]}
         [:span {:class ["pointer-events-none" "absolute" "left-3" "top-1/2" "-translate-y-1/2" "text-text-muted"]}
          (layout/icon ["text-[18px]"] "location_city")]
         [:input {:id "city-search"
                  :type "text"
                  :autocomplete "off"
                  :placeholder "Type to search cities..."
                  :value (:location-name values)
                  :data-bind "search"
                  :data-on:input__debounce.400ms city-search
                  :data-on:focus "$show-results = true"
                  :class (into input-classes ["pl-10"])}]
         [:div {:id "dropdown-menu"
                :role "menu"
                :data-show "$show-results"
                :class ["absolute" "top-full" "left-0" "right-0" "z-30" "mt-1"
                        "max-h-64" "overflow-y-auto" "rounded-lg" "border" "border-border"
                        "bg-surface-container-lowest" "shadow-xl"]}
          (location-views/dropdown-content (list))]]]]

      [:input {:type "hidden" :id "city-id" :name "city-id"
               :value (:city-id values) :data-attr:value "$city-id"}]
      [:input {:type "hidden" :id "location-name" :name "location-name"
               :value (:location-name values) :data-attr:value "$search"}]
      [:input {:type "hidden" :id "latitude" :name "latitude"
               :value (:latitude values) :data-attr:value "$latitude"}]
      [:input {:type "hidden" :id "longitude" :name "longitude"
               :value (:longitude values) :data-attr:value "$longitude"}]

      [:div {:class ["space-y-2"]}
       [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-2"]}
        [:div {:class ["flex" "flex-wrap" "items-baseline" "gap-x-2" "gap-y-0.5"]}
         [:span {:class label-classes} "Pin Location"]
         [:span {:class ["font-body" "text-body-sm" "text-text-muted"]}
          "(Drag pin or click map to refine)"]]
        [:div {:class ["flex" "items-center" "gap-3"]}
         [:span {:id "coords-readout"
                 :class ["font-label" "text-label-xs" "text-secondary" "tabular-nums"]
                 :data-text "($latitude !== '' && $latitude != null && $longitude !== '' && $longitude != null) ? `${Number($latitude).toFixed(4)}, ${Number($longitude).toFixed(4)}` : 'No pin placed'"}
          (format-coords-preview (:latitude values) (:longitude values))]
         [:button {:type "button"
                   :data-show "$country-code !== '' || $search !== '' || $latitude !== '' || $longitude !== ''"
                   :data-on:click "$country-code = ''; $city-id = ''; $search = ''; $latitude = ''; $longitude = ''; $show-results = false"
                   :class ["font-label" "text-label-xs" "uppercase" "tracking-wider"
                           "text-text-muted" "hover:text-status-error" "transition-colors" "cursor-pointer"]}
          "Clear location"]]]
       [:div {:id "event-edit-map"
              :class ["h-64" "sm:h-72" "w-full" "rounded-lg" "overflow-hidden"
                      "border" "border-border-subtle" "z-0"]
              :data-lat (:latitude values)
              :data-lng (:longitude values)
              :data-effect "window.GaltEventMap && window.GaltEventMap.syncEdit(el, $latitude, $longitude, Boolean($city-id || $search))"
              :data-on:update-coordinates "$latitude = String(evt.detail[0]); $longitude = String(evt.detail[1])"}]]]

     [:div {:id "online-join-fields"
            :data-show "$eventType === 'online'"
            :class ["pt-4" "border-t" "border-border-subtle" "space-y-1.5"]}
      [:label {:for "event-join-url" :class label-classes} "Where to join"]
      [:div {:class ["relative"]}
       [:span {:class ["pointer-events-none" "absolute" "left-3" "top-1/2" "-translate-y-1/2" "text-text-muted"]}
        (layout/icon ["text-[18px]"] "link")]
       [:input {:id "event-join-url"
                :type "url"
                :name "join-url"
                :value (:join-url values)
                :data-attr:required "$eventType === 'online'"
                :placeholder "https://meet.galt.network/room/..."
                :class (into input-classes ["pl-10"])}]]
      [:p {:class ["font-body" "text-body-sm" "text-text-muted"]}
       "Visible only to logged-in users."]
      (field-error errors :join-url)]]))

(defn- schedule-section
  [{:keys [values errors]}]
  [:section {:class card-classes}
   [:h2 {:class ["font-headline" "text-headline-sm" "text-text-primary"]}
    "Schedule & Publication"]
   [:div {:class ["grid" "grid-cols-1" "sm:grid-cols-3" "gap-4"]}
    [:div {:class ["space-y-1.5"]}
     [:label {:for "event-start-time" :class label-classes} "Start Time"]
     [:input {:id "event-start-time"
              :type "datetime-local"
              :name "start-time"
              :required true
              :value (:start-time values)
              :class input-classes}]
     (field-error errors :start-time)]
    [:div {:class ["space-y-1.5"]}
     [:label {:for "event-end-time" :class label-classes} "End Time (Optional)"]
     [:input {:id "event-end-time"
              :type "datetime-local"
              :name "end-time"
              :value (:end-time values)
              :class input-classes}]
     (field-error errors :end-time)]
    [:div {:class ["space-y-1.5"]}
     [:label {:for "event-publish-at" :class label-classes} "Publish At (Optional)"]
     [:input {:id "event-publish-at"
              :type "datetime-local"
              :name "publish-at"
              :value (:publish-at values)
              :class input-classes}]
     [:p {:class ["font-body" "text-body-sm" "text-text-muted"]}
      "Leave unset for immediate publication."]
     (field-error errors :publish-at)]]])

(defn present
  [{:keys [page-title back-href back-label action-url http-method submit-label
           values groups errors] :as model}]
  (let [selected-group (first (filter #(= (:id %) (:group-id values)) groups))
        initial-signals {:eventType (or (not-empty (:type values)) "live")
                         :eventPictureUrl (or (:picture-url values) "")
                         :selectedGroupId (or (:group-id values) "")
                         :selectedGroupName (or (:name selected-group) "None (Personal Event)")
                         :selectedGroupAvatar (or (:avatar-url selected-group) "")
                         :groupDropdownOpen false
                         :groupSearch ""
                         :country-code (or (:country-code values) "")
                         :city-id (or (:city-id values) "")
                         :search (or (:location-name values) "")
                         :latitude (or (:latitude values) "")
                         :longitude (or (:longitude values) "")
                         :show-results false}]
    [:div {:class ["max-w-5xl" "mx-auto" "pt-4" "pb-6" "md:py-6" "space-y-6"]
           :data-signals (json/generate-string initial-signals)}
     [:div {:class ["space-y-2"]}
      [:a {:href back-href
           :class ["inline-flex" "items-center" "gap-1.5" "font-label" "text-label-sm"
                   "uppercase" "tracking-wider" "text-text-muted"
                   "hover:text-primary-fixed" "transition-colors"]}
       (layout/icon ["text-[18px]"] "arrow_back")
       back-label]
      [:h1 {:class ["font-headline" "text-headline-md" "sm:text-headline-lg" "text-text-primary"]}
       page-title]]

     (when (seq errors)
       [:div {:role "alert"
              :class ["flex" "items-start" "gap-2.5" "rounded-lg" "border" "border-status-error/40"
                      "bg-surface-container-low" "px-4" "py-3" "text-status-error"]}
        (layout/icon ["text-[18px]" "shrink-0" "mt-0.5"] "error")
        [:div {:class ["font-body" "text-body-sm" "space-y-0.5"]}
         (for [[_k msg] errors]
           [:p msg])]])

     [:form {:method "POST"
             :action action-url
             :class ["space-y-6"]}
      (when (= "PUT" http-method)
        [:input {:type "hidden" :name "_method" :value "PUT"}])
      (core-details-card (assoc model :selected-group selected-group))
      (location-section model)
      (schedule-section model)
      [:div {:class ["flex" "flex-wrap" "items-center" "justify-end" "gap-3" "pt-2"]}
       [:a {:href back-href :class secondary-button-classes}
        "Cancel"]
       [:button {:type "submit" :class primary-button-classes}
        (layout/icon ["text-[18px]"] "save")
        submit-label]]]

     [:form {:id upload-form-id
             :method "post"
             :enctype "multipart/form-data"}]]))

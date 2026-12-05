(ns galt.learn.adapters.presentation.admin.lesson-form
  (:require
    [clojure.string :as str]
    [charred.api :as charred]
    [galt.core.views.new-layout :refer [icon]]
    [java-time.api :as jt]))

(def input-classes
  ["w-full" "bg-surface-container-lowest" "border" "border-border-subtle" "text-on-surface"
   "font-body-md" "text-body-md" "px-4" "py-3" "rounded" "focus:outline-none"
   "focus:border-border-gold" "transition-all"])

(def label-classes
  ["flex" "items-center" "justify-between" "font-label-sm" "text-label-sm" "uppercase"
   "tracking-wider" "text-on-surface-variant"])

(def button-secondary
  ["px-4" "py-2" "rounded" "bg-surface-container-high" "hover:bg-surface-container-highest"
   "border" "border-border-gold/30" "text-text-primary" "font-label-sm" "text-label-sm"
   "uppercase" "tracking-wider" "transition-all"])

(def button-primary
  ["px-5" "py-2.5" "rounded" "bg-primary" "hover:bg-primary-fixed" "text-on-primary"
   "font-label-sm" "text-label-sm" "font-bold" "uppercase" "tracking-wider"
   "shadow-[0_0_16px_rgba(245,194,66,0.35)]" "active:scale-[0.98]" "transition-all"
   "flex" "items-center" "gap-2"])

(defn field
  [label control]
  [:div {:class ["flex" "flex-col" "gap-2"]}
   [:label {:class label-classes} label]
   control])

(defn error-list
  [errors]
  (when (seq errors)
    [:ul {:id "lesson-errors" :class ["flex" "flex-col" "gap-1" "text-status-error" "font-body-sm" "text-body-sm"]}
     (for [error errors] [:li error])]))

(defn- slug-status
  []
  [:p {:id "slug-status"
       :class ["font-mono" "text-[11px]" "text-status-error" "min-h-[16px]"]
       :data-text "$slugStatus"}])

(defn- canonical-uri
  [root-url]
  [:div {:class ["flex" "items-center" "bg-surface-container-lowest" "border" "border-border-subtle"
                 "rounded" "px-3" "py-2" "text-xs" "font-mono"]}
   [:span {:class ["text-outline"]} (str root-url "/learn/")]
   [:input {:id "lesson-slug" :name "slug" :data-bind "slug"
            :data-on:input__debounce.300ms "$slugEdited = true; @get('/learn/admin/lesson/slug-check')"
            :class ["bg-transparent" "text-primary-fixed" "font-mono" "text-xs" "focus:outline-none" "flex-1"]}]
   [:span {:class ["text-text-muted" "text-[11px]" "uppercase" "tracking-wider"]} "Canonical URI"]])

(defn- topic-pill
  [topic]
  [:span {:class ["inline-flex" "items-center" "px-3" "py-1" "rounded"
                  "bg-surface-container-high" "border" "border-border-gold/30"
                  "text-primary-fixed" "font-mono" "text-[12px]"]}
   topic])

(def ^:private thumbnail-upload-form-id "thumbnail-upload-form")

(def ^:private thumbnail-upload-action
  (str "$thumbnailFile && @post('/files?module=thumbnail&as=thumbnailUrl', "
       "{contentType: 'form', selector: '#" thumbnail-upload-form-id "'})"))

(defn thumbnail-upload-form
  []
  [:form {:id thumbnail-upload-form-id
          :method "post"
          :enctype "multipart/form-data"}])

(def ^:private video-upload-form-id "video-upload-form")

(def ^:private video-upload-action
  (str "$videoFile && @post('/files?module=video&as=videoUrl', "
       "{contentType: 'form', selector: '#" video-upload-form-id "'})"))

(defn- video-upload-form
  []
  [:form {:id video-upload-form-id
          :method "post"
          :enctype "multipart/form-data"}])

(defn topics-field
  [topics]
  [:div {:class ["flex" "flex-col" "gap-2"]}
   [:label {:class label-classes}
    [:span "Topics"]
    [:span {:class ["text-text-muted" "text-[11px]" "normal-case"]} "comma separated"]]
   [:input {:id "lesson-topics" :name "topics" :data-bind "topics"
            :placeholder "Austrian Econ, Praxeology"
            :data-on:input__debounce.300ms "@get('/learn/admin/topics-preview')"
            :class input-classes}]
   [:div {:id "topics-preview" :class ["flex" "flex-wrap" "gap-2" "min-h-[28px]"]}
    (for [topic topics] (topic-pill topic))]])

(defn thumbnail-field
  [thumbnail-url]
  [:div {:class ["flex" "flex-col" "gap-3"]}
   [:label {:class label-classes}
    [:span "Thumbnail"]
    [:span {:class ["text-text-muted" "text-[11px]" "normal-case"]} "16:9"]]
   [:div {:class ["relative" "rounded" "overflow-hidden" "aspect-video" "bg-surface-container-low"
                  "border" "border-border-subtle" "flex" "items-center" "justify-center"]}
    [:img {:id "thumbnail-preview" :alt "Lesson thumbnail"
           :data-attr:src "$thumbnailUrl" :data-show "$thumbnailUrl !== ''"
           :class ["w-full" "h-full" "object-cover"]}]
    [:span {:id "thumbnail-empty" :data-show "$thumbnailUrl === ''"
            :class ["material-symbols-outlined" "text-text-muted"]} "image"]]
   [:div {:class ["flex" "items-center" "gap-2"]}
    [:label {:class (into button-secondary ["cursor-pointer" "flex" "items-center" "gap-1.5"])}
     (icon ["text-[16px]"] "upload_file")
     [:span "Replace"]
     [:input {:data-indicator:thumbnail-uploading ""
              :type "file" :name "uploaded-file" :form thumbnail-upload-form-id
              :data-on:change thumbnail-upload-action
              :data-bind "thumbnailFile"
              :class ["sr-only"]}]]
    [:button {:type "button" :class (into button-secondary ["!px-3"])
              :data-on:click "$thumbnailUrl = ''"
              :title "Remove thumbnail"}
     (icon ["text-[16px]"] "close")]]
   [:span {:class ["font-mono" "text-[11px]" "text-text-muted"]
           :data-show "$thumbnailUploading"} "Uploading…"]
   [:input {:type "hidden" :name "thumbnail-url" :data-bind "thumbnailUrl"}]])

(defn- video-field
  []
  [:div {:class ["flex" "flex-col" "gap-3"]}
   [:div {:class ["flex" "items-center" "justify-between"]}
    [:label {:class label-classes} [:span "Video"]]
    [:div {:class ["flex" "items-center" "p-0.5" "rounded" "bg-surface-container-lowest"
                   "border" "border-border-subtle" "font-mono" "text-[11px]"]}
     [:button {:type "button"
               :class ["px-2" "py-1" "rounded" "data-[active=true]:bg-primary" "data-[active=true]:text-on-primary"]
               :data-attr:data-active "$videoMode === 'url'"
               :data-on:click "$videoMode = 'url'"}
      "Video URL"]
     [:button {:type "button"
               :class ["px-2" "py-1" "rounded" "data-[active=true]:bg-primary" "data-[active=true]:text-on-primary"]
               :data-attr:data-active "$videoMode === 'upload'"
               :data-on:click "$videoMode = 'upload'"}
      "Upload"]]]
   [:div {:data-show "$videoMode === 'url'"}
    [:input {:id "lesson-video" :placeholder "https://stream.example.com/treatise.mp4"
             :data-bind "videoUrl" :class input-classes}]]
   [:div {:class ["flex" "flex-col" "gap-2"] :data-show "$videoMode === 'upload'"}
    [:label {:class ["border-2" "border-dashed" "border-border-subtle" "hover:border-border-gold/50"
                     "bg-surface-container-lowest" "rounded" "p-4" "text-center" "cursor-pointer"
                     "flex" "flex-col" "items-center" "gap-1"]}
     (icon ["text-[24px]" "text-text-muted"] "cloud_upload")
     [:span {:class ["font-body-sm" "text-body-sm" "text-on-surface-variant"]} "Click to upload a video file"]
     [:span {:class ["font-mono" "text-[11px]" "text-text-muted"]} "MP4 or WebM"]
     [:input {:type "file" :name "uploaded-file" :form video-upload-form-id
              :data-indicator:video-uploading ""
              :data-on:change video-upload-action
              :data-bind "videoFile"
              :class ["sr-only"]}]]]
   [:span {:class ["font-mono" "text-[11px]" "text-text-muted"]
           :data-show "$videoUploading"} "Uploading…"]
   [:video {:controls true
            :class ["w-full" "aspect-video" "rounded" "border" "border-border-subtle"
                    "bg-surface-container-low"]
            :data-attr:src "$videoUrl"
            :data-show "$videoUrl !== ''"}]
   [:div {:class ["flex" "items-center" "gap-2"] :data-show "$videoUrl !== ''"}
    [:button {:type "button" :class (into button-secondary ["!px-3"])
              :data-on:click "$videoUrl = ''; $videoFile = ''"}
     (icon ["text-[16px]"] "delete") "Remove video"]]
   [:input {:type "hidden" :name "video-source" :data-bind "videoUrl"}]])

(defn- publish-field
  [publish-at]
  [:div {:class ["flex" "flex-col" "gap-3" "pt-2" "border-t" "border-border-subtle"]}
   [:label {:class label-classes} [:span "Publish"]]
   [:div {:class ["flex" "flex-col" "md:flex-row" "gap-4" "p-4" "bg-surface-container-lowest"
                  "border" "border-border-subtle" "rounded"]}
    [:label {:class ["flex" "items-center" "gap-2" "font-mono" "text-xs"]}
     [:input {:type "radio" :name "publish-timing" :value "draft" :data-bind "publishTiming"
              :class ["accent-[#f5c242]" "w-4" "h-4"]}]
     "Draft"]
    [:label {:class ["flex" "items-center" "gap-2" "font-mono" "text-xs"]}
     [:input {:type "radio" :name "publish-timing" :value "immediate" :data-bind "publishTiming"
              :class ["accent-[#f5c242]" "w-4" "h-4"]}]
     "Publish immediately"]
    [:label {:class ["flex" "items-center" "gap-2" "font-mono" "text-xs"]}
     [:input {:type "radio" :name "publish-timing" :value "scheduled" :data-bind "publishTiming"
              :class ["accent-[#f5c242]" "w-4" "h-4"]}]
     "Schedule"]
    [:div {:class ["flex" "items-center" "gap-2"]
           :data-show "$publishTiming === 'scheduled'"}
     [:input {:type "date" :name "publish-date"
              :value (when publish-at (jt/format "yyyy-MM-dd" publish-at))
              :class ["bg-surface-container-low" "border" "border-border-subtle" "rounded"
                      "px-2" "py-1.5" "text-[11px]" "font-mono" "text-on-surface"]}]
     [:input {:type "time" :name "publish-hour"
              :value (when publish-at (jt/format "HH:mm" publish-at))
              :class ["bg-surface-container-low" "border" "border-border-subtle" "rounded"
                      "px-2" "py-1.5" "text-[11px]" "font-mono" "text-on-surface"]}]
     [:span {:class ["font-mono" "text-[11px]" "text-text-muted"]} "UTC"]]]])

(defn present
  [{:keys [lesson errors root-url saved? mode publish-at]}]
  (let [{:keys [topics content summary reward-obj thumbnail-url video-url]} lesson
        heading (if (= :new mode) "New Lesson" (str "Edit Lesson: " (:title lesson)))]
    {:page-title heading
     :content
     [:div {:class ["w-full" "max-w-[1040px]" "mx-auto" "px-6" "lg:px-12" "py-10" "flex" "flex-col" "gap-6"]}
      [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-4" "bg-surface"
                     "border" "border-border-subtle" "px-6" "py-4" "rounded"]}
       [:div {:class ["flex" "flex-col" "gap-2"]}
        [:a {:href "/learn/admin"
             :class ["inline-flex" "items-center" "gap-1.5" "font-label-sm" "text-[12px]" "uppercase"
                     "tracking-wider" "text-primary-fixed" "hover:text-primary"]}
         (icon ["text-[16px]"] "arrow_back") "Back to Curriculum Studio"]
        [:h1 {:class ["font-headline-md" "text-headline-md" "font-bold" "text-text-primary"]} heading]]
       [:div {:class ["flex" "items-center" "gap-3"]}
        [:a {:href "/learn/admin" :class button-secondary} "Discard"]
        [:button {:type "submit" :form "lesson-form" :class button-primary}
         (icon ["text-[16px]"] "save") "Save"]]]
      (when saved?
        [:p {:class ["px-4" "py-2" "rounded" "bg-primary/10" "border" "border-border-gold/30"
                     "text-primary-fixed" "font-mono" "text-[12px]"]} "Saved"])
      (error-list errors)
      (thumbnail-upload-form)
      (video-upload-form)
      [:form {:id "lesson-form" :method "post" :enctype "multipart/form-data"
              :action (if (= :new mode) "/learn/admin/lesson" (str "/learn/admin/lesson/" (:id lesson)))
              :class ["flex" "flex-col" "gap-8" "bg-surface" "border" "border-border-subtle" "rounded" "p-6" "lg:p-8"]
              :data-signals (charred/write-json-str
                              {:title (or (:title lesson) "")
                               :slug (or (:slug lesson) "")
                               :summary (or summary "")
                               :content (or content "")
                               :topics (str/join ", " topics)
                               :slugEdited false
                               :slugStatus ""
                               :thumbnailUrl (or thumbnail-url "")
                               :videoUrl (or video-url "")
                               :videoMode (if (:video-key lesson) "upload" "url")
                               :publishTiming (cond
                                                (nil? publish-at) "draft"
                                                (jt/after? publish-at (jt/local-date-time)) "scheduled"
                                                :else "immediate")})}
       (when (= :edit mode)
         [:input {:type "hidden" :name "_method" :value "PUT"}])
       (field "Title"
              [:input {:id "lesson-title" :name "title" :required true :data-bind "title"
                       :placeholder "The Subjective Theory of Value"
                       :data-on:input__debounce.300ms "@get('/learn/admin/lesson/slug-check')"
                       :class input-classes}])
       [:div {:class ["flex" "flex-col" "gap-2"]}
        [:label {:class label-classes} [:span "Slug"]]
        (canonical-uri root-url)
        (slug-status)]
       (topics-field topics)
       (field "Summary"
              [:textarea {:name "summary" :rows 3 :data-bind "summary" :class input-classes
                          :placeholder "One or two sentences shown on the Studio and the lesson page."}
               (or summary "")])
       (field "Content (Markdown)"
              [:textarea {:name "content" :rows 10 :data-bind "content"
                          :class (into input-classes ["font-mono" "text-[13.5px]" "leading-relaxed" "min-h-[220px]"])
                          :placeholder "# Heading"} (or content "")])
       [:div {:class ["grid" "grid-cols-1" "md:grid-cols-2" "gap-6"]}
        (thumbnail-field (:thumbnail-url lesson))
        (video-field)]
       [:div {:class ["flex" "flex-col" "gap-2" "max-w-[240px]"]}
        (field "Reward (OBJ)"
               [:input {:type "number" :name "reward-obj" :min 0 :step 1 :value (or reward-obj 0)
                        :class input-classes}])]
       (publish-field publish-at)
       [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-4" "pt-4" "border-t" "border-border-subtle"]}
        [:span {:class ["font-mono" "text-[11px]" "text-text-muted"]} "Stored in the Learn catalogue"]
        [:div {:class ["flex" "items-center" "gap-3"]}
         [:a {:href "/learn/admin" :class button-secondary} "Discard"]
         [:button {:type "submit" :class button-primary}
          (icon ["text-[16px]"] "verified") "Save"]]]]]}))

(ns galt.comments.adapters.presentation
  (:require
   [cheshire.core :as json]
   [galt.core.views.new-layout :as layout]
   [galt.shared.translation :as translation]))

(def ^:private textarea-classes
  ["w-full" "px-3.5" "py-2.5" "rounded" "bg-surface-container-lowest"
   "border" "border-border-subtle" "focus:border-primary" "focus:outline-none"
   "font-body" "text-body-sm" "text-on-surface" "placeholder:text-text-muted"
   "resize-y" "transition-colors"])

(def ^:private send-button-classes
  ["inline-flex" "items-center" "gap-1.5" "px-4" "py-2" "rounded-lg"
   "bg-primary" "hover:bg-primary-fixed" "text-on-primary"
   "font-label" "text-label-sm" "font-bold" "uppercase" "tracking-wider"
   "transition-colors" "cursor-pointer"])

(def ^:private cancel-button-classes
  ["inline-flex" "items-center" "px-4" "py-2" "rounded-lg"
   "bg-surface-container-high" "hover:bg-surface-container-highest"
   "border" "border-border" "text-text-primary"
   "font-label" "text-label-sm" "uppercase" "tracking-wider"
   "transition-colors" "cursor-pointer"])

(defn add-comment-form
  [{:keys [parent-id add-comment-action return-to current-user-avatar current-user-name translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    [:form {:method "POST"
            :action add-comment-action
            :class ["flex" "items-start" "gap-3"]}
     (when parent-id
       [:input {:type "hidden" :name "parent-id" :value parent-id}])
     [:input {:type "hidden" :name "return-to" :value return-to}]
     (when current-user-avatar
       [:img {:src current-user-avatar
              :alt (or current-user-name (t :comments/user-alt))
              :class ["w-9" "h-9" "rounded-full" "object-cover" "border" "border-border-subtle" "shrink-0" "mt-0.5"]}])
     [:div {:class ["flex-1" "space-y-2.5"]}
      [:textarea {:name "content"
                  :rows 2
                  :required true
                  :placeholder (t :comments/placeholder)
                  :class textarea-classes}]
      [:div {:class ["flex" "justify-end"]}
       [:button {:type "submit" :class send-button-classes}
        (layout/icon ["text-[16px]"] "send")
        (t :comments/send)]]]]))

(defn comment-body
  [{:keys [author-avatar author-name content created-at]} & [reply-action]]
  [:article {:class ["p-3.5" "rounded-lg" "bg-surface-container" "border" "border-border-subtle" "space-y-2"]}
   [:div {:class ["flex" "items-start" "justify-between" "gap-3"]}
    [:div {:class ["flex" "items-center" "gap-2.5" "min-w-0"]}
     [:img {:src author-avatar
            :alt author-name
            :class ["w-8" "h-8" "rounded-full" "object-cover" "border" "border-border-subtle" "shrink-0"]}]
     [:div {:class ["flex" "flex-wrap" "items-baseline" "gap-x-2" "gap-y-0.5" "min-w-0"]}
      [:span {:class ["font-body" "text-body-sm" "font-semibold" "text-text-primary" "truncate"]}
       author-name]
      [:time {:class ["font-label" "text-label-xs" "text-text-muted" "tabular-nums"]}
       created-at]]]
    reply-action]
   [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant" "whitespace-pre-wrap" "break-words"]}
    content]])

(defn show-comment
  [{:keys [level replies signed-in? datastar-modal-action translator locale] :as model}]
  (let [t (translation/translator-fn translator locale)]
    [:div {:class ["space-y-3"]}
     (comment-body
      model
      (when (and signed-in? (> 2 (or level 0)))
        [:button {:type "button"
                  :data-on:click datastar-modal-action
                  :class ["inline-flex" "items-center" "gap-1" "px-2.5" "py-1" "rounded"
                          "hover:bg-surface-container-high" "font-label" "text-label-xs"
                          "uppercase" "tracking-wider" "text-text-muted"
                          "hover:text-primary-fixed" "transition-colors" "cursor-pointer" "shrink-0"]}
         (layout/icon ["text-[15px]"] "reply")
         (t :comments/reply)]))
     (when (seq replies)
       [:div {:class ["ml-5" "sm:ml-8" "pl-4" "border-l" "border-border-subtle" "space-y-3"]}
        (for [reply replies]
          (show-comment (assoc reply :signed-in? signed-in? :translator translator :locale locale)))])]))

(defn comment-form-modal
  [{:keys [parent-id add-comment-action return-to translator locale] :as model}]
  (let [t (translation/translator-fn translator locale)]
    [:div {:class ["p-5" "sm:p-6" "space-y-4"]}
     [:div {:class ["flex" "items-center" "justify-between" "gap-3"]}
      [:h3 {:id "reply-modal-title"
            :class ["font-headline" "text-headline-sm" "text-text-primary"]}
       (t :comments/reply-modal-title)]
      [:button {:type "button"
                :aria-label (t :comments/close)
                :data-on:click "$showCommentModal = false"
                :class ["p-1" "rounded" "text-text-muted" "hover:text-text-primary"
                        "hover:bg-surface-container-high" "transition-colors" "cursor-pointer"]}
       (layout/icon ["text-[20px]"] "close")]]
     (comment-body model)
     [:form {:method "POST"
             :action add-comment-action
             :class ["space-y-3"]}
      [:input {:type "hidden" :name "parent-id" :value parent-id}]
      [:input {:type "hidden" :name "return-to" :value return-to}]
      [:textarea {:name "content"
                  :rows 3
                  :required true
                  :placeholder (t :comments/reply-placeholder)
                  :class textarea-classes}]
      [:div {:class ["flex" "items-center" "justify-end" "gap-2.5"]}
       [:button {:type "button"
                 :data-on:click "$showCommentModal = false"
                 :class cancel-button-classes}
        (t :comments/cancel)]
       [:button {:type "submit" :class send-button-classes}
        (layout/icon ["text-[16px]"] "send")
        (t :comments/send)]]]]))

(defn- login-callout
  [t login-url]
  [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-3"
                 "p-4" "rounded-lg" "bg-surface-container" "border" "border-border-subtle"]}
   [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant"]}
    (t :comments/login-callout)]
   [:a {:href (or login-url "/login")
        :class ["inline-flex" "items-center" "gap-1.5" "px-3.5" "py-1.5" "rounded-lg"
                "bg-surface-container-high" "hover:bg-surface-container-highest"
                "border" "border-border" "font-label" "text-label-xs"
                "uppercase" "tracking-wider" "text-text-primary" "transition-colors"]}
    (layout/icon ["text-[15px]"] "login")
    (t :comments/log-in)]])

(defn present
  [{:keys [add-comment-action comments return-to signed-in? login-url
           current-user-avatar current-user-name total-count translator locale]}]
  (let [t (translation/translator-fn translator locale)
        comment-count (or total-count (count comments))]
    [:section {:id "comments"
               :data-signals (json/generate-string {:showCommentModal false})
               :class ["rounded-xl" "bg-surface-container-low" "border" "border-border"
                       "p-5" "sm:p-6" "lg:p-8" "space-y-6"]}
     [:div {:class ["flex" "items-center" "justify-between" "gap-3"]}
      [:div {:class ["flex" "items-center" "gap-2.5"]}
       (layout/icon ["text-[22px]" "text-primary-fixed"] "forum")
       [:h2 {:class ["font-headline" "text-headline-md" "text-text-primary"]}
        (t :comments/discussion)]]
      [:span {:class ["inline-flex" "items-center" "px-2.5" "py-1" "rounded-full"
                      "bg-surface-container" "border" "border-border-subtle"
                      "font-label" "text-label-xs" "text-on-surface-variant" "tabular-nums"]}
       (t :comments/count comment-count)]]
     (if signed-in?
       (add-comment-form {:add-comment-action add-comment-action
                          :parent-id nil
                          :return-to return-to
                          :current-user-avatar current-user-avatar
                          :current-user-name current-user-name
                          :translator translator
                          :locale locale})
       (login-callout t login-url))
     [:div {:class ["pt-4" "border-t" "border-border-subtle" "space-y-4"]}
      (if (seq comments)
        (for [comment-model comments]
          (show-comment (assoc comment-model :signed-in? signed-in? :translator translator :locale locale)))
        [:p {:class ["font-body" "text-body-sm" "text-text-muted" "text-center" "py-4"]}
         (t :comments/no-comments)])]
     [:dialog {:id "reply-modal"
               :aria-labelledby "reply-modal-title"
               :class ["m-auto" "w-[calc(100%-2rem)]" "max-w-lg" "rounded-xl"
                       "border" "border-border" "bg-surface-container-low"
                       "text-text-primary" "shadow-2xl" "p-0"
                       "backdrop:bg-canvas-base/80" "backdrop:backdrop-blur-md"]
               :data-effect "$showCommentModal ? (el.open || el.showModal()) : (el.open && el.close())"
               :data-on:close "$showCommentModal = false"
               :data-on:click "evt.target === el && ($showCommentModal = false)"}
      [:div {:id "comment-modal"}]]]))

(ns galt.learn.adapters.presentation.admin.lesson-form
  (:require
    [charred.api :as charred]
    [galt.core.views.new-layout :refer [icon]]
    [galt.learn.domain.entities.lesson :as lesson-entity]
    [galt.learn.domain.topics :as topics]
    [java-time.api :as jt]))

(def input-classes
  ["w-full" "bg-surface-container-lowest" "border" "border-border-subtle" "text-on-surface"
   "font-body" "text-body-md" "px-4" "py-3" "rounded" "focus:outline-none"
   "focus:border-border-gold" "transition-all"])

(def label-classes
  ["flex" "items-center" "justify-between" "font-label" "text-label-sm" "uppercase"
   "tracking-wider" "text-on-surface-variant"])

(def button-secondary
  ["px-4" "py-2" "rounded" "bg-surface-container-high" "hover:bg-surface-container-highest"
   "border" "border-border-gold/30" "text-text-primary" "font-label" "text-label-sm"
   "uppercase" "tracking-wider" "transition-all"])

(def button-primary
  ["px-5" "py-2.5" "rounded" "bg-primary" "hover:text-on-primary-fixed" "hover:bg-primary-fixed" "text-on-primary"
   "font-label" "text-label-sm" "font-bold" "uppercase" "tracking-wider"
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
    [:ul {:id "lesson-errors" :class ["flex" "flex-col" "gap-1" "text-status-error" "font-body" "text-body-sm"]}
     (for [error errors] [:li error])]))

(defn warning-list
  [warnings]
  (when (seq warnings)
    [:div {:id "import-warnings"
           :role "status"
           :aria-live "polite"
           :class ["flex" "flex-col" "gap-2" "p-4" "rounded"
                   "bg-secondary-container/20" "border" "border-secondary/40"]}
     [:h2 {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider" "text-secondary"]}
      "Import warnings"]
     [:ul {:class ["flex" "flex-col" "gap-1" "font-body" "text-body-sm" "text-text-primary"]}
      (for [warning warnings] [:li warning])]]))

(defn staged-file-url
  [import-token file-key]
  (str "/learn/admin/import/staged/" import-token "/" (name file-key)))

(def ^:private discard-form-id "discard-import-form")

(defn discard-form
  [import-token]
  (when import-token
    [:form {:id discard-form-id :method "POST"
            :action (str "/learn/admin/import/" import-token "/discard")}]))

(defn discard-control
  [import-token]
  (if import-token
    [:button {:type "submit" :form discard-form-id :class button-secondary} "Discard import"]
    [:a {:href "/learn/admin" :class button-secondary} "Discard"]))

(defn- slug-status
  []
  [:p {:id "slug-status"
       :class ["font-mono" "text-label-xs" "text-status-error" "min-h-4"]
       :data-text "$slugStatus"}])

(defn- canonical-uri
  [root-url]
  [:div {:class ["flex" "items-center" "bg-surface-container-lowest" "border" "border-border-subtle"
                 "rounded" "px-3" "py-2" "text-xs" "font-mono"]}
   [:span {:class ["text-outline"]} (str root-url "/learn/")]
   [:input {:id "lesson-slug" :name "slug" :data-bind "slug"
            :data-on:input__debounce.300ms "$slugEdited = true; @get('/learn/admin/lesson/slug-check')"
            :class ["bg-transparent" "text-primary-fixed" "font-mono" "text-xs" "focus:outline-none" "flex-1"]}]
   [:span {:class ["text-text-muted" "text-label-xs" "uppercase" "tracking-wider"]} "Canonical URI"]])

(defn topic-signals
  [names]
  {:topics (vec (or names []))
   :topicInput ""
   :matches []
   :highlight -1
   :maxTopics topics/max-topics
   :maxTopicLength topics/max-topic-length
   :maxMatches topics/max-matches})

(def ^:private topic-search-action
  (str "$highlight = -1; @get('/learn/admin/topics/search', "
       "{filterSignals: {include: /^(topicInput|topics)$/}})"))

(def ^:private topic-keydown
  (str "if (evt.key === 'Enter') { evt.preventDefault(); "
       "if ($matches.length > 0) { const t = $matches[($highlight >= 0 && $highlight < $matches.length) ? $highlight : 0]; "
       "$topics.length < $maxTopics && t.length <= $maxTopicLength"
       " && !$topics.includes(t) && $topics.push(t) "
       "} else { const t = $topicInput.trim().toLowerCase(); "
       "t !== '' && t.length <= $maxTopicLength && $topics.length < $maxTopics"
       " && !$topics.includes(t) && $topics.push(t) } "
       "$topicInput = ''; $matches = []; $highlight = -1 "
       "} else if (evt.key === 'ArrowDown') { "
       "$highlight = $matches.length > 0 ? Math.min($highlight + 1, $matches.length - 1) : -1 "
       "} else if (evt.key === 'ArrowUp') { "
       "$highlight = $matches.length > 0 ? Math.max($highlight - 1, 0) : -1 "
       "} else if (evt.key === 'Escape') { $matches = [] }"))

(def ^:private combobox-classes
  ["flex" "flex-wrap" "items-center" "gap-1" "w-full"
   "px-3" "py-2" "border" "border-border-subtle" "bg-surface-container-lowest"
   "rounded" "transition-all" "focus-within:border-border-gold"])

(def ^:private topic-suggestion-classes
  ["w-full" "text-left" "px-3" "py-2" "font-body" "text-body-sm" "capitalize"
   "text-on-surface" "transition-colors" "hover:bg-surface-container-high"
   "data-[active=true]:bg-surface-container-high"
   "data-[active=true]:text-primary-fixed"])

(defn- topic-pill-slot
  [i]
  [:div {:id (str "topic-pill-" i)
         :data-show (str "$topics.length > " i)
         :class ["inline-flex" "items-center" "gap-1" "px-2" "py-1"
                 "font-mono" "text-label-sm"
                 "bg-surface-container-high" "border" "border-border-gold/30"
                 "text-primary-fixed" "rounded-full"]}
   [:span {:class ["capitalize"]
           :data-text (str "$topics.length > " i " ? $topics[" i "] : ''")}]
   [:button {:type "button" :title "Remove topic" :aria-label "Remove topic"
             :data-on:click__prevent (str "$topics.splice(" i ", 1)")
             :class ["text-body-sm" "leading-none" "text-text-muted"
                     "transition-colors" "hover:text-primary-fixed"]}
    "×"]
   [:input {:type "hidden" :name "topics"
            :data-attr:value (str "$topics.length > " i " ? $topics[" i "] : ''")}]])

(defn- topic-suggestion-slot
  [i]
  [:button {:id (str "topic-suggestion-" i)
            :type "button"
            :data-show (str "$matches.length > " i)
            :data-attr:data-active (str "$highlight === " i)
            :data-on:mousedown__prevent "evt.preventDefault()"
            :data-on:click__prevent
            (str "$topics.length < $maxTopics"
                 " && $matches[" i "].length <= $maxTopicLength"
                 " && !$topics.includes($matches[" i "])"
                 " && $topics.push($matches[" i "]); "
                 "$topicInput = ''; $matches = []; $highlight = -1")
            :class topic-suggestion-classes}
   [:span {:data-text (str "$matches.length > " i " ? $matches[" i "] : ''")}]])

(defn topics-field
  [_names]
  [:div {:id "topics-combobox" :class ["flex" "flex-col" "gap-2"]}
   [:label {:class label-classes}
    [:span "Topics"]
    [:span {:class ["text-text-muted" "text-label-xs" "normal-case"]}
     "(" [:span {:id "topics-count" :data-text "$topics.length"}] " Active)"]]
   [:div {:class ["relative"]}
    [:div {:class combobox-classes}
     [:span {:class ["font-mono" "text-body-sm" "text-primary-fixed"]} "+"]
     (for [i (range topics/max-topics)] (topic-pill-slot i))
     [:input {:id "topics-input" :data-bind "topicInput" :autocomplete "off"
              :placeholder "Add topic and press Enter…"
              :data-on:keydown topic-keydown
              :data-on:input__debounce.300ms topic-search-action
              :data-on:blur__delay.200ms "$matches = []"
              :class ["flex-1" "min-w-48" "px-1" "py-1"
                      "font-body" "text-body-md"
                      "bg-transparent" "border-none" "text-on-surface"
                      "focus:outline-none"]}]]
    [:div {:id "topics-suggestions"
           :data-show "$topicInput.length > 0 && $matches.length > 0"
           :class ["absolute" "left-0" "right-0" "top-full" "mt-1" "z-30"
                   "flex" "flex-col" "border" "border-border-subtle"
                   "bg-surface-container" "rounded" "shadow-lg" "overflow-hidden"]}
     (for [i (range topics/max-matches)] (topic-suggestion-slot i))]]])

(def ^:private thumbnail-upload-form-id "thumbnail-upload-form")

(def ^:private thumbnail-upload-action
  (str "el.files && el.files.length && @post('/files?module=thumbnail&as=thumbnailUrl', "
       "{contentType: 'form', selector: '#" thumbnail-upload-form-id "'})"))

(defn thumbnail-upload-form
  []
  [:form {:id thumbnail-upload-form-id
          :method "post"
          :enctype "multipart/form-data"}])

(def ^:private video-upload-form-id "video-upload-form")

(def ^:private video-upload-action
  (str "el.files && el.files.length && (@post('/files?module=video&as=videoUrl', "
       "{contentType: 'form', selector: '#" video-upload-form-id "'}), "
       "($videoMode = 'upload'))"))

(defn- video-upload-form
  []
  [:form {:id video-upload-form-id
          :method "post"
          :enctype "multipart/form-data"}])

(defn thumbnail-field
  [_thumbnail-url]
  [:div {:class ["flex" "flex-col" "gap-3"]}
   [:label {:class label-classes}
    [:span "Thumbnail"]
    [:span {:class ["text-text-muted" "text-label-xs" "normal-case"]} "16:9"]]
   [:div {:class ["relative" "rounded" "overflow-hidden" "aspect-video" "bg-surface-container-low"
                  "border" "border-border-subtle" "flex" "items-center" "justify-center"]}
    [:img {:id "thumbnail-preview" :alt "Lesson thumbnail"
           :data-attr:src "$thumbnailUrl" :data-show "$thumbnailUrl !== ''"
           :class ["w-full" "h-full" "object-cover"]}]
    [:span {:id "thumbnail-empty" :data-show "$thumbnailUrl === ''"
            :class ["material-symbols-outlined" "text-text-muted"]} "image"]]
   [:div {:class ["flex" "items-center" "gap-2"]}
    [:label {:class (into button-secondary ["cursor-pointer" "flex" "items-center" "gap-2"])}
     (icon ["text-[16px]"] "upload_file")
     [:span "Replace"]
     [:input {:data-indicator:thumbnail-uploading ""
              :type "file" :name "uploaded-file" :form thumbnail-upload-form-id
              :accept "image/*"
              :data-on:change thumbnail-upload-action
              :class ["sr-only"]}]]
    [:button {:type "button" :class (into button-secondary ["!px-3"])
              :data-on:click "$thumbnailUrl = ''"
              :title "Remove thumbnail"}
     (icon ["text-[16px]"] "close")]]
   [:span {:class ["font-mono" "text-label-xs" "text-text-muted"]
           :data-show "$thumbnailUploading"} "Uploading…"]
   [:input {:type "hidden" :name "thumbnail-url" :data-bind "thumbnailUrl"}]])

(defn- video-field
  []
  [:div {:class ["flex" "flex-col" "gap-3"]}
   [:div {:class ["flex" "items-center" "justify-between"]}
    [:label {:class label-classes} [:span "Video"]]
    [:div {:class ["flex" "items-center" "p-0.5" "rounded" "bg-surface-container-lowest"
                   "border" "border-border-subtle" "font-mono" "text-label-xs"]}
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
     [:span {:class ["font-body" "text-body-sm" "text-on-surface-variant"]} "Click to upload a video file"]
     [:span {:class ["font-mono" "text-label-xs" "text-text-muted"]} "MP4 or WebM"]
     [:input {:data-indicator:video-uploading ""
              :type "file" :name "uploaded-file" :form video-upload-form-id
              :accept "video/mp4,video/webm,video/*"
              :data-on:change video-upload-action
              :class ["sr-only"]}]]]
   [:span {:class ["font-mono" "text-label-xs" "text-text-muted"]
           :data-show "$videoUploading"} "Uploading…"]
   [:video {:controls true
            :class ["w-full" "aspect-video" "rounded" "border" "border-border-subtle"
                    "bg-surface-container-low"]
            :data-attr:src "$videoUrl"
            :data-show "$videoUrl !== ''"}]
   [:div {:class ["flex" "items-center" "gap-2"] :data-show "$videoUrl !== ''"}
    [:button {:type "button" :class (into button-secondary ["!px-3"])
              :data-on:click "$videoUrl = ''"}
     (icon ["text-[16px]"] "delete") "Remove video"]]
   [:input {:type "hidden" :name "video-source" :data-bind "videoUrl"}]])

(def ^:private answer-letters ["A" "B" "C" "D" "E"])

(def ^:private blank-question-js
  "{id: null, prompt: '', answers: [{id: null, body: ''}, {id: null, body: ''}], correctIndex: 0}")

(def ^:private enable-quiz-js
  (str "$quizEnabled = true; "
       "if ($quizQuestions.length === 0) { $quizQuestions = [" blank-question-js "]; $quizExpanded = 0 } "
       "else if ($quizExpanded < 0) { $quizExpanded = 0 }"))

(def ^:private toggle-quiz-js
  (str "if (evt.target.checked) { " enable-quiz-js " } else { $quizEnabled = false }"))

(def ^:private add-question-js
  (str "if ($quizQuestions.length < " lesson-entity/max-quiz-questions ") { "
       "$quizQuestions = [...$quizQuestions, " blank-question-js "]; "
       "$quizExpanded = $quizQuestions.length - 1 }"))

(defn- delete-question-js
  [q]
  (str "if ($quizQuestions.length > " lesson-entity/min-quiz-questions ") { "
       "$quizQuestions = $quizQuestions.filter((_, i) => i !== " q "); "
       "if ($quizExpanded === " q ") { $quizExpanded = Math.min(" q ", $quizQuestions.length - 1) } "
       "else if ($quizExpanded > " q ") { $quizExpanded-- } }"))

(defn- remove-answer-js
  [q a]
  (str "const q = ($quizQuestions).at(" q "); "
       "if (q && q.answers.length > " lesson-entity/min-quiz-answers ") { "
       "const nextAnswers = q.answers.filter((_, j) => j !== " a "); "
       "let ci = q.correctIndex; "
       "if (ci >= nextAnswers.length) { ci = nextAnswers.length - 1 } "
       "else if (ci > " a ") { ci-- } "
       "$quizQuestions = $quizQuestions.map((x, i) => i === " q " ? {...x, answers: nextAnswers, correctIndex: ci} : x) }"))

(defn- add-answer-js
  [q]
  (str "const q = ($quizQuestions).at(" q "); "
       "if (q && q.answers.length < " lesson-entity/max-quiz-answers ") { "
       "$quizQuestions = $quizQuestions.map((x, i) => i === " q " ? {...x, answers: [...x.answers, {id: null, body: ''}]} : x) }"))

(defn- quiz-signals
  [quiz]
  (let [enabled? (boolean (and quiz (not (:disabled quiz))))
        questions (mapv (fn [{:keys [id prompt answers]}]
                          {:id (some-> id str)
                           :prompt (or prompt "")
                           :correctIndex (or (first (keep-indexed #(when (:correct? %2) %1) answers)) 0)
                           :answers (mapv (fn [{:keys [id body]}]
                                            {:id (some-> id str) :body (or body "")})
                                          answers)})
                        (:questions quiz))]
    {:quizEnabled enabled?
     :quizQuestions questions
     :quizExpanded (if (and enabled? (seq questions)) 0 -1)}))

(def ^:private quiz-input-classes
  ["w-full" "px-3.5" "py-2.5" "font-body" "text-body-sm" "font-medium"
   "bg-surface-container-lowest" "border" "border-border-subtle" "text-text-primary"
   "rounded" "focus:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"
   "focus:border-primary"])

(def ^:private answer-input-classes
  ["flex-1" "min-w-0" "px-3" "py-2" "font-body" "text-body-sm"
   "bg-surface-container-lowest" "border" "border-border-subtle" "text-text-primary"
   "rounded" "focus:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"
   "focus:border-primary"])

(def ^:private radio-label-classes
  ["inline-flex" "items-center" "gap-1.5" "px-2.5" "py-2" "shrink-0"
   "bg-surface-container" "border" "border-border" "text-text-muted" "rounded"
   "cursor-pointer" "transition-colors" "hover:text-text-primary"
   "data-[active=true]:bg-primary-container" "data-[active=true]:border-primary"
   "data-[active=true]:text-on-primary-container"])

(def ^:private quiz-pill-base-classes
  ["px-2" "py-0.5" "font-label" "text-label-xs" "border" "rounded"])

(def ^:private quiz-action-button-classes
  ["flex" "items-center" "gap-1" "px-3" "py-1.5" "font-label" "text-label-xs"
   "uppercase" "tracking-wider" "bg-surface-container-high" "border" "border-border-gold"
   "text-primary" "rounded-lg" "transition-all" "hover:bg-surface-container-highest"
   "disabled:opacity-40" "disabled:cursor-not-allowed" "disabled:text-text-muted"])

(defn- answer-row-slot
  [q a]
  (let [letter (nth answer-letters a)
        q-ref (str "($quizQuestions).at(" q ")")
        a-ref (str "(" q-ref "?.answers?.at(" a "))")]
    [:div {:id (str "quiz-q-" q "-a-" a)
           :data-show (str "(" q-ref "?.answers?.length || 0) > " a)
           :class ["flex" "items-center" "gap-2"]}
     [:label {:class radio-label-classes
              :data-attr:data-active (str "(" q-ref "?.correctIndex === " a ") ? 'true' : 'false'")}
      [:input {:type "radio"
               :name (str "quiz-correct-" q)
               :value (str a)
               :data-effect (str "el.checked = (" q-ref "?.correctIndex === " a ")")
               :data-on:change (str "$quizQuestions = $quizQuestions.map((x, i) => i === " q " ? {...x, correctIndex: " a "} : x)")
               :class ["w-3.5" "h-3.5" "accent-primary" "cursor-pointer"]}]
      [:span {:class ["font-label" "text-label-xs" "font-bold"]} letter]]
     [:input {:type "text"
              :maxlength lesson-entity/max-quiz-answer-length
              :placeholder (str "Answer choice " letter "...")
              :data-effect (str "const v = " a-ref "?.body || ''; if (el.value !== v) el.value = v")
              :data-on:input (str "$quizQuestions = $quizQuestions.map((x, i) => i === " q " ? {...x, answers: x.answers.map((y, j) => j === " a " ? {...y, body: evt.target.value} : y)} : x)")
              :class answer-input-classes}]
     [:button {:type "button"
               :title "Remove answer"
               :aria-label "Remove answer"
               :data-attr:disabled (str "(" q-ref "?.answers?.length || 0) <= " lesson-entity/min-quiz-answers)
               :data-on:click (remove-answer-js q a)
               :class ["p-2" "bg-surface-container" "border" "border-border" "text-text-muted"
                       "rounded" "transition-colors" "cursor-pointer" "hover:text-status-error"
                       "disabled:opacity-40" "disabled:cursor-not-allowed" "disabled:hover:text-text-muted"]}
      (icon ["text-[15px]" "leading-none"] "close")]]))

(defn- question-card-slot
  [q]
  (let [q-ref (str "($quizQuestions).at(" q ")")]
    [:div {:id (str "quiz-question-" q)
           :data-show (str "$quizQuestions.length > " q)
           :data-attr:data-expanded (str "$quizExpanded === " q " ? 'true' : 'false'")
           :class ["overflow-hidden" "bg-surface-container-lowest" "border" "border-border-subtle"
                   "rounded-lg" "transition-colors" "data-[expanded=true]:border-primary"]}
     [:div {:data-on:click (str "$quizExpanded = ($quizExpanded === " q " ? -1 : " q ")")
            :class ["flex" "items-center" "justify-between" "gap-3" "px-4" "py-3"
                    "cursor-pointer" "transition-colors" "hover:bg-surface-container/60"]}
      [:div {:class ["flex" "items-center" "gap-3" "min-w-0"]}
       [:span {:class (into quiz-pill-base-classes
                            ["shrink-0" "font-bold" "bg-surface-container" "border-border-gold" "text-primary"])}
        (str "Q" (inc q))]
       [:span {:data-text (str "(" q-ref "?.prompt?.trim()) ? " q-ref ".prompt : 'Untitled question...'")
               :class ["font-body" "text-body-sm" "text-text-primary" "truncate"]}]]
      [:div {:class ["flex" "items-center" "gap-2.5" "shrink-0"]}
       [:span {:data-text (str "(" q-ref "?.answers?.length || 0) + ' Answers'")
               :class (into quiz-pill-base-classes
                            ["hidden" "bg-surface-container" "border-border" "text-text-muted" "sm:inline-flex"])}]
       [:span {:data-text (str "'✓ ' + (['A','B','C','D','E'][" q-ref "?.correctIndex ?? 0] || 'A')")
               :class (into quiz-pill-base-classes
                            ["bg-primary-container" "border-border-gold" "text-on-primary-container"])}]
       [:button {:type "button"
                 :title "Delete question"
                 :aria-label "Delete question"
                 :data-show (str "$quizQuestions.length > " lesson-entity/min-quiz-questions)
                 :data-on:click__stop (delete-question-js q)
                 :class ["p-1" "text-text-muted" "transition-colors" "hover:text-status-error"]}
        (icon ["text-[16px]"] "delete")]
       [:span {:data-attr:data-expanded (str "$quizExpanded === " q " ? 'true' : 'false'")
               :class ["material-symbols-outlined" "text-[18px]" "text-text-muted"
                       "transition-transform" "data-[expanded=true]:rotate-180"
                       "data-[expanded=true]:text-primary"]}
        "expand_more"]]]
     [:div {:data-show (str "$quizExpanded === " q)
            :class ["flex" "flex-col" "gap-3" "p-4" "pt-3"
                    "bg-surface-container-low/40" "border-t" "border-border-subtle"]}
      [:input {:type "text"
               :maxlength lesson-entity/max-quiz-prompt-length
               :placeholder "Enter question prompt..."
               :data-effect (str "const v = " q-ref "?.prompt || ''; if (el.value !== v) el.value = v")
               :data-on:input (str "$quizQuestions = $quizQuestions.map((x, i) => i === " q " ? {...x, prompt: evt.target.value} : x)")
               :class quiz-input-classes}]
      [:div {:class ["flex" "flex-col" "gap-2"]}
       (for [a (range lesson-entity/max-quiz-answers)]
         (answer-row-slot q a))]
      [:div {:class ["flex" "items-center" "justify-between" "pt-1"]}
       [:span {:class ["font-label" "text-label-xs" "uppercase" "tracking-wider" "text-text-muted"]}
        (str lesson-entity/min-quiz-answers "–" lesson-entity/max-quiz-answers " choices • Mark 1 correct")]
       [:button {:type "button"
                 :data-attr:disabled (str "(" q-ref "?.answers?.length || 0) >= " lesson-entity/max-quiz-answers)
                 :data-on:click (add-answer-js q)
                 :class ["inline-flex" "items-center" "gap-1" "px-3" "py-1.5"
                         "font-label" "text-label-xs" "uppercase" "tracking-wider"
                         "bg-surface-container-high" "border" "border-border" "text-primary"
                         "rounded-lg" "cursor-pointer" "transition-colors" "hover:border-primary"
                         "disabled:opacity-40" "disabled:cursor-not-allowed"
                         "disabled:text-text-muted" "disabled:hover:border-border"]}
        (icon ["text-[14px]"] "add")
        [:span {:data-text (str "'Add Answer (' + (" q-ref "?.answers?.length || 0) + '/"
                                lesson-entity/max-quiz-answers ")'")}]]]]]))

(defn- quiz-section
  [signals]
  [:div {:id "quiz-section"
         :class ["flex" "flex-col" "gap-4" "pt-2" "border-t" "border-border-subtle"]}
   [:input {:type "hidden"
            :name "quiz-json"
            :value (charred/write-json-str {:enabled (:quizEnabled signals)
                                            :questions (:quizQuestions signals)})
            :data-effect "el.value = JSON.stringify({enabled: $quizEnabled, questions: $quizQuestions})"}]
   [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-3"]}
    [:div {:class ["flex" "items-center" "gap-3"]}
     [:label {:class ["flex" "items-center" "gap-2" "font-label" "text-label-xs"
                      "uppercase" "tracking-wider" "text-on-surface-variant"]}
      "Lesson Quiz"
      [:span {:class ["px-2" "py-0.5" "font-label" "text-label-xs"
                      "bg-surface-container" "border" "border-border" "text-text-muted" "rounded"]}
       "OPTIONAL"]]
     [:span {:id "quiz-summary"
             :data-show "$quizEnabled"
             :data-text "$quizQuestions.length + ($quizQuestions.length === 1 ? ' Question' : ' Questions') + ' • Click row to expand'"
             :class ["font-label" "text-label-xs" "text-primary"]}]]
    [:div {:class ["flex" "items-center" "gap-3"]}
     [:button {:id "add-quiz-question-btn"
               :type "button"
               :data-show "$quizEnabled"
               :data-attr:disabled (str "$quizQuestions.length >= " lesson-entity/max-quiz-questions)
               :data-on:click add-question-js
               :class quiz-action-button-classes}
      (icon ["text-[15px]"] "add")
      "Add Question"]
     [:label {:class ["inline-flex" "items-center" "gap-2" "cursor-pointer" "select-none"]}
      [:span {:data-text "$quizEnabled ? 'Enabled' : 'Disabled'"
              :class ["font-label" "text-label-xs" "uppercase" "tracking-wider" "text-text-muted"]}]
      [:input {:id "quiz-enabled-toggle"
               :type "checkbox"
               :data-effect "el.checked = $quizEnabled"
               :data-on:change toggle-quiz-js
               :class ["sr-only" "peer"]}]
      [:div {:class ["relative" "w-10" "h-5" "bg-surface-container" "border" "border-border"
                     "rounded-full" "transition-colors"
                     "peer-checked:bg-primary-container" "peer-checked:border-primary"
                     "after:content-['']" "after:absolute" "after:top-0.5" "after:left-0.5"
                     "after:w-3.5" "after:h-3.5" "after:rounded-full" "after:bg-text-muted"
                     "after:transition-all" "peer-checked:after:translate-x-5"
                     "peer-checked:after:bg-primary"]}]]]]
   [:div {:id "quiz-empty-state"
          :data-show "!$quizEnabled"
          :class ["flex" "flex-col" "items-center" "justify-between" "gap-4" "p-6"
                  "bg-surface-container-lowest" "border" "border-dashed" "border-border"
                  "rounded-lg" "sm:flex-row"]}
    [:div {:class ["flex" "flex-col" "gap-1"]}
     [:span {:class ["font-label" "text-label-xs" "font-semibold" "text-text-primary"]}
      "Quiz disabled for this lesson"]
     [:span {:class ["font-label" "text-label-xs" "text-text-muted"]}
      (str "Enable to attach " lesson-entity/min-quiz-questions "–" lesson-entity/max-quiz-questions
           " multiple-choice questions (" lesson-entity/min-quiz-answers "–" lesson-entity/max-quiz-answers
           " answers each) below the lesson.")]]
    [:button {:id "include-quiz-btn"
              :type "button"
              :data-on:click enable-quiz-js
              :class ["flex" "items-center" "gap-1.5" "shrink-0" "px-4" "py-2"
                      "font-label" "text-label-xs" "uppercase" "tracking-wider"
                      "bg-surface-container-high" "border" "border-border-gold" "text-primary"
                      "rounded-lg" "transition-all" "hover:bg-surface-container-highest"]}
     (icon ["text-[16px]"] "quiz")
     "Include Quiz"]]
   [:div {:id "quiz-questions-list"
          :data-show "$quizEnabled"
          :class ["flex" "flex-col" "gap-2.5"]}
    (for [q (range lesson-entity/max-quiz-questions)]
      (question-card-slot q))]])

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
                      "px-2" "py-1.5" "text-label-xs" "font-mono" "text-on-surface"]}]
     [:input {:type "time" :name "publish-hour"
              :value (when publish-at (jt/format "HH:mm" publish-at))
              :class ["bg-surface-container-low" "border" "border-border-subtle" "rounded"
                      "px-2" "py-1.5" "text-label-xs" "font-mono" "text-on-surface"]}]
     [:span {:class ["font-mono" "text-label-xs" "text-text-muted"]} "UTC"]]]])

(defn present
  [{:keys [lesson errors root-url saved? mode publish-at warnings import-token staged-media]}]
  (let [{:keys [topics content summary reward-obj thumbnail-url video-url quiz]} lesson
        quiz-state (quiz-signals quiz)
        heading (if (= :new mode) "New Lesson" (str "Edit Lesson: " (:title lesson)))
        staged-url #(when (and import-token (contains? staged-media %))
                      (staged-file-url import-token (get staged-media %)))
        thumbnail-url (or (staged-url :thumbnail) thumbnail-url)
        video-url (or (staged-url :video) video-url)
        video-upload? (or (:video-key lesson) (contains? staged-media :video))]
    {:page-title heading
     :content
     [:div {:class ["w-full" "max-w-[1040px]" "mx-auto" "px-4" "sm:px-6" "lg:px-12" "py-10" "flex" "flex-col" "gap-6"]}
      [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-4" "bg-surface"
                     "border" "border-border-subtle" "px-6" "py-4" "rounded"]}
       [:div {:class ["flex" "flex-col" "gap-2"]}
        [:a {:href "/learn/admin"
             :class ["inline-flex" "items-center" "gap-2" "font-label" "text-label-sm" "uppercase"
                     "tracking-wider" "text-primary-fixed" "hover:text-primary"]}
         (icon ["text-[16px]"] "arrow_back") "Back to Learn Studio"]
        [:h1 {:class ["font-headline" "text-headline-md" "font-bold" "text-text-primary"]} heading]]
       [:div {:class ["flex" "items-center" "gap-3"]}
        (discard-control import-token)
        [:button {:type "submit" :form "lesson-form" :class button-primary}
         (icon ["text-[16px]"] "save") "Save"]]]
      (when saved?
        [:p {:class ["px-4" "py-2" "rounded" "bg-primary/10" "border" "border-border-gold/30"
                     "font-mono" "text-label-sm" "text-primary-fixed"]} "Saved"])
      (warning-list warnings)
      (error-list errors)
      (thumbnail-upload-form)
      (video-upload-form)
      (discard-form import-token)
      [:form {:id "lesson-form" :method "post" :enctype "multipart/form-data"
              :action (if (= :new mode) "/learn/admin/lesson" (str "/learn/admin/lesson/" (:id lesson)))
              :class ["flex" "flex-col" "gap-8" "bg-surface" "border" "border-border-subtle" "rounded" "p-6" "lg:p-8"]
              :data-signals (charred/write-json-str
                              (merge (topic-signals topics)
                                     quiz-state
                                     {:title (or (:title lesson) "")
                                      :slug (or (:slug lesson) "")
                                      :summary (or summary "")
                                      :content (or content "")
                                      :slugEdited false
                                      :slugStatus ""
                                      :thumbnailUrl (or thumbnail-url "")
                                      :videoUrl (or video-url "")
                                      :videoMode (if video-upload? "upload" "url")
                                      :publishTiming (cond
                                                       (nil? publish-at) "draft"
                                                       (jt/after? publish-at (jt/local-date-time)) "scheduled"
                                                       :else "immediate")}))}
       (when (= :edit mode)
         [:input {:type "hidden" :name "_method" :value "PUT"}])
       (when import-token
         [:input {:type "hidden" :name "import-token" :value import-token}])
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
        (thumbnail-field thumbnail-url)
        (video-field)]
       [:div {:class ["flex" "flex-col" "sm:flex-row" "sm:items-end" "gap-6"]}
        [:div {:class ["flex" "flex-col" "gap-2" "w-full" "max-w-[240px]"]}
         (field "Reward (OBJ)"
                [:input {:type "number" :name "reward-obj" :min 0 :step 1 :value (or reward-obj 0)
                         :class input-classes}])]
        [:label {:class ["flex" "items-center" "gap-3" "px-4" "py-3" "rounded"
                         "bg-surface-container-lowest" "border" "border-border-subtle"
                         "cursor-pointer" "select-none" "hover:border-border-gold/50" "transition-colors"]}
         [:input {:id "lesson-is-free"
                  :type "checkbox"
                  :name "is-free"
                  :value "true"
                  :checked (boolean (:is-free lesson))
                  :class ["w-4" "h-4" "accent-primary" "cursor-pointer"]}]
         [:span {:class ["font-body" "text-body-sm" "text-text-primary"]}
          "Free lesson (accessible without logging in)"]]]
       (quiz-section quiz-state)
       (publish-field publish-at)
       [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-4" "pt-4" "border-t" "border-border-subtle"]}
        [:span {:class ["font-mono" "text-label-xs" "text-text-muted"]} "Stored in the Learn catalogue"]
        [:div {:class ["flex" "items-center" "gap-3"]}
         (discard-control import-token)
         [:button {:type "submit" :class button-primary}
          (icon ["text-[16px]"] "verified") "Save"]]]]]}))

(ns galt.learn.adapters.presentation.quiz
  (:require [charred.api :as charred]
            [galt.core.views.landing-buttons :as buttons]
            [galt.core.views.new-layout :as layout]
            [galt.learn.domain.use-cases.learning-progress :as lp])
  (:import [java.net URLEncoder]))

(def ^:private primary-button-classes
  ["w-full" "sm:w-auto" "px-8" "py-3.5" "rounded-lg" "bg-primary" "text-on-primary"
   "font-label" "text-label-md" "font-semibold" "tracking-wider" "uppercase"
   "flex" "items-center" "justify-center" "gap-2"
   "shadow-[0_0_16px_rgba(245,194,66,0.3)]" "hover:bg-primary-fixed"
   "transition-all" "active:scale-[0.98]" "cursor-pointer"
   "disabled:opacity-50" "disabled:cursor-not-allowed"])

(def ^:private modal-classes
  ["m-auto" "w-full" "max-w-md" "rounded-xl" "border" "border-border-gold/40"
   "bg-surface-container-low" "text-text-primary" "shadow-2xl"
   "backdrop:bg-canvas-base/80"])

(defn enabled-quiz
  [lesson]
  (lp/enabled-quiz lesson))

(defn login-dialog
  [slug]
  (let [return-to (URLEncoder/encode (str "/learn/" slug) "UTF-8")]
    [:dialog {:id "quiz-login-dialog"
              :aria-labelledby "quiz-login-dialog-title"
              :class modal-classes
              :data-effect "$quizLoginOpen ? (el.open || el.showModal()) : (el.open && el.close())"
              :data-on:close "$quizLoginOpen = false"
              :data-on:click "evt.target === el && ($quizLoginOpen = false)"}
     [:div {:class ["flex" "flex-col" "gap-4" "p-6"]}
      [:h2 {:id "quiz-login-dialog-title"
            :class ["font-headline" "text-headline-md" "text-text-primary"]}
       "Log in to take the quiz"]
      [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant" "text-pretty"]}
       "Become a GALT user and log in to take the lesson quiz, record your progress, and get access to more lessons and features. No email or personal information needed."]
      [:div {:class ["flex" "flex-col-reverse" "sm:flex-row" "justify-end" "gap-3" "pt-2"]}
       [:button {:type "button"
                 :data-on:click "$quizLoginOpen = false"
                 :class buttons/secondary-dialog-classes}
        "Not now"]
       [:a {:href (str "/login?return_to=" return-to)
            :class buttons/primary-dialog-classes}
        "Log in"]]]]))

(defn- option-row
  [{:keys [id body]} {:keys [mode chosen-answer-id correct-answer-id]}]
  (let [checked-mode? (= mode :checked)
        correct-row? (and checked-mode? (= id correct-answer-id))
        wrong-chosen? (and checked-mode? (= id chosen-answer-id) (not correct-row?))
        row-classes (cond
                      correct-row?
                      ["quiz-correct-row" "flex" "items-center" "justify-between" "gap-3" "p-4" "rounded-lg"
                       "border" "border-status-success" "bg-status-success/10"]
                      wrong-chosen?
                      ["quiz-wrong-row" "flex" "items-center" "justify-between" "gap-3" "p-4" "rounded-lg"
                       "border" "border-status-error" "bg-status-error/10" "text-status-error"]
                      :else
                      ["flex" "items-center" "justify-between" "gap-3" "p-4" "rounded-lg"
                       "border" "border-border-subtle" "bg-surface-container-low"
                       (if checked-mode? "opacity-75" "hover:border-border-gold/60")
                       (when-not checked-mode? "cursor-pointer")
                       "transition-colors"])
        text-classes (if wrong-chosen?
                       ["font-body" "text-body-md" "text-status-error" "font-medium"]
                       ["font-body" "text-body-md" "text-text-primary"])]
    [:label {:id (str "quiz-opt-" id)
             :class (vec (keep identity row-classes))}
     [:span {:class ["flex" "items-center" "gap-3"]}
      [:input (cond-> {:id (str "quiz-radio-" id)
                       :type "radio"
                       :name "quiz-answer"
                       :value (str id)
                       :class ["accent-primary" "w-4" "h-4" "shrink-0"]}
                (not checked-mode?) (assoc :data-bind "quizAnswer")
                checked-mode? (assoc :disabled true)
                (and checked-mode? (= id chosen-answer-id)) (assoc :checked true))]
      [:span {:class text-classes} body]]
     (when correct-row?
       (layout/icon ["quiz-correct-icon" "text-status-success" "text-headline-sm" "shrink-0"]
                    "check_circle"))]))

(defn- action-button
  [slug signed-in? {:keys [mode last-question?]}]
  (case mode
    :checked
    (if last-question?
      [:button {:id "quiz-retake-btn"
                :type "button"
                :class primary-button-classes
                :data-on:click (str "@post('/learn/" slug "/quiz/retake')")}
       [:span "Take the quiz again"]
       (layout/icon ["text-[18px]"] "refresh")]
      [:button {:id "quiz-next-btn"
                :type "button"
                :class primary-button-classes
                :data-on:click (str "@post('/learn/" slug "/quiz/next')")}
       [:span "Next question"]
       (layout/icon ["text-[18px]"] "arrow_forward")])

    :summary
    [:button {:id "quiz-retake-btn"
              :type "button"
              :class primary-button-classes
              :data-on:click (str "@post('/learn/" slug "/quiz/retake')")}
     [:span "Take the quiz again"]
     (layout/icon ["text-[18px]"] "refresh")]

    (if signed-in?
      [:button {:id "quiz-check-btn"
                :type "button"
                :class primary-button-classes
                :data-attr:disabled "$quizAnswer === ''"
                :data-on:click (str "@post('/learn/" slug "/quiz/check')")}
       [:span "Check answer"]
       (layout/icon ["text-[18px]"] "check_circle")]
      [:button {:id "quiz-login-btn"
                :type "button"
                :class primary-button-classes
                :data-on:click "$quizLoginOpen = true"}
       [:span "Check answer"]
       (layout/icon ["text-[18px]"] "check_circle")])))

(defn card
  [{:keys [slug signed-in? quiz quiz-state]}]
  (let [{:keys [mode question-index total question correct-count] :as state}
        (or quiz-state (lp/quiz-view-state quiz nil))
        signals (cond-> {:quizAnswer "" :quizLoginOpen false}
                  question (assoc :quizQuestionId (str (:id question))))]
    [:section {:id "quiz-card"
               :class ["w-full" "mt-6" "p-5" "sm:p-8" "rounded-xl" "bg-surface-container"
                       "shadow-xl" "flex" "flex-col" "gap-6" "border" "border-border-subtle"]
               :data-signals (charred/write-json-str signals)}
     [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-3"]}
      [:div {:class ["flex" "items-center" "gap-2.5"]}
       (layout/icon ["text-headline-md" "text-secondary"] "psychology")
       [:h2 {:class ["font-headline" "text-headline-md" "font-bold" "text-text-primary"]}
        "Lesson Quiz"]]
      (when (not= mode :summary)
        [:span {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider" "text-on-surface-variant"]}
         (str "Question " (inc question-index) " of " total)])]
     (if (= mode :summary)
       [:div {:class ["flex" "flex-col" "gap-2"]}
        [:p {:class ["font-headline" "text-headline-sm" "font-semibold" "text-text-primary"]}
         (str "Latest score: " correct-count " / " total " correct")]
        [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant"]}
         "You can retake the quiz anytime to improve your best score."]]
       [:div {:class ["flex" "flex-col" "gap-6"]}
        [:p {:class ["font-headline" "text-headline-sm" "font-semibold" "text-text-primary"]}
         (:prompt question)]
        [:div {:id "quiz-options" :role "radiogroup" :class ["flex" "flex-col" "gap-3"]}
         (map #(option-row % state) (:answers question))]])
     (let [show-score? (and (= mode :checked) (:last-question? state) (some? correct-count))]
       [:div {:id "quiz-action-row"
              :class ["flex" "flex-wrap" "items-center" (if show-score? "justify-between" "justify-end") "gap-4" "pt-2"]}
        (when show-score?
          [:p {:class ["font-headline" "text-headline-sm" "font-semibold" "text-text-primary"]}
           (str "Score: " correct-count " / " total " correct")])
        (action-button slug signed-in? state)])]))

(defn- preview-option-row
  [idx {:keys [id body correct?]}]
  (let [ans-id (str id)
        wrong-expr (str "$previewChecked && $previewAnswer === '" ans-id "'")
        row-class-expr (if correct?
                         "{'quiz-correct-row': $previewChecked, 'border-status-success': $previewChecked, 'bg-status-success/10': $previewChecked, 'border-border-subtle': !$previewChecked, 'bg-surface-container-low': !$previewChecked}"
                         (str "{'quiz-wrong-row': " wrong-expr
                              ", 'border-status-error': " wrong-expr
                              ", 'bg-status-error/10': " wrong-expr
                              ", 'border-border-subtle': !(" wrong-expr ")"
                              ", 'bg-surface-container-low': !(" wrong-expr ")}"))]
    [:label {:class ["flex" "items-center" "justify-between" "gap-3" "p-4" "rounded-lg"
                     "border" "hover:border-border-gold/60" "cursor-pointer" "transition-colors"]
             :data-class row-class-expr}
     [:span {:class ["flex" "items-center" "gap-3"]}
      [:input {:type "radio"
               :name (str "preview-quiz-answer-" idx)
               :value ans-id
               :data-bind "previewAnswer"
               :data-attr:disabled "$previewChecked"
               :class ["accent-primary" "w-4" "h-4" "shrink-0"]}]
      [:span {:class ["font-body" "text-body-md" "text-text-primary"]
              :data-class (if correct? "{}" (str "{'text-status-error': " wrong-expr "}"))}
       body]]
     (when correct?
       [:span {:data-show "$previewChecked"}
        (layout/icon ["quiz-correct-icon" "text-status-success" "text-headline-sm" "shrink-0"]
                     "check_circle")])]))

(defn preview-card
  [quiz]
  (let [questions (:questions quiz)
        total (count questions)]
    [:section {:id "quiz-card"
               :class ["w-full" "mt-6" "p-5" "sm:p-8" "rounded-xl" "bg-surface-container"
                       "shadow-xl" "flex" "flex-col" "gap-6" "border" "border-border-subtle"]
               :data-signals (charred/write-json-str {:previewIdx 0 :previewAnswer "" :previewChecked false})}
     (map-indexed
      (fn [idx {:keys [prompt answers]}]
        (let [last? (= idx (dec total))]
          [:div {:class ["flex" "flex-col" "gap-6"]
                 :data-show (str "$previewIdx === " idx)}
           [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-3"]}
            [:div {:class ["flex" "items-center" "gap-2.5"]}
             (layout/icon ["text-headline-md" "text-secondary"] "psychology")
             [:h2 {:class ["font-headline" "text-headline-md" "font-bold" "text-text-primary"]}
              "Lesson Quiz"]]
            [:span {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider" "text-on-surface-variant"]}
             (str "Question " (inc idx) " of " total)]]
           [:p {:class ["font-headline" "text-headline-sm" "font-semibold" "text-text-primary"]}
            prompt]
           [:div {:role "radiogroup" :class ["flex" "flex-col" "gap-3"]}
            (map #(preview-option-row idx %) answers)]
           [:div {:class ["flex" "items-center" "justify-end" "pt-2"]}
            [:button {:type "button"
                      :class primary-button-classes
                      :data-show "!$previewChecked"
                      :data-attr:disabled "$previewAnswer === ''"
                      :data-on:click "$previewChecked = true"}
             [:span "Check answer"]
             (layout/icon ["text-[18px]"] "check_circle")]
            (if last?
              [:button {:type "button"
                        :class primary-button-classes
                        :data-show "$previewChecked"
                        :data-on:click "$previewIdx = 0; $previewAnswer = ''; $previewChecked = false"}
               [:span "Take the quiz again"]
               (layout/icon ["text-[18px]"] "refresh")]
              [:button {:type "button"
                        :class primary-button-classes
                        :data-show "$previewChecked"
                        :data-on:click (str "$previewIdx = " (inc idx) "; $previewAnswer = ''; $previewChecked = false")}
               [:span "Next question"]
               (layout/icon ["text-[18px]"] "arrow_forward")])]]))
      questions)]))

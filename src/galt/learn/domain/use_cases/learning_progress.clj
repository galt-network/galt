(ns galt.learn.domain.use-cases.learning-progress
  (:require [galt.learn.domain.learning-progress-repository :as progress]))

(def heartbeat-seconds 15)

(defn read-minutes
  [content]
  (max 1 (long (Math/ceil (/ (count (re-seq #"\S+" (str content))) 200)))))

(defn enabled-quiz
  [lesson]
  (let [quiz (:quiz lesson)]
    (when (and quiz (not (:disabled quiz)) (seq (:questions quiz)))
      quiz)))

(defn lesson-completion-pct
  [lesson progress-row best-correct quiz-question-count]
  (if (:completed-at progress-row)
    100.0
    (let [target-seconds (* 60 (read-minutes (:content lesson)))
          reading-ratio (min 1.0 (/ (double (or (:reading-seconds progress-row) 0))
                                    (double target-seconds)))]
      (if (pos? (or quiz-question-count 0))
        (+ (* 80.0 reading-ratio)
           (* 20.0 (min 1.0 (/ (double (or best-correct 0))
                               (double quiz-question-count)))))
        (* 100.0 reading-ratio)))))

(defn lesson-status
  [progress-row best-correct has-quiz-take? completion-pct]
  (cond
    (or (:completed-at progress-row) (>= completion-pct 100.0)) :completed
    (or (pos? (or (:reading-seconds progress-row) 0))
        (pos? (or best-correct 0))
        has-quiz-take?) :in-progress
    :else :not-started))

(defn progress-summary
  [{:keys [progress-repo]} {:keys [user-id lesson published-lessons latest-take]}]
  (if (or (nil? user-id) (nil? progress-repo))
    {:status :not-started :lesson-pct 0.0 :site-wide-pct 0}
    (let [lesson-ids (mapv :id published-lessons)
          progress-by-id (progress/list-user-lesson-progress progress-repo user-id lesson-ids)
          best-by-id (progress/best-quiz-scores-by-lesson progress-repo user-id lesson-ids)
          qcount-by-id (progress/enabled-quiz-question-counts progress-repo lesson-ids)
          completions (into {}
                            (map (fn [l]
                                   [(:id l)
                                    (lesson-completion-pct l
                                                           (get progress-by-id (:id l))
                                                           (get best-by-id (:id l) 0)
                                                           (get qcount-by-id (:id l) 0))]))
                            published-lessons)
          site-wide-pct (if (seq published-lessons)
                          (Math/round (/ (reduce + 0.0 (vals completions))
                                         (double (count published-lessons))))
                          0)
          this-row (get progress-by-id (:id lesson))
          this-pct (get completions (:id lesson) 0.0)
          this-best (get best-by-id (:id lesson) 0)
          status (lesson-status this-row this-best (or (some? latest-take) (contains? best-by-id (:id lesson))) this-pct)
          target-seconds (* 60 (read-minutes (:content lesson)))
          reading-done? (or (= :completed status)
                            (>= (or (:reading-seconds this-row) 0) target-seconds))]
      {:status status
       :lesson-pct this-pct
       :site-wide-pct site-wide-pct
       :reading-done? reading-done?})))

(defn catalog-lesson-progress
  [{:keys [progress-repo]} user-id published-lessons]
  (let [lesson-ids (mapv :id published-lessons)
        qcount-by-id (if progress-repo
                       (progress/enabled-quiz-question-counts progress-repo lesson-ids)
                       {})
        progress-by-id (if (and user-id progress-repo)
                         (progress/list-user-lesson-progress progress-repo user-id lesson-ids)
                         {})
        best-by-id (if (and user-id progress-repo)
                     (progress/best-quiz-scores-by-lesson progress-repo user-id lesson-ids)
                     {})]
    (into {}
          (map (fn [l]
                 (let [id (:id l)
                       qcount (get qcount-by-id id 0)
                       row (get progress-by-id id)
                       best (get best-by-id id 0)
                       pct (if user-id (lesson-completion-pct l row best qcount) 0.0)]
                   [id {:status (if user-id
                                  (lesson-status row best (contains? best-by-id id) pct)
                                  :not-started)
                        :has-quiz? (pos? qcount)
                        :read-minutes (read-minutes (:content l))}])))
          published-lessons)))

(defn maybe-complete-lesson!
  [{:keys [progress-repo]} {:keys [user-id lesson published-lessons latest-take]}]
  (let [summary (progress-summary {:progress-repo progress-repo}
                                  {:user-id user-id
                                   :lesson lesson
                                   :published-lessons published-lessons
                                   :latest-take latest-take})]
    (if (>= (:lesson-pct summary) 100.0)
      (let [{:keys [newly-completed? reward-obj]}
            (progress/complete-lesson! progress-repo user-id (:id lesson) (:reward-obj lesson))]
        (assoc summary
               :status :completed
               :newly-completed? newly-completed?
               :reward-obj reward-obj))
      (assoc summary :newly-completed? false :reward-obj 0))))

(defn record-heartbeat!
  [{:keys [progress-repo]} {:keys [user-id lesson published-lessons]}]
  (let [target-seconds (* 60 (read-minutes (:content lesson)))]
    (progress/add-reading-seconds! progress-repo user-id (:id lesson) heartbeat-seconds target-seconds)
    [:ok (maybe-complete-lesson! {:progress-repo progress-repo}
                                 {:user-id user-id
                                  :lesson lesson
                                  :published-lessons published-lessons})
     nil]))

(defn quiz-view-state
  [quiz latest-take]
  (let [questions (vec (:questions quiz))
        total (count questions)]
    (cond
      (nil? latest-take)
      {:mode :question
       :question-index 0
       :total total
       :question (first questions)}

      (:completed-at latest-take)
      (let [question-ids (set (map :id questions))
            correct-count (count (filter #(and (:is-correct? %)
                                               (contains? question-ids (:question-id %)))
                                         (:answers latest-take)))]
        {:mode :summary
         :correct-count correct-count
         :total total
         :take-id (:id latest-take)})

      :else
      (let [answered-ids (set (map :question-id (:answers latest-take)))
            next-idx (first (keep-indexed (fn [idx q]
                                            (when-not (contains? answered-ids (:id q))
                                              idx))
                                          questions))]
        (if (some? next-idx)
          {:mode :question
           :question-index next-idx
           :total total
           :question (nth questions next-idx)
           :take-id (:id latest-take)}
          {:mode :summary
           :correct-count (count (filter :is-correct? (:answers latest-take)))
           :total total
           :take-id (:id latest-take)})))))

(defn check-quiz-answer!
  [{:keys [progress-repo]} {:keys [user-id lesson question-id answer-id]}]
  (let [quiz (enabled-quiz lesson)
        questions (vec (:questions quiz))
        q-idx (first (keep-indexed (fn [idx q] (when (= question-id (:id q)) idx)) questions))
        question (when (some? q-idx) (nth questions q-idx))
        chosen (when question (first (filter #(= answer-id (:id %)) (:answers question))))
        correct-answer (when question (first (filter :correct? (:answers question))))]
    (if-not (and quiz question chosen correct-answer)
      [:error nil {:quiz "Invalid quiz answer"}]
      (let [latest (progress/find-latest-quiz-take progress-repo user-id (:id lesson))
            take (if (or (nil? latest) (:completed-at latest))
                   (progress/start-quiz-take! progress-repo user-id (:id lesson) (:id quiz))
                   latest)
            already-answered (set (map :question-id (:answers take)))
            answered-after (conj already-answered (:id question))
            last-question? (every? answered-after (map :id questions))
            correct? (boolean (:correct? chosen))
            updated-take (progress/record-quiz-answer! progress-repo
                                                       {:take-id (:id take)
                                                        :question-id (:id question)
                                                        :answer-id (:id chosen)
                                                        :is-correct? correct?
                                                        :complete-take? last-question?})
            question-ids (set (map :id questions))
            correct-count (when last-question?
                            (count (filter #(and (:is-correct? %)
                                                 (contains? question-ids (:question-id %)))
                                           (:answers updated-take))))]
        [:ok (cond-> {:mode :checked
                      :question-index q-idx
                      :total (count questions)
                      :question question
                      :chosen-answer-id (:id chosen)
                      :correct-answer-id (:id correct-answer)
                      :correct? correct?
                      :last-question? last-question?
                      :take-id (:id take)}
               last-question? (assoc :correct-count correct-count))
         nil]))))

(defn next-quiz-question
  [{:keys [progress-repo]} {:keys [user-id lesson]}]
  (if-let [quiz (enabled-quiz lesson)]
    [:ok (quiz-view-state quiz (progress/find-latest-quiz-take progress-repo user-id (:id lesson))) nil]
    [:error nil {:quiz "Quiz not available"}]))

(defn retake-quiz!
  [{:keys [progress-repo]} {:keys [user-id lesson]}]
  (if-let [quiz (enabled-quiz lesson)]
    (let [take (progress/start-quiz-take! progress-repo user-id (:id lesson) (:id quiz))
          questions (vec (:questions quiz))]
      [:ok {:mode :question
            :question-index 0
            :total (count questions)
            :question (first questions)
            :take-id (:id take)}
       nil])
    [:error nil {:quiz "Quiz not available"}]))

(ns galt.learn.external.lesson-quiz-routes-test
  (:require [charred.api :as charred]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [galt.core.adapters.sse-helpers :as sse]
            [galt.core.infrastructure.web.helpers :as web-helpers]
            [galt.core.infrastructure.web.routes :as core-routes]
            [galt.learn.adapters.db-learning-progress-repository :as progress-repo]
            [galt.learn.adapters.db-lesson-repository :as db-lesson-repo]
            [galt.learn.adapters.fake-db :as fake-db]
            [galt.learn.domain.curriculum-repository :as curriculum-repo]
            [galt.learn.domain.lesson-repository :as repo]
            [galt.learn.domain.module-repository :as module-repo]
            [galt.learn.domain.topic-suggestion-repository :as topic-suggestion-repo]
            [galt.learn.external.routes :as learn-routes]
            [galt.users.domain.user-repository :as ur]
            [ring.middleware.session.memory :as memory]
            [ring.middleware.session.store :as ss]
            [ring.mock.request :as mock]))

(def ^:private past (java.time.LocalDateTime/parse "2026-01-01T10:00:00"))
(def ^:private user-id #uuid "00000000-0000-0000-0000-000000000010")
(def ^:private admin-id #uuid "00000000-0000-0000-0000-000000000011")

(defn- sample-quiz
  [& [{:keys [disabled] :or {disabled false}}]]
  (let [quiz-id (random-uuid)
        q1-id (random-uuid)
        q2-id (random-uuid)
        a1-id (random-uuid)
        a2-id (random-uuid)
        a3-id (random-uuid)
        a4-id (random-uuid)]
    {:id quiz-id
     :disabled disabled
     :questions [{:id q1-id
                  :prompt "What gives sound money its value?"
                  :position 0
                  :answers [{:id a1-id :body "Scarcity and market demand" :correct? true :position 0}
                            {:id a2-id :body "Government decree" :correct? false :position 1}]}
                 {:id q2-id
                  :prompt "Who sets time preference?"
                  :position 1
                  :answers [{:id a3-id :body "Each acting individual" :correct? true :position 0}
                            {:id a4-id :body "Central banks" :correct? false :position 1}]}]}))

(defn- sample-lesson
  [& [overrides]]
  (merge {:id (random-uuid)
          :slug "sound-money"
          :title "Sound Money"
          :summary "Why scarcity matters."
          :content (str/join " " (repeat 200 "word"))
          :topics ["bitcoin"]
          :reward-obj 50
          :publish-at past
          :created-at past}
         overrides))

(defn- empty-module-repo
  []
  (reify module-repo/ModuleRepository
    (list-modules [_ _] [])
    (module-titles-by-lesson [_ _] {})))

(defn- empty-curriculum-repo
  []
  (reify curriculum-repo/CurriculumRepository
    (list-curricula [_ _] [])))

(defn- empty-suggestion-repo
  []
  (reify topic-suggestion-repo/TopicSuggestionRepository
    (list-topic-suggestions [_] [])))

(defn- app-fixture
  [lessons & [{:keys [db modules curricula asset-url]}]]
  (let [db (or db (fake-db/new-db))
        lesson-repo (db-lesson-repo/new-db-lesson-repository (:db db))
        seeded (mapv #(repo/add-lesson lesson-repo %) lessons)
        store (memory/memory-store)
        deps {:galt-url "http://localhost:8081"
              :asset-url (or asset-url identity)
              :render web-helpers/render-html
              :with-new-layout web-helpers/with-new-layout
              :user-repo (reify ur/UserRepository
                           (find-user-by-id [_ id]
                             (cond
                               (= id user-id) {:id user-id :name "Alice"}
                               (= id admin-id) {:id admin-id :name "Admin" :admin true})))
              :lesson-repo lesson-repo
              :module-repo (if modules
                             (reify module-repo/ModuleRepository
                               (list-modules [_ _] modules)
                               (module-titles-by-lesson [_ _] {}))
                             (empty-module-repo))
              :curriculum-repo (if curricula
                                 (reify curriculum-repo/CurriculumRepository
                                   (list-curricula [_ _] curricula))
                                 (empty-curriculum-repo))
              :topic-suggestion-repo (empty-suggestion-repo)
              :learning-progress-repo (progress-repo/new-db-learning-progress-repository (:db db))}
        handler (core-routes/handler store (learn-routes/router deps)
                                     {:max-upload-bytes 1048576
                                      :galt-url "http://localhost:8081"
                                      :find-user-by-id #(cond
                                                          (= % user-id) {:id user-id :name "Alice"}
                                                          (= % admin-id) {:id admin-id :name "Admin" :admin true})})]
    {:handler handler :store store :db db :deps deps :lessons seeded}))

(defn- get-page
  [{:keys [handler store]} path & [session]]
  (let [req (mock/request :get path)]
    (if session
      (do (ss/write-session store "test-session" session)
          (handler (assoc-in req [:cookies "ring-session"] {:value "test-session"})))
      (handler req))))

(defn- capture-sse
  [_req f]
  (let [events (atom [])]
    (f (fn [type data & [extra]]
         (swap! events conj
                (if (= type :html)
                  [:html (web-helpers/render-html data)]
                  [type data extra]))))
    {:status 200 :body @events}))

(defn- post-sse
  [{:keys [handler store]} path signals session & [{:keys [origin] :or {origin "http://localhost:8081"}}]]
  (let [req (-> (mock/request :post path)
                (mock/header "origin" origin)
                (mock/header "datastar-request" "true")
                (mock/header "content-type" "application/json")
                (assoc :body (java.io.ByteArrayInputStream.
                              (.getBytes (charred/write-json-str (or signals {})) "UTF-8"))))]
    (with-redefs [sse/with-sse capture-sse]
      (if session
        (do (ss/write-session store "test-session" session)
            (handler (assoc-in req [:cookies "ring-session"] {:value "test-session"})))
        (handler req)))))

(defn- patched-html
  [response]
  (->> (:body response)
       (filter #(= :html (first %)))
       (map second)
       (str/join "\n")))

(defn- sent-signals
  [response]
  (->> (:body response)
       (filter #(= :signals (first %)))
       (map second)
       (apply merge)))

(deftest quiz-is-hidden-when-absent-or-disabled
  (let [no-quiz (sample-lesson {:slug "no-quiz" :is-free true})
        disabled-quiz (sample-lesson {:slug "disabled-quiz"
                                      :is-free true
                                      :quiz (sample-quiz {:disabled true})})
        app (app-fixture [no-quiz disabled-quiz])]
    (let [{:keys [status body]} (get-page app "/learn/no-quiz")]
      (is (= 200 status))
      (is (not (str/includes? body "id=\"quiz-card\"")))
      (is (not (str/includes? body "Lesson Quiz"))))
    (let [{:keys [status body]} (get-page app "/learn/disabled-quiz")]
      (is (= 200 status))
      (is (not (str/includes? body "id=\"quiz-card\""))))))

(deftest anonymous-visitor-redirected-to-login-for-non-free-lesson
  (let [locked (sample-lesson {:slug "login-required" :is-free false})
        free (sample-lesson {:slug "free-intro" :is-free true})
        app (app-fixture [locked free])]
    (let [{:keys [status headers]} (get-page app "/learn/login-required")]
      (is (= 303 status))
      (is (= "/login?return_to=%2Flearn%2Flogin-required" (get headers "Location"))))
    (is (= 200 (:status (get-page app "/learn/login-required" {:user-id user-id}))))
    (is (= 200 (:status (get-page app "/learn/free-intro"))))))

(deftest anonymous-visitor-sees-quiz-and-login-modal
  (let [lesson (sample-lesson {:is-free true :quiz (sample-quiz)})
        app (app-fixture [lesson])
        {:keys [status body]} (get-page app "/learn/sound-money")]
    (is (= 200 status))
    (is (str/includes? body "id=\"quiz-card\""))
    (is (str/includes? body "Lesson Quiz"))
    (is (str/includes? body "Question 1 of 2"))
    (is (str/includes? body "What gives sound money its value?"))
    (is (str/includes? body "Scarcity and market demand"))
    (is (str/includes? body "Government decree"))
    (is (not (str/includes? body "Who sets time preference?")))
    (is (str/includes? body "Check answer"))
    (is (str/includes? body "$quizLoginOpen = true"))
    (is (str/includes? body "id=\"quiz-login-dialog\""))
    (is (str/includes? body "/login?return_to=%2Flearn%2Fsound-money"))))

(deftest logged-in-user-sees-quiz-with-check-answer-action
  (let [lesson (sample-lesson {:quiz (sample-quiz)})
        app (app-fixture [lesson])
        {:keys [status body]} (get-page app "/learn/sound-money" {:user-id user-id})]
    (is (= 200 status))
    (is (str/includes? body "id=\"quiz-card\""))
    (is (str/includes? body "Question 1 of 2"))
    (is (str/includes? body "What gives sound money its value?"))
    (is (str/includes? body "@post(&apos;/learn/sound-money/quiz/check&apos;)"))
    (is (str/includes? body "data-attr:disabled=\"$quizAnswer === &apos;&apos;\""))
    (is (not (str/includes? body "id=\"quiz-login-dialog\"")))))

(deftest logged-in-user-completes-quiz-with-feedback-resume-summary-and-retake
  (let [app (app-fixture [(sample-lesson {:quiz (sample-quiz)})])
        [q1 q2] (get-in (first (:lessons app)) [:quiz :questions])
        [a1 a2] (:answers q1)
        [a3 _a4] (:answers q2)
        session {:user-id user-id}
        r1 (post-sse app "/learn/sound-money/quiz/check"
                     {:quizQuestionId (str (:id q1)) :quizAnswer (str (:id a2))}
                     session)
        html1 (patched-html r1)]
    (is (= 200 (:status r1)))
    (is (str/includes? html1 "quiz-wrong-row"))
    (is (str/includes? html1 "quiz-correct-icon"))
    (is (str/includes? html1 "disabled=\"disabled\""))
    (is (str/includes? html1 "Next question"))
    (is (str/includes? html1 "@post(&apos;/learn/sound-money/quiz/next&apos;)"))
    (let [{:keys [body]} (get-page app "/learn/sound-money" session)]
      (is (str/includes? body "Question 2 of 2"))
      (is (str/includes? body "Who sets time preference?")))
    (let [{:keys [body]} (get-page app "/learn" session)]
      (is (str/includes? body "In Progress"))
      (is (str/includes? body "Resume Lesson")))
    (let [r-next (post-sse app "/learn/sound-money/quiz/next" {} session)
          html-next (patched-html r-next)]
      (is (= 200 (:status r-next)))
      (is (str/includes? html-next "Question 2 of 2"))
      (is (str/includes? html-next "Who sets time preference?"))
      (is (= "" (:quizAnswer (sent-signals r-next)))))
    (let [r2 (post-sse app "/learn/sound-money/quiz/check"
                       {:quizQuestionId (str (:id q2)) :quizAnswer (str (:id a3))}
                       session)
          html2 (patched-html r2)]
      (is (= 200 (:status r2)))
      (is (str/includes? html2 "quiz-correct-icon"))
      (is (not (str/includes? html2 "quiz-wrong-row")))
      (is (str/includes? html2 "Score: 1 / 2 correct"))
      (is (str/includes? html2 "Take the quiz again"))
      (is (str/includes? html2 "@post(&apos;/learn/sound-money/quiz/retake&apos;)")))
    (let [{:keys [body]} (get-page app "/learn/sound-money" session)]
      (is (str/includes? body "1 / 2"))
      (is (str/includes? body "Take the quiz again")))
    (let [r-retake (post-sse app "/learn/sound-money/quiz/retake" {} session)
          html-retake (patched-html r-retake)]
      (is (= 200 (:status r-retake)))
      (is (str/includes? html-retake "Question 1 of 2"))
      (is (str/includes? html-retake "What gives sound money its value?"))
      (is (= 2 (count (:learn_quiz_takes @(:state (:db app)))))))
    (let [r3 (post-sse app "/learn/sound-money/quiz/check"
                       {:quizQuestionId (str (:id q1)) :quizAnswer (str (:id a1))}
                       session)
          html3 (patched-html r3)]
      (is (str/includes? html3 "quiz-correct-icon"))
      (is (not (str/includes? html3 "quiz-wrong-row"))))))

(deftest anonymous-or-foreign-origin-quiz-posts-are-rejected
  (let [quiz (sample-quiz)
        q1 (first (:questions quiz))
        a1 (first (:answers q1))
        lesson (sample-lesson {:quiz quiz})
        app (app-fixture [lesson])
        anon (post-sse app "/learn/sound-money/quiz/check"
                       {:quizQuestionId (str (:id q1)) :quizAnswer (str (:id a1))}
                       nil)
        foreign (post-sse app "/learn/sound-money/quiz/check"
                          {:quizQuestionId (str (:id q1)) :quizAnswer (str (:id a1))}
                          {:user-id user-id}
                          {:origin "https://evil.example"})]
    (is (some #(= :to-url (first %)) (:body anon)))
    (is (= 403 (:status foreign)))
    (is (empty? (:learn_quiz_takes @(:state (:db app)))))))

(defn- sse-notifications
  [resp]
  (map second (filter #(= :notification (first %)) (:body resp))))

(deftest reading-heartbeat-and-quiz-drive-80-20-progress-status-latch-and-obj-toast
  (let [sound (sample-lesson {:title "Sound Money"
                              :slug "sound-money"
                              :reward-obj 50
                              :quiz (sample-quiz)})
        no-quiz (sample-lesson {:id (parse-uuid "00000000-0000-0000-0000-000000000102")
                                :title "No Quiz Lesson"
                                :slug "no-quiz"
                                :reward-obj 25
                                :quiz nil})
        app (app-fixture [sound no-quiz])
        [q1 q2] (get-in (first (:lessons app)) [:quiz :questions])
        q1-ok (:id (first (filter :correct? (:answers q1))))
        q1-bad (:id (first (remove :correct? (:answers q1))))
        q2-ok (:id (first (filter :correct? (:answers q2))))
        q2-bad (:id (first (remove :correct? (:answers q2))))
        sess {:user-id user-id}]
    (testing "initial state has Not Started, 0% COMPLETED, and 15s visible-tab heartbeat"
      (let [{:keys [body]} (get-page app "/learn/sound-money" sess)]
        (is (str/includes? body "Not Started"))
        (is (str/includes? body "0% COMPLETED"))
        (is (str/includes? body "data-on-interval__duration.15s"))
        (is (str/includes? body "/learn/sound-money/progress/heartbeat"))))

    (testing "heartbeats advance reading progress (80% weight with quiz) and site-wide bar"
      (post-sse app "/learn/sound-money/progress/heartbeat" {} sess)
      (let [resp (post-sse app "/learn/sound-money/progress/heartbeat" {} sess)
            html (patched-html resp)]
        (is (str/includes? html "In Progress"))
        (is (str/includes? html "20% COMPLETED")))
      (post-sse app "/learn/sound-money/progress/heartbeat" {} sess)
      (let [resp (post-sse app "/learn/sound-money/progress/heartbeat" {} sess)
            html (patched-html resp)]
        (is (str/includes? html "In Progress"))
        (is (str/includes? html "40% COMPLETED"))
        (is (true? (:readingDone (sent-signals resp))))
        (is (empty? (sse-notifications resp)))
        (is (empty? (:learn_lesson_obj_rewards @(:state (:db app)))))))

    (testing "partial quiz score does not reach 100%, full retake latches completion and awards OBJ once"
      (post-sse app "/learn/sound-money/quiz/check"
                {:quizQuestionId (str (:id q1)) :quizAnswer (str q1-ok)} sess)
      (post-sse app "/learn/sound-money/quiz/next" {} sess)
      (let [resp (post-sse app "/learn/sound-money/quiz/check"
                           {:quizQuestionId (str (:id q2)) :quizAnswer (str q2-bad)} sess)]
        (is (str/includes? (patched-html resp) "45% COMPLETED"))
        (is (empty? (sse-notifications resp))))
      (post-sse app "/learn/sound-money/quiz/retake" {} sess)
      (post-sse app "/learn/sound-money/quiz/check"
                {:quizQuestionId (str (:id q1)) :quizAnswer (str q1-ok)} sess)
      (post-sse app "/learn/sound-money/quiz/next" {} sess)
      (let [resp (post-sse app "/learn/sound-money/quiz/check"
                           {:quizQuestionId (str (:id q2)) :quizAnswer (str q2-ok)} sess)
            html (patched-html resp)
            toasts (sse-notifications resp)]
        (is (str/includes? html "Completed"))
        (is (str/includes? html "50% COMPLETED"))
        (is (= 1 (count toasts)))
        (is (string? (first toasts)))
        (is (str/includes? (first toasts) "+50 OBJ"))
        (is (= 1 (count (:learn_lesson_obj_rewards @(:state (:db app))))))))

    (testing "worse retake keeps completion latched and does not re-award OBJ"
      (post-sse app "/learn/sound-money/quiz/retake" {} sess)
      (post-sse app "/learn/sound-money/quiz/check"
                {:quizQuestionId (str (:id q1)) :quizAnswer (str q1-bad)} sess)
      (post-sse app "/learn/sound-money/quiz/next" {} sess)
      (let [resp (post-sse app "/learn/sound-money/quiz/check"
                           {:quizQuestionId (str (:id q2)) :quizAnswer (str q2-bad)} sess)]
        (is (str/includes? (patched-html resp) "Completed"))
        (is (str/includes? (patched-html resp) "50% COMPLETED"))
        (is (empty? (sse-notifications resp)))
        (is (= 1 (count (:learn_lesson_obj_rewards @(:state (:db app))))))))

    (testing "lesson without quiz reaches 100% on reading time alone and awards OBJ once"
      (dotimes [_ 3]
        (post-sse app "/learn/no-quiz/progress/heartbeat" {} sess))
      (let [resp (post-sse app "/learn/no-quiz/progress/heartbeat" {} sess)
            html (patched-html resp)
            toasts (sse-notifications resp)]
        (is (str/includes? html "Completed"))
        (is (str/includes? html "100% COMPLETED"))
        (is (= 1 (count toasts)))
        (is (string? (first toasts)))
        (is (str/includes? (first toasts) "+25 OBJ"))
        (is (= 2 (count (:learn_lesson_obj_rewards @(:state (:db app)))))))
      (let [resp (post-sse app "/learn/no-quiz/progress/heartbeat" {} sess)]
        (is (empty? (sse-notifications resp)))
        (is (= 2 (count (:learn_lesson_obj_rewards @(:state (:db app))))))))))

(deftest admin-preview-renders-interactive-quiz-without-recording-progress
  (let [draft-with-quiz (sample-lesson {:slug "draft-quiz"
                                        :publish-at nil
                                        :quiz (sample-quiz)})
        draft-disabled (sample-lesson {:slug "draft-disabled"
                                       :publish-at nil
                                       :quiz (sample-quiz {:disabled true})})
        app (app-fixture [draft-with-quiz draft-disabled])
        [seeded-quiz seeded-disabled] (:lessons app)
        admin-sess {:user-id admin-id :admin true}
        {:keys [status body]} (get-page app (str "/learn/admin/lesson/" (:id seeded-quiz) "/preview") admin-sess)
        disabled-resp (get-page app (str "/learn/admin/lesson/" (:id seeded-disabled) "/preview") admin-sess)]
    (is (= 200 status))
    (is (str/includes? body "id=\"quiz-card\""))
    (is (str/includes? body "Lesson Quiz"))
    (is (str/includes? body "Question 1 of 2"))
    (is (str/includes? body "Check answer"))
    (is (str/includes? body "Next question"))
    (is (str/includes? body "Take the quiz again"))
    (is (not (str/includes? body "/progress/heartbeat")))
    (is (not (str/includes? body "/quiz/check")))
    (is (empty? (:learn_quiz_takes @(:state (:db app)))))
    (is (empty? (:learn_lesson_progress @(:state (:db app)))))
    (is (= 200 (:status disabled-resp)))
    (is (not (str/includes? (:body disabled-resp) "id=\"quiz-card\"")))))

(deftest unified-media-block-and-default-thumbnail
  (let [no-media (sample-lesson {:slug "no-media" :is-free true :thumbnail-key nil :video-url nil})
        with-video (sample-lesson {:slug "with-video"
                                   :is-free true
                                   :thumbnail-key "public/thumb.png"
                                   :video-url "https://stream.example.com/watch/12345"})
        app (app-fixture [no-media with-video])
        [_ seeded-video] (:lessons app)
        no-media-resp (get-page app "/learn/no-media" {})
        video-resp (get-page app "/learn/with-video" {})
        preview-resp (get-page app (str "/learn/admin/lesson/" (:id seeded-video) "/preview")
                               {:user-id admin-id :admin true})]
    (testing "lesson without thumbnail or video shows default thumbnail only"
      (is (= 200 (:status no-media-resp)))
      (is (str/includes? (:body no-media-resp) "/assets/images/default-lesson-thumbnail.png"))
      (is (not (str/includes? (:body no-media-resp) "id=\"lesson-video-player\""))))

    (testing "lesson with thumbnail and external video URL renders one unified player"
      (doseq [body [(:body video-resp) (:body preview-resp)]]
        (is (= 1 (count (re-seq #"id=\"lesson-media\"" body))))
        (is (str/includes? body "Play lesson video"))
        (is (str/includes? body "id=\"lesson-video-player\""))
        (is (str/includes? body "poster=\"public/thumb.png\""))
        (is (str/includes? body "src=\"https://stream.example.com/watch/12345\""))
        (is (not (str/includes? body "Watch the video")))))))

(deftest lesson-page-and-admin-preview-resolve-imported-markdown-images
  (let [content (str "![Mapped](assets/pic.png)\n\n"
                     "![Remote](https://example.com/remote.png)\n\n"
                     "[Doc](assets/pic.png)")
        lesson (sample-lesson {:slug "images"
                              :title "Images"
                              :is-free true
                              :content content
                              :markdown-images {"assets/pic.png" "public/pic.png"}})
        app (app-fixture [lesson] {:asset-url #(str "https://cdn.test/" %)})
        public (get-page app "/learn/images")
        preview (get-page app (str "/learn/admin/lesson/" (:id lesson) "/preview")
                          {:user-id admin-id :admin true})]
    (doseq [[label response] [["public" public] ["preview" preview]]]
      (let [body (:body response)]
        (is (= 200 (:status response)) label)
        (is (str/includes? body "src=\"https://cdn.test/public/pic.png\"") label)
        (is (not (str/includes? body "src=\"assets/pic.png\"")) label)
        (is (str/includes? body "src=\"https://example.com/remote.png\"") label)
        (is (str/includes? body "href=\"assets/pic.png\"") label)
        (is (not (str/includes? body "href=\"https://cdn.test/public/pic.png\"")) label))))
  (testing "a Lesson without the map renders relative images as before"
    (let [lesson (sample-lesson {:slug "plain-images"
                                :is-free true
                                :content "![Plain](assets/pic.png)"})
          app (app-fixture [lesson] {:asset-url #(str "https://cdn.test/" %)})
          public (get-page app "/learn/plain-images")
          preview (get-page app (str "/learn/admin/lesson/" (:id lesson) "/preview")
                            {:user-id admin-id :admin true})]
      (doseq [response [public preview]]
        (is (= 200 (:status response)))
        (is (str/includes? (:body response) "src=\"assets/pic.png\""))))))

(deftest learn-catalog-cards-show-gap-duration-indicators-progress-and-access
  (let [free-lesson (sample-lesson {:slug "free-intro"
                                    :title "Free Intro"
                                    :is-free true
                                    :content (str/join " " (repeat 500 "word"))
                                    :video-url "https://cdn.example.com/intro.mp4"
                                    :quiz (sample-quiz)})
        started-lesson (sample-lesson {:slug "started-lesson"
                                       :title "Started Lesson"
                                       :is-free false
                                       :content (str/join " " (repeat 400 "word"))})
        done-lesson (sample-lesson {:slug "done-lesson"
                                    :title "Done Lesson"
                                    :is-free false
                                    :content (str/join " " (repeat 100 "word"))})
        mod-id (java.util.UUID/randomUUID)
        cur-id (java.util.UUID/randomUUID)
        modules [{:id mod-id :title "Foundations" :summary "Core ideas."
                  :thumbnail-key "images/mod.png" :topics ["economics"]
                  :lesson-ids [] :publish-at past :created-at past}]
        curricula [{:id cur-id :title "Austrian Path" :summary "Full path."
                    :thumbnail-key "images/cur.png" :topics ["economics"]
                    :module-ids [mod-id] :publish-at past :created-at past}]
        app (app-fixture [free-lesson started-lesson done-lesson]
                         {:modules modules :curricula curricula})
        sess {:user-id user-id}]
    (testing "anonymous visitor sees gap-6, duration, Video/Quiz indicators, Free vs Locked, and login modal"
      (let [{:keys [status body]} (get-page app "/learn" {})]
        (is (= 200 status))
        (is (str/includes? body "gap-6"))
        (is (str/includes? body "~3 min"))
        (is (str/includes? body "Video"))
        (is (str/includes? body "Quiz"))
        (is (str/includes? body "Free"))
        (is (str/includes? body "Start Lesson"))
        (is (str/includes? body "Locked"))
        (is (str/includes? body "Log in to unlock"))
        (is (str/includes? body "id=\"learn-login-dialog\""))))

    (testing "logged-in user sees New, In Progress/Resume Lesson, and Completed/Review Lesson"
      (post-sse app "/learn/started-lesson/progress/heartbeat" {} sess)
      (dotimes [_ 4]
        (post-sse app "/learn/done-lesson/progress/heartbeat" {} sess))
      (let [{:keys [status body]} (get-page app "/learn" sess)]
        (is (= 200 status))
        (is (str/includes? body "New"))
        (is (str/includes? body "Start Lesson"))
        (is (str/includes? body "In Progress"))
        (is (str/includes? body "Resume Lesson"))
        (is (str/includes? body "Completed"))
        (is (str/includes? body "Review Lesson"))
        (is (not (str/includes? body "Log in to unlock")))))

    (testing "curricula view uses 3-column gap-6 grid and renders thumbnail, summary, and module list"
      (let [{:keys [status body]} (get-page app "/learn?view=curricula" {})]
        (is (= 200 status))
        (is (str/includes? body "lg:grid-cols-3 gap-6"))
        (is (str/includes? body "images/cur.png"))
        (is (str/includes? body "Full path."))
        (is (str/includes? body "Foundations"))))))

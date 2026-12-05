(ns galt.learn.external.routes-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [galt.core.infrastructure.web.helpers :as web-helpers]
            [galt.core.infrastructure.web.routes :as core-routes]
            [galt.learn.adapters.curriculum :as curriculum]
            [galt.learn.adapters.handlers :as handlers]
            [galt.learn.domain.lesson-repository :as repo]
            [galt.learn.domain.curriculum-repository :as curriculum-repo]
            [galt.learn.domain.module-repository :as module-repo]
            [galt.learn.domain.topic-repository :as topic-repo]
            [galt.learn.domain.topics :as topics]
            [galt.learn.external.routes :as learn-routes]
            [galt.members.domain.member-repository :as mr]
            [galt.members.domain.user-repository :as ur]
            [reitit.ring :as rr]
            [ring.middleware.session.memory :as memory]
            [ring.middleware.session.store :as ss]
            [ring.mock.request :as mock]
            [charred.api :as charred]))

(def ^:private unlocked-lesson-hrefs
  ["/learn/sound-architecture/sound-money"
   "/learn/sound-architecture/proof-of-work"
   "/learn/sound-architecture/supply-inelasticity"
   "/learn/praxeology/value-theory"
   "/learn/praxeology/economic-calculation"
   "/learn/legal-theory/self-ownership"])

(def ^:private locked-lesson-hrefs
  ["/learn/praxeology/capital-structure"
   "/learn/legal-theory/nap"
   "/learn/legal-theory/polycentric-law"])

(defn- page
  ([path]
   (page path nil))
  ([path user]
   (page path user (when user {:user-id 1})))
  ([path user session]
   (let [deps {:user-repo (reify ur/UserRepository (find-user-by-id [_ _] user))
               :member-repo (reify mr/MemberRepository (find-member-by-user-id [_ _] nil))
               :asset-url identity
               :render web-helpers/render-html
               :with-new-layout web-helpers/with-new-layout
               :curriculum curriculum/load-curriculum}
         request (cond-> (mock/request :get path)
                   session (assoc :session session))]
     ((rr/ring-handler (learn-routes/router deps)) request))))

(deftest learn-page-links-every-unlocked-lesson
  (let [{:keys [status body]} (page "/learn")]
    (is (= 200 status))
    (is (str/starts-with? body "<html class=\"dark\" lang=\"en\">"))
    (is (str/includes? body "href=\"/members/login\""))
    (doseq [href unlocked-lesson-hrefs]
      (is (str/includes? body (str "href=\"" href "\""))))))

(deftest learn-page-lists-module-titles
  (let [body (:body (page "/learn"))]
    (doseq [title ["Bitcoin Basics &amp; Absolute Scarcity"
                   "Intermediate Austrian Economics"
                   "Natural Rights &amp; Non-Aggression"]]
      (is (str/includes? body title)))))

(deftest learn-page-shows-hero-and-active-session
  (let [body (:body (page "/learn"))]
    (doseq [text ["Resume Lesson" "Sovereign Scholar" "Bitcoin Basics (3)" "Completed (3)" "Section 4 of 5"]]
      (is (str/includes? body text)))))

(deftest locked-lessons-are-not-links
  (let [body (:body (page "/learn"))]
    (doseq [href locked-lesson-hrefs]
      (is (not (str/includes? body (str "href=\"" href "\"")))))
    (is (str/includes? body "Time Preference &amp; Capital Structure"))))

(deftest module-progress-is-derived-from-lessons
  (let [body (:body (page "/learn"))]
    (doseq [text ["3 / 3" "1 / 3" "1 / 3" "PASSED (100%)" "IN PROGRESS"]]
      (is (str/includes? body text)))))

(deftest member-sees-name-and-profile-link
  (let [{:keys [status body]} (page "/learn" {:name "Alice"})]
    (is (= 200 status))
    (is (str/includes? body "Alice"))
    (is (str/includes? body "href=\"/members/profile/me\""))))

(deftest learn-page-has-mobile-and-desktop-markup
  (let [body (:body (page "/learn"))]
    (is (str/includes? body "<div class=\"md:hidden space-y-4\">"))
    (is (str/includes? body "<div class=\"hidden md:block space-y-4\">"))
    (is (str/includes? body "Curriculum Ledger"))))

(deftest lesson-page-renders-the-article
  (let [{:keys [status body]} (page "/learn/praxeology/value-theory")]
    (is (= 200 status))
    (is (str/includes? body "The Subjective Theory of Value &amp; Marginal Utility"))
    (is (str/includes? body "href=\"/learn/praxeology/economic-calculation\""))
    (is (str/includes? body "href=\"/learn\""))))

(deftest lesson-without-article-says-so
  (let [{:keys [status body]} (page "/learn/sound-architecture/sound-money")]
    (is (= 200 status))
    (is (str/includes? body "Lesson text coming soon."))))

(deftest unknown-lesson-is-not-found
  (doseq [path ["/learn/nope/nope" "/learn/praxeology/sound-money"]]
    (let [{:keys [status body]} (page path)]
      (is (= 404 status))
      (is (str/includes? body "Lesson not found"))
      (is (str/includes? body "href=\"/learn\""))))
  (let [{:keys [status body]} (handlers/show-lesson {:render str
                                                    :layout identity
                                                    :curriculum curriculum/load-curriculum}
                                                   {})]
    (is (= 404 status))
    (is (str/includes? body "Lesson not found"))))

(defn- lesson-repo
  [rows]
  (reify repo/LessonRepository
    (add-lesson [_ lesson] (swap! rows conj lesson) lesson)
    (find-lesson-by-id [_ id] (first (filter #(= id (:id %)) @rows)))
    (find-lesson-by-slug [_ slug] (first (filter #(= slug (:slug %)) @rows)))
    (find-lesson-title-by-slug [_ slug] (some-> (first (filter #(= slug (:slug %)) @rows)) :title))
    (update-lesson [_ id attrs]
      (let [updated (merge (first (filter #(= id (:id %)) @rows)) attrs)]
        (swap! rows (fn [rs] (map #(if (= id (:id %)) updated %) rs)))
        updated))
    (delete-lesson [_ id] (swap! rows (fn [rs] (remove #(= id (:id %)) rs))) nil)
    (list-lessons [_ {:keys [limit offset] :or {limit 5 offset 0}}]
      (->> @rows
           (sort-by :created-at (fn [a b] (compare b a)))
           (drop offset)
           (take limit)))
    (count-lessons [_] (count @rows))))

(defn- fake-module-repo
  [modules]
  (reify module-repo/ModuleRepository
    (add-module [_ module lesson-ids]
      (let [saved (assoc module :lesson-ids lesson-ids :lessons [])]
        (swap! modules conj saved)
        saved))
    (find-module-by-id [_ id] (first (filter #(= id (:id %)) @modules)))
    (update-module [_ id attrs lesson-ids]
      (let [updated (merge (first (filter #(= id (:id %)) @modules)) attrs {:lesson-ids lesson-ids})]
        (swap! modules (fn [ms] (map #(if (= id (:id %)) updated %) ms)))
        updated))
    (delete-module [_ id] (swap! modules (fn [ms] (remove #(= id (:id %)) ms))) nil)
    (list-modules [_ _] @modules)
    (count-modules [_] (count @modules))
    (module-titles-by-lesson [_ lesson-ids]
      (into {}
            (for [module @modules
                  lesson (:lessons module)
                  :when (contains? (set lesson-ids) (:id lesson))]
              [(:id lesson) [(:title module)]])))))

(defn- fake-curriculum-repo
  [curricula]
  (reify curriculum-repo/CurriculumRepository
    (add-curriculum [_ curriculum module-ids]
      (let [saved (assoc curriculum :module-ids module-ids :modules [])]
        (swap! curricula conj saved)
        saved))
    (find-curriculum-by-id [_ id] (first (filter #(= id (:id %)) @curricula)))
    (update-curriculum [_ id attrs module-ids]
      (let [updated (merge (first (filter #(= id (:id %)) @curricula)) attrs {:module-ids module-ids})]
        (swap! curricula (fn [cs] (map #(if (= id (:id %)) updated %) cs)))
        updated))
    (delete-curriculum [_ id] (swap! curricula (fn [cs] (remove #(= id (:id %)) cs))) nil)
    (list-curricula [_ {:keys [limit offset] :or {limit 5 offset 0}}]
      (->> @curricula
           (sort-by :created-at (fn [a b] (compare b a)))
           (drop offset)
           (take limit)))
    (count-curricula [_] (count @curricula))))

(def ^:private topic-names
  ["austrian econ" "bitcoin" "economics" "money" "praxeology" "scarcity"
   "sound money" "subjectivism" "time preference" "value theory" "zebra economics"
   "topic 01" "topic 02" "topic 03" "topic 04" "topic 05"
   "topic 06" "topic 07" "topic 08" "topic 09" "topic 10"])

(defn- fake-topic-repo
  [names]
  (reify topic-repo/TopicRepository
    (search-topics [_ text chosen]
      (let [text (-> text str str/trim str/lower-case)
            chosen (set (map #(-> % str str/trim str/lower-case) chosen))]
        (if (str/blank? text)
          []
          (->> names
               (remove chosen)
               (filter #(str/includes? % text))
               sort
               (take 8)
               vec))))))

(defn- asset-key
  [value]
  (if (str/starts-with? value "http://localhost:8081/files/")
    (subs value (count "http://localhost:8081/files/"))
    value))

(defn- app-handler
  ([rows] (app-handler rows (atom []) (atom [])))
  ([rows modules curricula]
  (let [store (memory/memory-store)
        deps {:user-repo (reify ur/UserRepository (find-user-by-id [_ _] nil))
              :member-repo (reify mr/MemberRepository (find-member-by-user-id [_ _] nil))
              :asset-url identity
              :render web-helpers/render-html
              :with-new-layout web-helpers/with-new-layout
              :curriculum curriculum/load-curriculum
              :lesson-repo (lesson-repo rows)
              :module-repo (fake-module-repo modules)
              :curriculum-repo (fake-curriculum-repo curricula)
              :topic-repo (fake-topic-repo topic-names)
              :asset-key asset-key
              :gen-uuid random-uuid
              :galt-url "http://localhost:8081"}]
    {:handler (core-routes/handler store
                                   (learn-routes/router deps)
                                   {:max-upload-bytes 1048576})
     :store store})))

(defn- full-page*
  [path session {:keys [lessons modules curricula]} request]
  (let [{:keys [handler store]} (app-handler lessons modules curricula)]
    (ss/write-session store "test-session" session)
    (handler (assoc-in request [:cookies "ring-session"] {:value "test-session"}))))

(defn- full-page
  ([path session] (full-page path session (atom []) (mock/request :get path)))
  ([path session rows] (full-page path session rows (mock/request :get path)))
  ([path session rows request]
   (let [{:keys [handler store]} (app-handler rows)]
     (if session
       (do
         (ss/write-session store "test-session" session)
         (handler (assoc-in request [:cookies "ring-session"] {:value "test-session"})))
       (handler request)))))

(deftest admin-studio-is-admin-only
  (doseq [session [nil {:user-id 1}]]
    (let [{:keys [status headers]} (full-page "/learn/admin" session)]
      (is (= 302 status))
      (is (str/starts-with? (get headers "Location") "/members/login"))))
  (let [{:keys [status body]} (full-page "/learn/admin" {:user-id 1 :admin true})]
    (is (= 200 status))
    (is (str/includes? body "Learn Studio"))
    (doseq [id ["lessons-inventory" "module-architecture" "curriculums-section"]]
      (is (str/includes? body (str "id=\"" id "\""))))))

(defn- lesson-params
  ([] (lesson-params {}))
  ([overrides]
   (merge {:title "The Subjective Theory of Value" :slug "" :summary "Summary"
           :topics "Austrian Econ, Praxeology" :content "# Body" :reward-obj "5"}
          overrides)))

(deftest create-lesson-redirects-and-persists
  (let [rows (atom [])
        {:keys [status headers]} (full-page "/learn/admin/lesson" {:user-id 1 :admin true} rows
                                            (mock/request :post "/learn/admin/lesson" (lesson-params)))]
    (is (= 303 status))
    (is (str/starts-with? (get headers "Location") "/learn/admin/lesson/"))
    (let [saved (first @rows)]
      (is (= "the-subjective-theory-of" (:slug saved)))
      (is (= ["austrian econ" "praxeology"] (:topics saved)))
      (is (= 5 (:reward-obj saved))))))

(deftest edit-lesson-renders-saved-values
  (let [rows (atom [])
        _ (full-page "/learn/admin/lesson" {:user-id 1 :admin true} rows
                     (mock/request :post "/learn/admin/lesson" (lesson-params)))
        id (:id (first @rows))
        {:keys [status body]} (full-page (str "/learn/admin/lesson/" id "/edit")
                                         {:user-id 1 :admin true} rows)]
    (is (= 200 status))
    (is (str/includes? body "Edit Lesson: The Subjective Theory of Value"))
    (is (str/includes? body "the-subjective-theory-of"))))

(deftest update-lesson-persists
  (let [rows (atom [])
        _ (full-page "/learn/admin/lesson" {:user-id 1 :admin true} rows
                     (mock/request :post "/learn/admin/lesson" (lesson-params)))
        id (:id (first @rows))
        {:keys [status headers]} (full-page (str "/learn/admin/lesson/" id) {:user-id 1 :admin true} rows
                                            (mock/request :post (str "/learn/admin/lesson/" id)
                                                          (lesson-params {:title "New Title"
                                                                          :slug "new-title"
                                                                          :_method "PUT"})))]
    (is (= 303 status))
    (is (= (str "/learn/admin/lesson/" id "/edit?saved=1") (get headers "Location")))
    (is (= "New Title" (:title (first @rows))))
    (is (= "new-title" (:slug (first @rows))))))

(deftest invalid-lesson-rerenders-with-errors
  (doseq [[params message]
          [[(lesson-params {:title ""}) "Title must be 1 to 120 characters."]
           [(lesson-params {:slug "Bad Slug"}) "Slug must be lowercase"]
           [(lesson-params {:topics (str/join ", " (map #(str "topic" %) (range (inc topics/max-topics))))})
            "at most 12 topics"]
           [(lesson-params {:reward-obj "-1"}) "whole number of OBJ"]]]
    (let [{:keys [status body]} (full-page "/learn/admin/lesson" {:user-id 1 :admin true} (atom [])
                                          (mock/request :post "/learn/admin/lesson" params))]
      (is (= 422 status))
      (is (str/includes? body message)))))

(deftest slug-conflict-is-rejected
  (let [rows (atom [])
        _ (full-page "/learn/admin/lesson" {:user-id 1 :admin true} rows
                     (mock/request :post "/learn/admin/lesson" (lesson-params)))
        {:keys [status body]} (full-page "/learn/admin/lesson" {:user-id 1 :admin true} rows
                                         (mock/request :post "/learn/admin/lesson"
                                                       (lesson-params {:title "Another"
                                                                       :slug "the-subjective-theory-of"})))]
    (is (= 422 status))
    (is (str/includes? body "already used by The Subjective Theory of Value"))))

(deftest foreign-origin-writes-are-forbidden
  (let [request (-> (mock/request :post "/learn/admin/lesson" (lesson-params))
                    (mock/header "origin" "https://evil.example"))
        {:keys [status]} (full-page "/learn/admin/lesson" {:user-id 1 :admin true} (atom []) request)]
    (is (= 403 status))))

(defn- stored-lesson
  [i]
  {:id (random-uuid)
   :title (str "Lesson " i)
   :slug (str "lesson-" i)
   :topics ["Austrian Econ"]
   :publish-at (java.time.LocalDateTime/of 2026 1 1 0 i)
   :reward-obj 2
   :created-at (java.time.LocalDateTime/of 2026 1 1 0 i)})

(deftest lessons-table-shows-five-per-page
  (let [rows (mapv stored-lesson (range 1 7))
        admin {:user-id 1 :admin true}
        {:keys [status body]} (full-page "/learn/admin" admin (atom rows))
        page-two (full-page "/learn/admin?page=2" admin (atom rows))]
    (is (= 200 status))
    (is (str/includes? body "Page 1 of 2"))
    (is (str/includes? body "Lesson 6"))
    (is (str/includes? body "Lesson 2"))
    (is (not (str/includes? body "Lesson 1<")))
    (is (str/includes? (:body page-two) "Page 2 of 2"))
    (is (str/includes? (:body page-two) "Lesson 1"))))

(deftest invalid-page-falls-back
  (let [rows (mapv stored-lesson (range 1 7))
        admin {:user-id 1 :admin true}]
    (is (str/includes? (:body (full-page "/learn/admin?page=99" admin (atom rows))) "Page 2 of 2"))
    (is (str/includes? (:body (full-page "/learn/admin?page=nope" admin (atom rows))) "Page 1 of 2"))))

(deftest empty-lessons-state
  (let [{:keys [body]} (full-page "/learn/admin" {:user-id 1 :admin true} (atom []))]
    (is (str/includes? body "No Lessons yet"))
    (is (str/includes? body "/learn/admin/lesson/new"))))

(deftest draft-lessons-show-a-badge
  (let [row (assoc (stored-lesson 1) :publish-at nil)
        {:keys [body]} (full-page "/learn/admin" {:user-id 1 :admin true} (atom [row]))]
    (is (str/includes? body "Draft"))))

(defn- signal-request
  [path signals]
  (mock/request :get path {:datastar (charred/write-json-str signals)}))

(deftest slug-check-suggests-and-flags-taken-slugs
  (let [rows (atom [(stored-lesson 1)])
        {:keys [status headers body]} (full-page "/learn/admin/lesson/slug-check"
                                                 {:user-id 1 :admin true} rows
                                                 (signal-request "/learn/admin/lesson/slug-check"
                                                                 {:title "Lesson 2"}))
        json (charred/read-json body)]
    (is (= 200 status))
    (is (= "application/json" (get headers "Content-Type")))
    (is (= "lesson-2" (get json "slug")))
    (is (= "" (get json "slugStatus")))
    (let [json (-> (full-page "/learn/admin/lesson/slug-check" {:user-id 1 :admin true} rows
                              (signal-request "/learn/admin/lesson/slug-check" {:title "Lesson 1"}))
                   :body
                   charred/read-json)]
      (is (= "Already used by Lesson 1." (get json "slugStatus"))))))

(defn- topic-search
  [signals]
  (full-page "/learn/admin/topics/search" {:user-id 1 :admin true}
             (atom [])
             (signal-request "/learn/admin/topics/search" signals)))

(deftest topic-search-matches-ignore-case-exclude-chosen-and-sort
  (let [{:keys [status headers body]} (topic-search {:topicInput "MONEY"
                                                     :topics ["MONEY"]})
        json (charred/read-json body)]
    (is (= 200 status))
    (is (= "application/json" (get headers "Content-Type")))
    (is (= {"matches" ["sound money"]} json))
    (is (not (contains? json "highlight"))))
  (let [json (-> (topic-search {:topicInput "EcOn" :topics []})
                 :body
                 charred/read-json)]
    (is (= {"matches" ["austrian econ" "economics" "zebra economics"]} json))))

(deftest topic-search-caps-matches-at-eight
  (let [json (-> (topic-search {:topicInput "topic" :topics []})
                 :body
                 charred/read-json)]
    (is (= {"matches" ["topic 01" "topic 02" "topic 03" "topic 04"
                       "topic 05" "topic 06" "topic 07" "topic 08"]}
           json))))

(deftest topic-search-with-empty-input-has-no-matches
  (doseq [topic-input ["" "   " nil]]
    (let [{:keys [status body]} (topic-search {:topicInput topic-input :topics ["money"]})]
      (is (= 200 status))
      (is (= {"matches" []} (charred/read-json body))))))

(deftest topic-search-is-admin-only
  (doseq [session [nil {:user-id 1}]]
    (let [{:keys [status headers]} (full-page "/learn/admin/topics/search" session (atom [])
                                              (signal-request "/learn/admin/topics/search"
                                                              {:topicInput "money"}))]
      (is (= 302 status))
      (is (str/starts-with? (get headers "Location") "/members/login")))))

(defn- created-lesson-id
  [rows]
  (full-page "/learn/admin/lesson" {:user-id 1 :admin true} rows
             (mock/request :post "/learn/admin/lesson" (lesson-params)))
  (:id (first @rows)))

(deftest publish-immediately-and-schedule
  (let [rows (atom [])
        id (created-lesson-id rows)
        publish (fn [params]
                  (full-page (str "/learn/admin/lesson/" id "/publish") {:user-id 1 :admin true} rows
                             (mock/request :post (str "/learn/admin/lesson/" id "/publish") params)))]
    (is (= 303 (:status (publish {:publish-timing "immediate"}))))
    (is (some? (:publish-at (first @rows))))
    (is (= 303 (:status (publish {:publish-timing "scheduled"
                                  :publish-date "2030-01-01"
                                  :publish-hour "09:00"}))))
    (is (= (java.time.LocalDateTime/of 2030 1 1 9 0) (:publish-at (first @rows))))
    (is (str/includes? (get (:headers (publish {:publish-timing "scheduled"
                                                :publish-date "2020-01-01"
                                                :publish-hour "09:00"}))
                            "Location")
                       "error="))
    (is (= (java.time.LocalDateTime/of 2030 1 1 9 0) (:publish-at (first @rows))))))

(deftest unpublish-clears-the-publish-date
  (let [rows (atom [])
        id (created-lesson-id rows)]
    (full-page (str "/learn/admin/lesson/" id "/publish") {:user-id 1 :admin true} rows
               (mock/request :post (str "/learn/admin/lesson/" id "/publish") {:publish-timing "immediate"}))
    (let [{:keys [status]} (full-page (str "/learn/admin/lesson/" id "/unpublish") {:user-id 1 :admin true} rows
                                      (mock/request :post (str "/learn/admin/lesson/" id "/unpublish") {}))]
      (is (= 303 status))
      (is (nil? (:publish-at (first @rows)))))))

(deftest delete-removes-the-lesson
  (let [rows (atom [])
        id (created-lesson-id rows)
        {:keys [status headers]} (full-page (str "/learn/admin/lesson/" id) {:user-id 1 :admin true} rows
                                            (mock/request :delete (str "/learn/admin/lesson/" id)))]
    (is (= 303 status))
    (is (= "/learn/admin?deleted=1" (get headers "Location")))
    (is (empty? @rows))))

(deftest lesson-preview-renders-content-and-state
  (let [row (assoc (stored-lesson 1) :content "# Body" :publish-at nil)
        {:keys [status body]} (full-page (str "/learn/admin/lesson/" (:id row) "/preview")
                                         {:user-id 1 :admin true} (atom [row]))]
    (is (= 200 status))
    (is (str/includes? body "Preview: Lesson 1"))
    (is (str/includes? body "Body"))
    (is (str/includes? body "Draft"))))

(deftest lesson-preview-unknown-id-is-404
  (let [{:keys [status]} (full-page (str "/learn/admin/lesson/" (random-uuid) "/preview")
                                    {:user-id 1 :admin true} (atom []))]
    (is (= 404 status))))

(deftest lesson-preview-is-admin-only
  (let [row (stored-lesson 1)
        {:keys [status]} (full-page (str "/learn/admin/lesson/" (:id row) "/preview")
                                    {:user-id 1} (atom [row]))]
    (is (= 302 status))))


(defn- content-params
  ([] (content-params {}))
  ([overrides]
   (merge {:title "Sound Architecture" :summary "Bitcoin basics"
           :topics "Bitcoin, Scarcity" :content "# Body"}
          overrides)))

(defn- stored-content
  [id title]
  {:id id :title title :summary "Summary" :topics ["Bitcoin"]
   :publish-at (java.time.LocalDateTime/of 2026 1 1 0 0) :created-at (java.time.LocalDateTime/of 2026 1 1 0 0)})

(deftest modules-and-curricula-are-created
  (let [state {:lessons (atom []) :modules (atom []) :curricula (atom [])}
        {:keys [status headers]} (full-page* "/learn/admin/module" {:user-id 1 :admin true} state
                                             (mock/request :post "/learn/admin/module" (content-params)))
        module-id (:id (first @(:modules state)))]
    (is (= 303 status))
    (is (str/includes? (get headers "Location") (str "/learn/admin/module/" module-id "/edit?saved=1")))
    (is (= "Sound Architecture" (:title (first @(:modules state)))))
    (is (= ["bitcoin" "scarcity"] (:topics (first @(:modules state))))))
  (let [state {:lessons (atom []) :modules (atom []) :curricula (atom [])}
        {:keys [status headers]} (full-page* "/learn/admin/curriculum" {:user-id 1 :admin true} state
                                             (mock/request :post "/learn/admin/curriculum"
                                                           (content-params {:title "Foundational"})))]
    (is (= 303 status))
    (is (str/includes? (get headers "Location") "/learn/admin/curriculum/"))
    (is (= "Foundational" (:title (first @(:curricula state)))))))

(deftest module-requires-a-summary
  (let [state {:lessons (atom []) :modules (atom []) :curricula (atom [])}
        {:keys [status body]} (full-page* "/learn/admin/module" {:user-id 1 :admin true} state
                                          (mock/request :post "/learn/admin/module"
                                                        (content-params {:summary ""})))]
    (is (= 422 status))
    (is (str/includes? body "Summary must be 1 to 320 characters."))))

(deftest studio-topic-pills-use-title-case
  (let [row (assoc (stored-lesson 1) :topics ["austrian econ" "mixedCase"])
        {:keys [body]} (full-page "/learn/admin" {:user-id 1 :admin true} (atom [row]))]
    (doseq [topic ["austrian econ" "mixedCase"]]
      (is (re-find (re-pattern (str "<span class=\"[^\"]*capitalize[^\"]*\">" topic "</span>"))
                   body))
      (is (not (re-find (re-pattern (str "<span class=\"[^\"]*uppercase[^\"]*\">" topic "</span>"))
                        body))))))

(deftest studio-shows-modules-and-curricula
  (let [lesson-id (random-uuid)
        state {:lessons (atom [(assoc (stored-lesson 1) :id lesson-id)])
               :modules (atom [(assoc (stored-content (random-uuid) "Sound Architecture")
                                      :lessons [{:id lesson-id :title "Lesson 1"
                                                 :publish-at (java.time.LocalDateTime/of 2026 1 1 0 0)}])])
               :curricula (atom [(stored-content (random-uuid) "Foundational Praxeology")])}
        {:keys [status body]} (full-page* "/learn/admin" {:user-id 1 :admin true} state
                                          (mock/request :get "/learn/admin"))]
    (is (= 200 status))
    (is (str/includes? body "Sound Architecture"))
    (is (str/includes? body "Foundational Praxeology"))
    (is (str/includes? body "/learn/admin/module/new"))
    (is (str/includes? body "/learn/admin/curriculum/new"))))

(deftest modules-expand-after-three
  (let [state {:lessons (atom [])
               :modules (atom (map #(stored-content (random-uuid) (str "Module " %)) (range 1 5)))
               :curricula (atom [])}
        {:keys [body]} (full-page* "/learn/admin" {:user-id 1 :admin true} state
                                   (mock/request :get "/learn/admin"))]
    (is (str/includes? body "Show all (4)"))
    (is (str/includes? body "<details"))))

(deftest curricula-are-paginated
  (let [state {:lessons (atom [])
               :modules (atom [])
               :curricula (atom (map #(stored-content (random-uuid) (str "Curriculum " %)) (range 1 7)))}
        {:keys [body]} (full-page* "/learn/admin" {:user-id 1 :admin true} state
                                   (mock/request :get "/learn/admin"))]
    (is (str/includes? body "Page 1 of 2"))
    (is (str/includes? body "curricula-page=2"))))

(deftest module-publish-and-delete
  (let [id (random-uuid)
        state {:lessons (atom [])
               :modules (atom [(assoc (stored-content id "Sound Architecture")
                                      :publish-at nil
                                      :created-at (java.time.LocalDateTime/of 2026 1 1 0 0))])
               :curricula (atom [])}
        {:keys [status headers]} (full-page* "/learn/admin/module" {:user-id 1 :admin true} state
                                             (mock/request :post (str "/learn/admin/module/" id "/publish")
                                                           {:publish-timing "immediate"}))]
    (is (= 303 status))
    (is (str/includes? (get headers "Location") "/learn/admin?saved=1"))
    (is (some? (:publish-at (first @(:modules state))))))
  (let [id (random-uuid)
        state {:lessons (atom [])
               :modules (atom [(stored-content id "Sound Architecture")])
               :curricula (atom [])}
        {:keys [status headers]} (full-page* "/learn/admin/module" {:user-id 1 :admin true} state
                                             (mock/request :post (str "/learn/admin/module/" id)
                                                           {:_method "DELETE"}))]
    (is (= 303 status))
    (is (str/includes? (get headers "Location") "/learn/admin?deleted=1"))
    (is (empty? @(:modules state)))))

(deftest publishing-content-do-not-pass-topics-to-the-repository
  (let [module-id (random-uuid)
        curriculum-id (random-uuid)
        module-updates (atom [])
        curriculum-updates (atom [])
        module {:id module-id :title "Module" :summary "Summary" :topics ["kept"]
                :publish-at nil :lesson-ids []}
        curriculum {:id curriculum-id :title "Curriculum" :summary "Summary" :topics ["kept"]
                    :publish-at nil :module-ids []}
        module-repo (reify module-repo/ModuleRepository
                      (find-module-by-id [_ _] module)
                      (update-module [_ id attrs lesson-ids]
                        (swap! module-updates conj {:id id :attrs attrs :lesson-ids lesson-ids})
                        module))
        curriculum-repo (reify curriculum-repo/CurriculumRepository
                          (find-curriculum-by-id [_ _] curriculum)
                          (update-curriculum [_ id attrs module-ids]
                            (swap! curriculum-updates conj {:id id :attrs attrs :module-ids module-ids})
                            curriculum))]
    (handlers/publish-module {:module-repo module-repo}
                             {:path-params {:id (str module-id)}
                              :params {:publish-timing "immediate"}})
    (handlers/publish-curriculum {:curriculum-repo curriculum-repo}
                                 {:path-params {:id (str curriculum-id)}
                                  :params {:publish-timing "immediate"}})
    (is (not (contains? (:attrs (first @module-updates)) :topics)))
    (is (not (contains? (:attrs (first @curriculum-updates)) :topics)))
    (is (some? (:publish-at (:attrs (first @module-updates)))))
    (is (some? (:publish-at (:attrs (first @curriculum-updates)))))))

(deftest editing-a-module-keeps-its-publish-date
  (let [id (random-uuid)
        published (java.time.LocalDateTime/of 2026 1 1 0 0)
        state {:lessons (atom [])
               :modules (atom [(stored-content id "Sound Architecture")])
               :curricula (atom [])}
        {:keys [status]} (full-page* "/learn/admin/module" {:user-id 1 :admin true} state
                                     (mock/request :post (str "/learn/admin/module/" id)
                                                   (content-params {:_method "PUT"
                                                                    :title "Sound Architecture v2"})))]
    (is (= 303 status))
    (is (= "Sound Architecture v2" (:title (first @(:modules state)))))
    (is (= published (:publish-at (first @(:modules state)))))))

(deftest editing-a-curriculum-keeps-its-publish-date
  (let [id (random-uuid)
        published (java.time.LocalDateTime/of 2026 1 1 0 0)
        state {:lessons (atom [])
               :modules (atom [])
               :curricula (atom [(stored-content id "Foundational")])}
        {:keys [status]} (full-page* "/learn/admin/curriculum" {:user-id 1 :admin true} state
                                     (mock/request :post (str "/learn/admin/curriculum/" id)
                                                   (content-params {:_method "PUT"
                                                                    :title "Foundational v2"})))]
    (is (= 303 status))
    (is (= "Foundational v2" (:title (first @(:curricula state)))))
    (is (= published (:publish-at (first @(:curricula state)))))))

(deftest edit-lesson-prefills-a-scheduled-publish-date
  (let [row (assoc (stored-lesson 1)
                   :publish-at (java.time.LocalDateTime/of 2030 1 1 9 0))
        {:keys [status body]} (full-page (str "/learn/admin/lesson/" (:id row) "/edit")
                                         {:user-id 1 :admin true} (atom [row]))]
    (is (= 200 status))
    (is (str/includes? body "name=\"publish-date\""))
    (is (str/includes? body "value=\"2030-01-01\""))
    (is (str/includes? body "name=\"publish-hour\""))
    (is (str/includes? body "value=\"09:00\""))
    (is (str/includes? body "&quot;publishTiming&quot;:&quot;scheduled&quot;"))))

(deftest edit-lesson-prefills-immediate-for-a-published-lesson
  (let [row (assoc (stored-lesson 1)
                   :publish-at (java.time.LocalDateTime/of 2026 1 1 9 0))
        {:keys [body]} (full-page (str "/learn/admin/lesson/" (:id row) "/edit")
                                  {:user-id 1 :admin true} (atom [row]))]
    (is (str/includes? body "&quot;publishTiming&quot;:&quot;immediate&quot;"))))

(deftest thumbnail-field-uploads-on-file-choice
  (doseq [path ["/learn/admin/lesson/new"
                "/learn/admin/module/new"
                "/learn/admin/curriculum/new"]]
    (let [{:keys [status body]} (full-page path {:user-id 1 :admin true})]
      (is (= 200 status) path)
      (is (str/includes? body "id=\"thumbnail-upload-form\"") path)
      (is (str/includes? body "form=\"thumbnail-upload-form\"") path)
      (is (str/includes? body "as=thumbnailUrl") path)
      (is (str/includes? body "$thumbnailFile &amp;&amp; @post") path)
      (is (str/includes? body "selector: &apos;#thumbnail-upload-form&apos;") path)
      (is (str/includes? body "data-indicator:thumbnail-uploading") path)
      (is (str/includes? body "Uploading…") path)
      (is (str/includes? body "16:9") path)
      (is (str/includes? body "data-show=\"$thumbnailUrl !== &apos;&apos;\"") path)
      (is (str/includes? body "name=\"thumbnail-url\"") path)
      (is (str/includes? body "$thumbnailUrl = &apos;&apos;") path))))

(deftest video-field-uploads-on-file-choice
  (let [row (stored-lesson 1)]
    (doseq [path ["/learn/admin/lesson/new"
                  (str "/learn/admin/lesson/" (:id row) "/edit")]]
      (let [{:keys [status body]} (if (str/ends-with? path "/edit")
                                    (full-page path {:user-id 1 :admin true} (atom [row]))
                                    (full-page path {:user-id 1 :admin true}))]
        (is (= 200 status) path)
        (is (str/includes? body "id=\"video-upload-form\"") path)
        (is (str/includes? body "form=\"video-upload-form\"") path)
        (is (str/includes? body "as=videoUrl") path)
        (is (str/includes? body "$videoFile &amp;&amp; @post") path)
        (is (str/includes? body "selector: &apos;#video-upload-form&apos;") path)
        (is (str/includes? body "data-indicator:video-uploading") path)
        (is (str/includes? body "$videoMode = &apos;upload&apos;") path)
        (is (str/includes? body "data-show=\"$videoUploading\"") path)
        (is (str/includes? body "Uploading…") path)
        (is (str/includes? body "MP4 or WebM") path)
        (is (not (str/includes? body "data-text=\"$videoUrl\"")) path)
        (is (str/includes? body "name=\"video-source\"") path)))))

(deftest video-player-follows-the-url-signal
  (let [{:keys [body]} (full-page "/learn/admin/lesson/new" {:user-id 1 :admin true})]
    (is (re-find #"<video[^>]*controls" body))
    (is (str/includes? body "data-attr:src=\"$videoUrl\""))
    (is (str/includes? body "data-show=\"$videoUrl !== &apos;&apos;\""))))

(deftest remove-video-clears-the-url
  (let [{:keys [body]} (full-page "/learn/admin/lesson/new" {:user-id 1 :admin true})]
    (is (str/includes? body "Remove video"))
    (is (str/includes? body "$videoUrl = &apos;&apos;; $videoFile = &apos;&apos;"))))

(deftest video-tab-defaults-to-upload-for-a-stored-file
  (let [row (assoc (stored-lesson 1) :video-key "videos/treatise.mp4")
        {:keys [body]} (full-page (str "/learn/admin/lesson/" (:id row) "/edit")
                                  {:user-id 1 :admin true} (atom [row]))]
    (is (str/includes? body "&quot;videoMode&quot;:&quot;upload&quot;"))))

(deftest video-tab-defaults-to-url-for-an-external-link
  (let [row (assoc (stored-lesson 1) :video-url "https://stream.example.com/treatise.mp4")
        {:keys [body]} (full-page (str "/learn/admin/lesson/" (:id row) "/edit")
                                  {:user-id 1 :admin true} (atom [row]))]
    (is (str/includes? body "&quot;videoMode&quot;:&quot;url&quot;"))))

(deftest lesson-video-source-round-trips
  (let [rows (atom [])]
    (full-page "/learn/admin/lesson" {:user-id 1 :admin true} rows
               (mock/request :post "/learn/admin/lesson"
                             (lesson-params {:video-source "https://stream.example.com/treatise.mp4"})))
    (is (= "https://stream.example.com/treatise.mp4" (:video-url (first @rows))))
    (is (nil? (:video-key (first @rows)))))
  (let [rows (atom [])]
    (full-page "/learn/admin/lesson" {:user-id 1 :admin true} rows
               (mock/request :post "/learn/admin/lesson"
                             (lesson-params {:video-source "http://localhost:8081/files/videos/treatise.mp4"})))
    (is (= "videos/treatise.mp4" (:video-key (first @rows))))
    (is (nil? (:video-url (first @rows))))))

(defn- admin-get
  [path state]
  (full-page* path {:user-id 1 :admin true} state (mock/request :get path)))

(defn- topic-form-state
  []
  (let [lesson (assoc (stored-lesson 1)
                      :topics ["austrian econ" "praxeology"])
        module (assoc (stored-content (random-uuid) "Sound Architecture")
                      :topics ["bitcoin" "scarcity"])
        curriculum (assoc (stored-content (random-uuid) "Foundational")
                          :topics ["praxeology"])]
    {:lesson lesson :module module :curriculum curriculum
     :lessons (atom [lesson]) :modules (atom [module]) :curricula (atom [curriculum])}))

(defn- topic-combobox
  [body]
  (is (str/includes? body "id=\"topics-combobox\""))
  (is (str/includes? body "id=\"topics-input\""))
  (is (str/includes? body "placeholder=\"Add topic and press Enter…\""))
  (is (= topics/max-topics (count (re-seq #"id=\"topic-pill-\d+\"" body))))
  (is (= topics/max-matches (count (re-seq #"id=\"topic-suggestion-\d+\"" body))))
  (is (re-find #"class=\"[^\"]*capitalize[^\"]*\"[^>]*id=\"topic-suggestion-0\"" body))
  (is (= topics/max-topics (count (re-seq #"name=\"topics\"" body))))
  (is (str/includes? body "&quot;topicInput&quot;:&quot;&quot;"))
  (is (str/includes? body "&quot;matches&quot;:[]"))
  (is (str/includes? body "&quot;highlight&quot;:-1"))
  (is (str/includes? body (str "&quot;maxTopics&quot;:" topics/max-topics)))
  (is (str/includes? body (str "&quot;maxTopicLength&quot;:" topics/max-topic-length)))
  (is (str/includes? body (str "&quot;maxMatches&quot;:" topics/max-matches)))
  (is (str/includes? body "$topics.length &lt; $maxTopics"))
  (is (str/includes? body "t.length &lt;= $maxTopicLength"))
  (is (str/includes? body "$matches[0].length &lt;= $maxTopicLength"))
  (is (not (str/includes? body (str "$topics.length &lt; " topics/max-topics))))
  (is (not (str/includes? body (str "t.length &lt;= " topics/max-topic-length))))
  (is (str/includes? body "@get(&apos;/learn/admin/topics/search&apos;"))
  (is (str/includes? body "data-on:keydown"))
  (is (str/includes? body "data-on:mousedown__prevent=\"evt.preventDefault()\""))
  (is (str/includes? body "$topics.splice("))
  (is (str/includes? body "Active)"))
  (is (not (str/includes? body "id=\"lesson-topics\"")))
  (is (not (str/includes? body "comma separated")))
  (is (not (str/includes? body "topics-preview")))
  (is (not (str/includes? body "&lt;&lt;&gt;&gt;")))
  (is (not (re-find #"(?i)\btags?\b" body))))

(deftest all-content-forms-share-the-topic-combobox
  (let [{:keys [lesson module curriculum] :as state} (topic-form-state)
        pages [["/learn/admin/lesson/new" state]
               [(str "/learn/admin/lesson/" (:id lesson) "/edit") state]
               ["/learn/admin/module/new" state]
               [(str "/learn/admin/module/" (:id module) "/edit") state]
               ["/learn/admin/curriculum/new" state]
               [(str "/learn/admin/curriculum/" (:id curriculum) "/edit") state]]]
    (doseq [[path state] pages]
      (let [{:keys [status body]} (admin-get path state)]
        (is (= 200 status) path)
        (topic-combobox body)))))

(deftest topics-preview-endpoint-is-gone
  (let [{:keys [status]} (admin-get "/learn/admin/topics-preview" (topic-form-state))]
    (is (= 404 status))))

(defn- empty-topic-state
  []
  {:lessons (atom []) :modules (atom []) :curricula (atom [])})

(defn- save-topic-content!
  [kind topics]
  (let [state (empty-topic-state)]
    (case kind
      :lesson
      (do (full-page "/learn/admin/lesson" {:user-id 1 :admin true} (:lessons state)
                     (mock/request :post "/learn/admin/lesson"
                                   (lesson-params {:topics topics})))
          (:topics (first @(:lessons state))))
      :module
      (do (full-page* "/learn/admin/module" {:user-id 1 :admin true} state
                      (mock/request :post "/learn/admin/module"
                                    (content-params {:topics topics})))
          (:topics (first @(:modules state))))
      :curriculum
      (do (full-page* "/learn/admin/curriculum" {:user-id 1 :admin true} state
                      (mock/request :post "/learn/admin/curriculum"
                                    (content-params {:topics topics})))
          (:topics (first @(:curricula state)))))))

(deftest saving-topics-normalises-comma-joined-and-repeated-values
  (let [comma " Praxeology , praxeology , Austrian Econ "
        repeated [" Praxeology " "praxeology" " Austrian Econ "]]
    (doseq [kind [:lesson :module :curriculum]
            topics [comma repeated]]
      (is (= ["praxeology" "austrian econ"]
             (save-topic-content! kind topics))
          (str kind " " (pr-str topics))))))

(deftest saved-topics-round-trip-as-pills
  (let [state (empty-topic-state)
        topics [" Praxeology " "praxeology" " Austrian Econ "]]
    (full-page* "/learn/admin/lesson" {:user-id 1 :admin true} state
                (mock/request :post "/learn/admin/lesson"
                              (lesson-params {:topics topics})))
    (full-page* "/learn/admin/module" {:user-id 1 :admin true} state
                (mock/request :post "/learn/admin/module"
                              (content-params {:topics topics})))
    (full-page* "/learn/admin/curriculum" {:user-id 1 :admin true} state
                (mock/request :post "/learn/admin/curriculum"
                              (content-params {:topics topics})))
    (doseq [k [:lessons :modules :curricula]]
      (swap! (get state k)
             (partial mapv #(if (:id %) % (assoc % :id (random-uuid))))))
    (doseq [path [(str "/learn/admin/lesson/" (:id (first @(:lessons state))) "/edit")
                  (str "/learn/admin/module/" (:id (first @(:modules state))) "/edit")
                  (str "/learn/admin/curriculum/" (:id (first @(:curricula state))) "/edit")]]
      (let [{:keys [status body]} (admin-get path state)]
        (is (= 200 status) path)
        (is (str/includes? body "&quot;topics&quot;:[&quot;praxeology&quot;,&quot;austrian econ&quot;]") path)))))

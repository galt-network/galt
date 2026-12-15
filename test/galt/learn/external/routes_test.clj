(ns galt.learn.external.routes-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [galt.core.adapters.sse-helpers :as sse]
            [galt.core.infrastructure.web.helpers :as web-helpers]
            [galt.core.infrastructure.web.routes :as core-routes]
            [galt.learn.adapters.handlers :as handlers]
            [galt.learn.domain.lesson-repository :as repo]
            [galt.learn.domain.curriculum-repository :as curriculum-repo]
            [galt.learn.domain.module-repository :as module-repo]
            [galt.learn.domain.topic-repository :as topic-repo]
            [galt.learn.domain.topic-suggestion-repository :as topic-suggestion-repo]
            [galt.learn.domain.topics :as topics]
            [galt.learn.external.routes :as learn-routes]
            [galt.users.domain.user-repository :as ur]
            [reitit.core :as reitit]
            [reitit.ring :as rr]
            [ring.middleware.session.memory :as memory]
            [ring.middleware.session.store :as ss]
            [ring.mock.request :as mock]
            [charred.api :as charred]))

(def ^:private public-lessons (atom []))
(def ^:private public-modules (atom []))
(def ^:private public-curricula (atom []))

(def ^:private past (java.time.LocalDateTime/parse "2026-01-01T10:00:00"))
(def ^:private future (java.time.LocalDateTime/parse "2099-01-01T10:00:00"))

(defn- row
  [overrides]
  (merge {:id (random-uuid) :title "Untitled" :summary "Summary" :topics [] :publish-at past :created-at past}
         overrides))

(defn- fixture!
  [{:keys [lessons modules curricula]}]
  (reset! public-lessons (map #(row (merge {:slug "lesson" :content ""} %)) lessons))
  (reset! public-modules (map row modules))
  (reset! public-curricula (map row curricula)))

(defn- published-rows
  [rows published-before]
  (->> @rows
       (filter #(and (:publish-at %) (not (pos? (compare (:publish-at %) published-before)))))
       (sort-by (juxt :publish-at :created-at))))

(declare lesson-repo fake-module-repo fake-curriculum-repo fake-topic-suggestion-repo)

(defn- page
  ([path]
   (page path nil))
  ([path user]
   (page path user (when user {:user-id 1})))
  ([path user session]
   (let [deps {:user-repo (reify ur/UserRepository (find-user-by-id [_ _] user))
                              :asset-url identity
               :render web-helpers/render-html
               :with-new-layout web-helpers/with-new-layout
               :lesson-repo (lesson-repo public-lessons)
               :module-repo (fake-module-repo public-modules)
               :curriculum-repo (fake-curriculum-repo public-curricula)
               :topic-suggestion-repo (fake-topic-suggestion-repo (atom []))
               :galt-url "http://localhost:8081"}
         [uri query] (str/split path #"\?" 2)
         query-params (when query
                         (into {} (map #(str/split % #"=" 2) (str/split query #"&"))))
         request (cond-> (mock/request :get uri)
                   session (assoc :session session)
                   query (assoc :query-string query :query-params query-params))]
     ((rr/ring-handler (learn-routes/router deps)) request))))

(deftest learn-page-lists-only-published-lessons
  (fixture! {:lessons [{:slug "sound-money" :title "Sound Money" :summary "Why scarcity matters." :content "Body." :topics ["bitcoin"] :is-free true}
                       {:slug "draft" :title "Draft Lesson" :publish-at nil}
                       {:slug "scheduled" :title "Scheduled Lesson" :publish-at future}]})
  (let [response (page "/learn")
        body (:body response)]
    (is (= 200 (:status response)))
    (is (str/includes? body "All Lessons &amp; Standalone Essays"))
    (is (str/includes? body "href=\"/learn/sound-money\""))
    (is (str/includes? body "Sound Money"))
    (is (not (str/includes? body "Draft Lesson")))
    (is (not (str/includes? body "Scheduled Lesson")))
    (is (str/includes? body "Library Navigation"))
    (is (str/includes? body "Topic filter"))
    (is (str/includes? body ">Status<"))))

(deftest learn-page-shows-an-empty-state
  (fixture! {:lessons [] :modules [] :curricula []})
  (is (str/includes? (:body (page "/learn")) "No lessons have been published yet.")))

(deftest modules-view-lists-published-lessons-in-saved-order
  (let [first-id (random-uuid)
        second-id (random-uuid)
        draft-id (random-uuid)]
    (fixture! {:lessons [{:id first-id :slug "first" :title "First Lesson"}
                         {:id second-id :slug "second" :title "Second Lesson"}
                         {:id draft-id :slug "draft" :title "Draft Lesson" :publish-at nil}]
               :modules [{:title "Module One" :lesson-ids [second-id draft-id first-id]}
                         {:title "Draft Module" :lesson-ids [] :publish-at nil}]})
    (let [body (:body (page "/learn?view=modules"))]
      (is (str/includes? body "Core &amp; Intermediate Modules"))
      (is (str/includes? body "Unlocked • 0/2"))
      (is (str/includes? body "1. Second Lesson"))
      (is (str/includes? body "2. First Lesson"))
      (is (str/includes? body "href=\"/learn/second\""))
      (is (not (str/includes? body "Draft Lesson")))
      (is (not (str/includes? body "Draft Module"))))))

(deftest curricula-view-lists-published-modules
  (let [module-id (random-uuid)
        draft-module-id (random-uuid)
        lesson-id (random-uuid)]
    (fixture! {:lessons [{:id lesson-id :slug "lesson" :title "Lesson"}]
               :modules [{:id module-id :title "Published Module" :lesson-ids [lesson-id]}
                         {:id draft-module-id :title "Draft Module" :lesson-ids [] :publish-at nil}]
               :curricula [{:title "Austrian Path" :module-ids [module-id draft-module-id]}]})
    (let [body (:body (page "/learn?view=curricula"))]
      (is (str/includes? body "Sovereign Curriculums"))
      (is (str/includes? body "Curriculum 01"))
      (is (str/includes? body "Austrian Path"))
      (is (str/includes? body "1. Published Module"))
      (is (str/includes? body "1 Lesson"))
      (is (str/includes? body "Unlocked • 0/1"))
      (is (not (str/includes? body "Draft Module"))))))

(deftest unknown-view-falls-back-to-lessons
  (fixture! {:lessons [{:slug "lesson" :title "Only Lesson"}]})
  (is (str/includes? (:body (page "/learn?view=nope")) "Individual Treatises")))

(deftest topic-pills-filter-the-current-view
  (let [bitcoin-id (random-uuid)]
    (fixture! {:lessons [{:id bitcoin-id :slug "bitcoin" :title "Bitcoin Basics" :topics ["bitcoin"]}
                         {:slug "praxeology" :title "Praxeology Primer" :topics ["praxeology"]}]
               :modules [{:title "Bitcoin Module" :lesson-ids [bitcoin-id] :topics ["bitcoin"]}]})
    (let [body (:body (page "/learn?view=lessons"))]
      (is (str/includes? body "topic=bitcoin"))
      (is (re-find #"<span>Modules</span><span[^>]*>1</span>" body)))
    (let [body (:body (page "/learn?view=lessons&topic=bitcoin"))]
      (is (str/includes? body "Bitcoin Basics"))
      (is (not (str/includes? body "Praxeology Primer")))
      (is (re-find #"<span>Lessons</span><span[^>]*>1</span>" body))
      (is (re-find #"<a [^>]*href=\"/learn\?view=modules\"[^>]*>" body)))))

(deftest topic-matching-nothing-in-the-view-is-ignored
  (fixture! {:lessons [{:slug "one" :title "Alpha Lesson" :topics ["bitcoin"]}
                       {:slug "two" :title "Beta Lesson" :topics ["praxeology"]}]})
  (let [body (:body (page "/learn?view=lessons&topic=nothing"))]
    (is (str/includes? body "Alpha Lesson"))
    (is (str/includes? body "Beta Lesson"))))

(deftest lesson-page-renders-the-lesson-and-its-neighbours
  (let [first-id (random-uuid)
        next-id (random-uuid)]
    (fixture! {:lessons [{:id first-id :slug "first" :title "First Lesson" :summary "About first." :content "## Intro\n\nBody text." :topics ["bitcoin"] :is-free true}
                         {:id next-id :slug "next" :title "Next Lesson" :content ""}]
               :modules [{:title "Module One" :lesson-ids [first-id next-id]}]})
    (let [response (page "/learn/first")
          body (:body response)]
      (is (= 200 (:status response)))
      (is (str/includes? body "Module 01: Module One"))
      (is (str/includes? body "Estimated Read: 1 min"))
      (is (str/includes? body "<h2 id=\"intro\">Intro</h2>"))
      (is (str/includes? body "Next: Next Lesson"))
      (is (str/includes? body "href=\"/learn/next\"")))))

(deftest last-lesson-has-no-next-link
  (fixture! {:lessons [{:slug "last" :title "Last Lesson" :content "" :is-free true}]})
  (let [response (page "/learn/last")
        body (:body response)]
    (is (= 200 (:status response)))
    (is (str/includes? body "Lesson text coming soon."))
    (is (not (str/includes? body "Next:")))))

(deftest unpublished-or-unknown-lesson-is-not-found
  (fixture! {:lessons [{:slug "draft" :title "Draft" :publish-at nil}
                       {:slug "scheduled" :title "Scheduled" :publish-at future}]})
  (doseq [path ["/learn/draft" "/learn/scheduled" "/learn/missing"]]
    (is (= 404 (:status (page path))) path)))

(deftest lesson-route-keeps-the-admin-routes-reachable
  (let [router (learn-routes/router {:galt-url "http://localhost:8081"
                                     :with-new-layout (fn [_ handler] handler)})]
    (is (some? (reitit/match-by-path router "/learn/sound-money")))
    (is (= :learn/admin (get-in (reitit/match-by-path router "/learn/admin") [:data :name])))
    (is (nil? (reitit/match-by-path router "/learn/admin/topics-preview")))
    (is (nil? (reitit/match-by-path router "/learn/sound-architecture/value-theory"))))
  (is (= 200 (:status (page "/learn/admin")))))

(defn- class-attr
  [html tag]
  (some-> (re-find (re-pattern (str "<" tag " [^>]*class=\"([^\"]*)\"")) html)
          second
          (str/split #"\s+")
          set))

(deftest topic-filters-sit-with-the-status-filters
  (fixture! {:lessons [{:slug "sound-money" :title "Sound Money" :topics ["bitcoin"]}]})
  (let [body (:body (page "/learn"))
        nav (str/index-of body "Library Navigation")
        content (str/index-of body "max-w-7xl")
        topic-label (str/index-of body ">Topic<")
        topic-pills (str/index-of body "aria-label=\"Topic filter\"")
        status (str/index-of body ">Status<")
        filters (when topic-label (subs body topic-label))]
    (is (some? nav))
    (is (some? content))
    (is (some? topic-pills))
    (is (some? status))
    (is (< nav content topic-label topic-pills status))
    (is (= (class-attr filters "a") (class-attr filters "button")))))

(deftest only-the-active-tab-scrolls-to-the-top
  (fixture! {:lessons [{:slug "sound-money" :title "Sound Money"}]})
  (let [body (:body (page "/learn?view=modules"))]
    (is (= 1 (count (re-seq #"data-on:click__prevent" body))))
    (is (re-find #"aria-current=\"page\"[^>]*data-on:click__prevent" body))))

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
    (list-lessons [_ {:keys [limit offset published-before] :or {limit 5 offset 0}}]
      (if published-before
        (published-rows rows published-before)
        (->> @rows
             (sort-by :created-at (fn [a b] (compare b a)))
             (drop offset)
             (take limit))))
    (count-lessons [_] (count @rows))))

(defn- fake-module-repo
  [modules]
  (reify module-repo/ModuleRepository
    (add-module [_ module lesson-ids]
      (let [saved (assoc module :id (or (:id module) (random-uuid))
                         :lesson-ids lesson-ids :lessons [])]
        (swap! modules conj saved)
        saved))
    (find-module-by-id [_ id] (first (filter #(= id (:id %)) @modules)))
    (find-module-by-slug [_ slug] (first (filter #(= slug (:slug %)) @modules)))
    (find-module-title-by-slug [_ slug] (some-> (first (filter #(= slug (:slug %)) @modules)) :title))
    (update-module [_ id attrs lesson-ids]
      (let [updated (merge (first (filter #(= id (:id %)) @modules)) attrs {:lesson-ids lesson-ids})]
        (swap! modules (fn [ms] (map #(if (= id (:id %)) updated %) ms)))
        updated))
    (delete-module [_ id] (swap! modules (fn [ms] (remove #(= id (:id %)) ms))) nil)
    (list-modules [_ {:keys [published-before]}]
      (if published-before (published-rows modules published-before) @modules))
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
      (let [saved (assoc curriculum :id (or (:id curriculum) (random-uuid))
                         :module-ids module-ids :modules [])]
        (swap! curricula conj saved)
        saved))
    (find-curriculum-by-id [_ id] (first (filter #(= id (:id %)) @curricula)))
    (find-curriculum-by-slug [_ slug] (first (filter #(= slug (:slug %)) @curricula)))
    (find-curriculum-title-by-slug [_ slug] (some-> (first (filter #(= slug (:slug %)) @curricula)) :title))
    (update-curriculum [_ id attrs module-ids]
      (let [updated (merge (first (filter #(= id (:id %)) @curricula)) attrs {:module-ids module-ids})]
        (swap! curricula (fn [cs] (map #(if (= id (:id %)) updated %) cs)))
        updated))
    (delete-curriculum [_ id] (swap! curricula (fn [cs] (remove #(= id (:id %)) cs))) nil)
    (list-curricula [_ {:keys [limit offset published-before] :or {limit 5 offset 0}}]
      (if published-before
        (published-rows curricula published-before)
        (->> @curricula
             (sort-by :created-at (fn [a b] (compare b a)))
             (drop offset)
             (take limit))))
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
  ([rows] (app-handler rows (atom []) (atom []) (atom [])))
  ([rows modules curricula] (app-handler rows modules curricula (atom [])))
  ([rows modules curricula suggestions]
  (let [store (memory/memory-store)
        deps {:user-repo (reify ur/UserRepository (find-user-by-id [_ _] nil))
                            :asset-url identity
              :render web-helpers/render-html
              :with-new-layout web-helpers/with-new-layout
              :lesson-repo (lesson-repo rows)
              :module-repo (fake-module-repo modules)
              :curriculum-repo (fake-curriculum-repo curricula)
              :topic-repo (fake-topic-repo topic-names)
              :topic-suggestion-repo (fake-topic-suggestion-repo (or suggestions (atom [])))
              :asset-key asset-key
              :gen-uuid random-uuid
              :galt-url "http://localhost:8081"}]
    {:handler (core-routes/handler store
                                   (learn-routes/router deps)
                                   {:max-upload-bytes 1048576
                                    :find-user-by-id (fn [id] {:id id :admin (= id 1)})})
     :store store})))

(defn- full-page*
  [path session {:keys [lessons modules curricula suggestions]} request]
  (let [{:keys [handler store]} (app-handler lessons modules curricula suggestions)]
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
  (doseq [session [nil {:user-id 2}]]
    (let [{:keys [status headers]} (full-page "/learn/admin" session)]
      (is (= 302 status))
      (is (str/starts-with? (get headers "Location") "/login"))))
  (let [{:keys [status body]} (full-page "/learn/admin" {:user-id 1 :admin true})]
    (is (= 200 status))
    (is (str/includes? body "Learn Studio"))
    (doseq [id ["lessons-inventory" "module-architecture" "curriculums-section" "topic-suggestions"]]
      (is (str/includes? body (str "id=\"" id "\""))))
    (is (str/includes? body "No suggestions yet."))))

(defn- stored-suggestion
  ([id title created-at] (stored-suggestion id title created-at nil))
  ([id title created-at author-name]
   {:id id
    :title title
    :description (str title " description.")
    :author-name author-name
    :created-at created-at}))

(deftest studio-lists-topic-suggestions-newest-first
  (let [older (stored-suggestion (random-uuid) "Sound money"
                                 (java.time.LocalDateTime/of 2026 12 1 9 0) "Alice")
        newer (stored-suggestion (random-uuid) "Praxeology"
                                 (java.time.LocalDateTime/of 2026 12 3 9 0))
        state {:lessons (atom []) :modules (atom []) :curricula (atom [])
               :suggestions (atom [older newer])}
        {:keys [status body]} (full-page* "/learn/admin" {:user-id 1 :admin true} state
                                          (mock/request :get "/learn/admin"))
        section (str/index-of body "id=\"topic-suggestions\"")]
    (is (= 200 status))
    (is (some? section))
    (is (< (str/index-of body "id=\"curriculums-section\"") section))
    (is (< (str/index-of body "Praxeology description.")
           (str/index-of body "Sound money description.")))
    (is (str/includes? body "Alice"))
    (is (= 1 (count (re-seq #"suggestion-author" body))))
    (is (str/includes? body "2026-12-01"))
    (is (str/includes? body "2026-12-03"))
    (is (= 2 (count (re-seq #">Dismiss<" body))))))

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
  (doseq [session [nil {:user-id 2}]]
    (let [{:keys [status headers]} (full-page "/learn/admin/topics/search" session (atom [])
                                              (signal-request "/learn/admin/topics/search"
                                                              {:topicInput "money"}))]
      (is (= 302 status))
      (is (str/starts-with? (get headers "Location") "/login")))))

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
                                    {:user-id 2} (atom [row]))]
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
      (is (str/includes? body "el.files &amp;&amp; el.files.length &amp;&amp; @post") path)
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
        (is (str/includes? body "el.files &amp;&amp; el.files.length &amp;&amp; (@post") path)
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
    (is (str/includes? body "$videoUrl = &apos;&apos;"))))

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

(def ^:private suggestion-user-id
  #uuid "11111111-1111-1111-1111-111111111111")

(defn- fake-topic-suggestion-repo
  [rows]
  (reify topic-suggestion-repo/TopicSuggestionRepository
    (add-topic-suggestion [_ suggestion]
      (swap! rows conj suggestion)
      suggestion)
    (list-topic-suggestions [_] @rows)
    (dismiss-topic-suggestion [_ id]
      (swap! rows (fn [rs] (filterv #(not= id (:id %)) rs)))
      nil)))

(defn- suggestion-handler
  [suggestions]
  (let [store (memory/memory-store)
        find-user (fn [id] (when (= id suggestion-user-id)
                             {:id suggestion-user-id :admin false}))
        deps {:user-repo (reify ur/UserRepository (find-user-by-id [_ id] (find-user id)))
              :asset-url identity
              :render web-helpers/render-html
              :with-new-layout web-helpers/with-new-layout
              :with-layout web-helpers/with-layout
              :lesson-repo (lesson-repo (atom []))
              :module-repo (fake-module-repo (atom []))
              :curriculum-repo (fake-curriculum-repo (atom []))
              :topic-repo (fake-topic-repo topic-names)
              :topic-suggestion-repo (fake-topic-suggestion-repo suggestions)
              :asset-key asset-key
              :gen-uuid random-uuid
              :galt-url "http://localhost:8081"}
        router (core-routes/merge-routers (core-routes/router deps) (learn-routes/router deps))]
    {:handler (core-routes/handler store router {:max-upload-bytes 1048576
                                                 :find-user-by-id find-user})
     :store store}))

(defn- capture-sse
  [_req callback]
  (let [sent (atom [])]
    (callback (fn [& args] (swap! sent conj (vec args))))
    {:status 200 :body @sent}))

(defn- sent-signals
  [body]
  (->> body
       (filter #(= :signals (first %)))
       (map second)
       (apply merge)))

(defn- post-signals
  ([path signals session suggestions]
   (post-signals path signals session suggestions "http://localhost:8081"))
  ([path signals session suggestions origin]
   (let [{:keys [handler store]} (suggestion-handler suggestions)
         request (-> (mock/request :post path)
                     (mock/header "origin" origin)
                     (mock/header "datastar-request" "true")
                     (mock/header "content-type" "application/json")
                     (assoc :body (java.io.ByteArrayInputStream.
                                   (.getBytes (charred/write-json-str signals) "UTF-8"))))]
     (if session
       (do (ss/write-session store "test-session" session)
           (handler (assoc-in request [:cookies "ring-session"] {:value "test-session"})))
       (handler request)))))

(deftest a-valid-topic-suggestion-is-stored-and-acknowledged
  (let [suggestions (atom [])
        response (with-redefs [sse/with-sse capture-sse]
                   (post-signals "/learn/topic-suggestions"
                                 {:title "Sound money" :description "Why scarcity matters."}
                                 {:user-id suggestion-user-id}
                                 suggestions))
        stored (first @suggestions)
        signals (sent-signals (:body response))]
    (is (= 200 (:status response)))
    (is (= 1 (count @suggestions)))
    (is (= "Sound money" (:title stored)))
    (is (= "Why scarcity matters." (:description stored)))
    (is (= suggestion-user-id (:user-id stored)))
    (is (= "" (:title signals)))
    (is (= "" (:description signals)))
    (is (true? (:suggestionSent signals)))))

(deftest invalid-topic-suggestions-are-not-stored
  (doseq [[signals expected]
          [[{:title "" :description "Why scarcity matters."}
            {:title true :description false}]
           [{:title (apply str (repeat 121 "x")) :description "Why scarcity matters."}
            {:title true :description false}]
           [{:title "Sound money" :description ""}
            {:title false :description true}]
           [{:title "Sound money" :description (apply str (repeat 2001 "x"))}
            {:title false :description true}]
           [{:title " " :description " "}
            {:title true :description true}]]]
    (let [suggestions (atom [])
          response (with-redefs [sse/with-sse capture-sse]
                     (post-signals "/learn/topic-suggestions" signals
                                   {:user-id suggestion-user-id} suggestions))
          errors (sent-signals (:body response))]
      (is (= 200 (:status response)) (pr-str signals))
      (is (empty? @suggestions) (pr-str signals))
      (is (= (:title expected) (not (str/blank? (:titleError errors)))) (pr-str signals))
      (is (= (:description expected)
             (not (str/blank? (:descriptionError errors))))
          (pr-str signals)))))

(deftest anonymous-topic-suggestions-redirect-to-login-and-store-nothing
  (let [suggestions (atom [])
        response (with-redefs [sse/with-sse capture-sse]
                   (post-signals "/learn/topic-suggestions"
                                 {:title "Sound money" :description "Why scarcity matters."}
                                 nil
                                 suggestions))
        redirect (->> (:body response)
                      (filter #(= :to-url (first %)))
                      first
                      second)]
    (is (empty? @suggestions))
    (is (str/starts-with? redirect "/login"))
    (is (str/includes? redirect "return_to=%2Flearn%2Ftopic-suggestions"))))

(deftest foreign-origin-topic-suggestions-are-forbidden
  (let [suggestions (atom [])
        response (post-signals "/learn/topic-suggestions"
                               {:title "Sound money" :description "Why scarcity matters."}
                               {:user-id suggestion-user-id}
                               suggestions
                               "https://evil.example")]
    (is (= 403 (:status response)))
    (is (empty? @suggestions))))

(deftest admin-dismiss-removes-the-suggestion
  (let [id (random-uuid)
        suggestions (atom [(stored-suggestion id "Sound money"
                                              (java.time.LocalDateTime/of 2026 12 1 9 0) "Alice")])
        state {:lessons (atom []) :modules (atom []) :curricula (atom [])
               :suggestions suggestions}
        admin {:user-id 1 :admin true}
        response (full-page* (str "/learn/topic-suggestions/" id) admin state
                             (mock/request :delete (str "/learn/topic-suggestions/" id)))]
    (is (= 303 (:status response)))
    (is (= "/learn/admin?deleted=1" (get-in response [:headers "Location"])))
    (is (empty? @suggestions))
    (is (not (str/includes? (:body (full-page* "/learn/admin" admin state
                                                (mock/request :get "/learn/admin")))
                            "Sound money")))))

(deftest non-admin-dismiss-leaves-the-suggestion
  (doseq [session [nil {:user-id 2}]]
    (let [id (random-uuid)
          suggestions (atom [(stored-suggestion id "Sound money"
                                                (java.time.LocalDateTime/of 2026 12 1 9 0))])
          state {:lessons (atom []) :modules (atom []) :curricula (atom [])
                 :suggestions suggestions}
          {:keys [status headers]} (full-page* (str "/learn/topic-suggestions/" id) session state
                                               (mock/request :delete (str "/learn/topic-suggestions/" id)))]
      (is (= 302 status))
      (is (str/starts-with? (get headers "Location") "/login"))
      (is (= 1 (count @suggestions))))))

(deftest foreign-origin-topic-suggestion-dismissals-are-forbidden
  (let [id (random-uuid)
        suggestions (atom [(stored-suggestion id "Sound money"
                                              (java.time.LocalDateTime/of 2026 12 1 9 0))])
        state {:lessons (atom []) :modules (atom []) :curricula (atom [])
               :suggestions suggestions}
        request (-> (mock/request :delete (str "/learn/topic-suggestions/" id))
                    (mock/header "origin" "https://evil.example"))
        {:keys [status]} (full-page* (str "/learn/topic-suggestions/" id)
                                     {:user-id 1 :admin true} state request)]
    (is (= 403 status))
    (is (= 1 (count @suggestions)))))

(defn- quiz-json
  [payload]
  (charred/write-json-str payload))

(defn- valid-quiz-payload
  []
  {:enabled true
   :questions [{:prompt "What gives an economic good its value?"
                :correctIndex 1
                :answers [{:body "Labor hours spent producing it"}
                          {:body "Marginal utility to an acting individual"}]}]})

(deftest lesson-form-renders-optional-quiz-section
  (let [{:keys [status body]} (full-page "/learn/admin/lesson/new" {:user-id 1 :admin true})]
    (is (= 200 status))
    (is (str/includes? body "id=\"quiz-section\""))
    (is (str/includes? body "Lesson Quiz"))
    (is (str/includes? body "OPTIONAL"))
    (is (str/includes? body "Quiz disabled for this lesson"))
    (is (str/includes? body "Enable to attach 1–5 multiple-choice questions (2–5 answers each) below the lesson."))
    (is (str/includes? body "Include Quiz"))
    (is (str/includes? body "name=\"quiz-json\""))
    (is (str/includes? body "&quot;quizEnabled&quot;:false"))))

(deftest create-and-edit-lesson-with-enabled-quiz
  (let [rows (atom [])
        {:keys [status]} (full-page "/learn/admin/lesson" {:user-id 1 :admin true} rows
                                    (mock/request :post "/learn/admin/lesson"
                                                  (lesson-params {:quiz-json (quiz-json (valid-quiz-payload))})))
        saved (first @rows)]
    (is (= 303 status))
    (is (false? (get-in saved [:quiz :disabled])))
    (is (= ["What gives an economic good its value?"]
           (mapv :prompt (get-in saved [:quiz :questions]))))
    (is (= [{:id nil :body "Labor hours spent producing it" :correct? false}
            {:id nil :body "Marginal utility to an acting individual" :correct? true}]
           (get-in saved [:quiz :questions 0 :answers])))
    (let [{:keys [status body]} (full-page (str "/learn/admin/lesson/" (:id saved) "/edit")
                                           {:user-id 1 :admin true} rows)]
      (is (= 200 status))
      (is (str/includes? body "&quot;quizEnabled&quot;:true"))
      (is (str/includes? body "What gives an economic good its value?"))
      (is (str/includes? body "Marginal utility to an acting individual")))))

(deftest disabled-quiz-skips-validation-and-preserves-saved-questions-on-edit
  (let [rows (atom [])
        {:keys [status]} (full-page "/learn/admin/lesson" {:user-id 1 :admin true} rows
                                    (mock/request :post "/learn/admin/lesson"
                                                  (lesson-params {:quiz-json (quiz-json {:enabled false
                                                                                         :questions [{:prompt "" :correctIndex 0 :answers []}]})})))
        saved-disabled (assoc (stored-lesson 2)
                              :quiz {:id (random-uuid)
                                     :disabled true
                                     :questions [{:id (random-uuid)
                                                  :prompt "Saved disabled question?"
                                                  :answers [{:id (random-uuid) :body "Yes" :correct? true}
                                                            {:id (random-uuid) :body "No" :correct? false}]}]})
        edit-response (full-page (str "/learn/admin/lesson/" (:id saved-disabled) "/edit")
                                 {:user-id 1 :admin true} (atom [saved-disabled]))]
    (is (= 303 status))
    (is (true? (get-in (first @rows) [:quiz :disabled])))
    (is (= 200 (:status edit-response)))
    (is (str/includes? (:body edit-response) "&quot;quizEnabled&quot;:false"))
    (is (str/includes? (:body edit-response) "Saved disabled question?"))))

(deftest invalid-enabled-quiz-returns-422-and-preserves-entries
  (doseq [[payload expected-error]
          [[{:enabled true :questions []}
            "Quiz must have 1 to 5 questions."]
           [{:enabled true
             :questions (vec (repeat 6 {:prompt "Q?" :correctIndex 0 :answers [{:body "A"} {:body "B"}]}))}
            "Quiz must have 1 to 5 questions."]
           [{:enabled true
             :questions [{:prompt "   " :correctIndex 0 :answers [{:body "A"} {:body "B"}]}]}
            "Question 1 prompt must be 1 to 500 characters."]
           [{:enabled true
             :questions [{:prompt (apply str (repeat 501 "x")) :correctIndex 0 :answers [{:body "A"} {:body "B"}]}]}
            "Question 1 prompt must be 1 to 500 characters."]
           [{:enabled true
             :questions [{:prompt "Only one?" :correctIndex 0 :answers [{:body "A"}]}]}
            "Question 1 must have 2 to 5 answers."]
           [{:enabled true
             :questions [{:prompt "Too many?" :correctIndex 0 :answers (vec (repeat 6 {:body "A"}))}]}
            "Question 1 must have 2 to 5 answers."]
           [{:enabled true
             :questions [{:prompt "Blank answer?" :correctIndex 0 :answers [{:body "A"} {:body "  "}]}]}
            "Question 1 answers must each be 1 to 300 characters."]
           [{:enabled true
             :questions [{:prompt "Long answer?" :correctIndex 0 :answers [{:body "A"} {:body (apply str (repeat 301 "y"))}]}]}
            "Question 1 answers must each be 1 to 300 characters."]
           [{:enabled true
             :questions [{:prompt "No correct?" :correctIndex 5 :answers [{:body "A"} {:body "B"}]}]}
            "Question 1 must mark exactly 1 correct answer."]]]
    (let [{:keys [status body]} (full-page "/learn/admin/lesson" {:user-id 1 :admin true} (atom [])
                                           (mock/request :post "/learn/admin/lesson"
                                                         (lesson-params {:quiz-json (quiz-json payload)})))]
      (is (= 422 status) (pr-str payload))
      (is (str/includes? body expected-error) (pr-str payload))
      (is (str/includes? body "&quot;quizEnabled&quot;:true") (pr-str payload)))))

(deftest lesson-is-free-checkbox-round-trips
  (let [rows (atom [])
        {:keys [status]} (full-page "/learn/admin/lesson" {:user-id 1 :admin true} rows
                                    (mock/request :post "/learn/admin/lesson"
                                                  (lesson-params {:is-free "true"})))
        saved (first @rows)
        edit-res (full-page (str "/learn/admin/lesson/" (:id saved) "/edit")
                            {:user-id 1 :admin true} rows)]
    (is (= 303 status))
    (is (true? (:is-free saved)))
    (is (re-find #"<input[^>]*checked=\"checked\"[^>]*id=\"lesson-is-free\"" (:body edit-res)))))

(deftest validation-error-preserves-uploaded-media-and-publish-at
  (let [thumb "http://localhost:8081/files/images/thumb.png"
        video "http://localhost:8081/files/videos/clip.mp4"
        lesson-res (full-page "/learn/admin/lesson" {:user-id 1 :admin true} (atom [])
                              (mock/request :post "/learn/admin/lesson"
                                            (lesson-params {:title ""
                                                            :thumbnail-url thumb
                                                            :video-source video
                                                            :publish-timing "scheduled"
                                                            :publish-date "2027-06-15"
                                                            :publish-hour "14:00"})))
        state {:lessons (atom []) :modules (atom []) :curricula (atom [])}
        module-res (full-page* "/learn/admin/module" {:user-id 1 :admin true} state
                               (mock/request :post "/learn/admin/module"
                                             {:title ""
                                              :summary "Summary"
                                              :content "Body"
                                              :thumbnail-url thumb}))
        curriculum-res (full-page* "/learn/admin/curriculum" {:user-id 1 :admin true} state
                                   (mock/request :post "/learn/admin/curriculum"
                                                 {:title ""
                                                  :summary "Summary"
                                                  :content "Body"
                                                  :thumbnail-url thumb}))]
    (is (= 422 (:status lesson-res)))
    (is (str/includes? (:body lesson-res) "thumb.png"))
    (is (str/includes? (:body lesson-res) "clip.mp4"))
    (is (str/includes? (:body lesson-res) "2027-06-15"))
    (is (= 422 (:status module-res)))
    (is (str/includes? (:body module-res) "thumb.png"))
    (is (= 422 (:status curriculum-res)))
    (is (str/includes? (:body curriculum-res) "thumb.png"))))

(deftest admin-studio-renders-thumbnails-and-video-key
  (let [state {:lessons (atom [(assoc (stored-lesson 1) :video-key "videos/uploaded.mp4" :video-url nil)])
               :modules (atom [{:id (random-uuid) :title "Mod 1" :summary "Summary" :topics []
                                :thumbnail-key "images/mod-thumb.png" :publish-at past :lessons []}])
               :curricula (atom [{:id (random-uuid) :title "Cur 1" :summary "Summary" :topics []
                                  :thumbnail-key "images/cur-thumb.png" :publish-at past :modules []}])}
        {:keys [status body]} (admin-get "/learn/admin" state)]
    (is (= 200 status))
    (is (str/includes? body "images/mod-thumb.png"))
    (is (str/includes? body "images/cur-thumb.png"))
    (is (str/includes? body ">Video<"))
    (is (not (str/includes? body ">Text only<")))))

(deftest module-and-curriculum-forms-have-editable-slug-fields
  (doseq [[path kind check-path]
          [["/learn/admin/module/new" "module" "/learn/admin/module/slug-check"]
           ["/learn/admin/curriculum/new" "curriculum" "/learn/admin/curriculum/slug-check"]]]
    (let [{:keys [status body]} (full-page path {:user-id 1 :admin true})]
      (is (= 200 status) path)
      (is (str/includes? body "name=\"slug\"") path)
      (is (str/includes? body "data-bind=\"slug\"") path)
      (is (str/includes? body "id=\"slug-status\"") path)
      (is (str/includes? body "data-text=\"$slugStatus\"") path)
      (is (str/includes? body check-path) path)
      (is (str/includes? body "&quot;slug&quot;:&quot;&quot;") (str kind " new slug signal"))
      (is (str/includes? body "&quot;slugEdited&quot;:false") path)
      (is (str/includes? body "&quot;slugStatus&quot;:&quot;&quot;") path)))
  (let [module-row (assoc (stored-content (random-uuid) "Sound Architecture") :slug "sound-architecture")
        curriculum-row (assoc (stored-content (random-uuid) "Liberty Protocol") :slug "liberty-protocol")
        state {:lessons (atom []) :modules (atom [module-row]) :curricula (atom [curriculum-row])}]
    (doseq [[path expected check-path]
            [[(str "/learn/admin/module/" (:id module-row) "/edit")
              "sound-architecture" "/learn/admin/module/slug-check"]
             [(str "/learn/admin/curriculum/" (:id curriculum-row) "/edit")
              "liberty-protocol" "/learn/admin/curriculum/slug-check"]]]
      (let [{:keys [status body]} (admin-get path state)]
        (is (= 200 status) path)
        (is (str/includes? body (str "&quot;slug&quot;:&quot;" expected "&quot;")) path)
        (is (str/includes? body check-path) path)))))

(deftest module-and-curriculum-slug-checks-are-per-kind
  (let [module-row (assoc (stored-content (random-uuid) "Module One") :slug "module-one")
        curriculum-row (assoc (stored-content (random-uuid) "Curriculum One") :slug "curriculum-one")
        state {:lessons (atom []) :modules (atom [module-row]) :curricula (atom [curriculum-row])
               :suggestions (atom [])}
        admin {:user-id 1 :admin true}
        check (fn [path signals]
                (-> (full-page* path admin state
                                (signal-request path signals))
                    :body
                    charred/read-json))]
    (is (= {"slug" "module-two" "slugStatus" ""}
           (check "/learn/admin/module/slug-check" {:title "Module Two"})))
    (is (= {"slug" "module-one" "slugStatus" "Already used by Module One."}
           (check "/learn/admin/module/slug-check" {:title "Module One"})))
    (is (= {"slug" "curriculum-one" "slugStatus" ""}
           (check "/learn/admin/module/slug-check" {:title "Curriculum One"})))
    (is (= {"slug" "curriculum-one" "slugStatus" "Already used by Curriculum One."}
           (check "/learn/admin/curriculum/slug-check" {:title "Curriculum One"})))
    (is (= {"slug" "module-one" "slugStatus" ""}
           (check "/learn/admin/curriculum/slug-check" {:title "Module One"})))
    (is (= {"slug" "edited-slug" "slugStatus" ""}
           (check "/learn/admin/module/slug-check"
                  {:title "Module One" :slug "edited-slug" :slugEdited true})))
    (doseq [path ["/learn/admin/module/slug-check" "/learn/admin/curriculum/slug-check"]]
      (doseq [session [nil {:user-id 2}]]
        (is (= 302 (:status (full-page* path session state
                                        (signal-request path {:title "Module One"})))))))))

(deftest saving-module-and-curriculum-rejects-invalid-and-duplicate-slugs
  (doseq [[kind path add-key]
          [[:module "/learn/admin/module" :modules]
           [:curriculum "/learn/admin/curriculum" :curricula]]]
    (let [state {:lessons (atom []) :modules (atom []) :curricula (atom [])
                 :suggestions (atom [])}]
      (doseq [[slug message]
              [["Bad Slug" "Slug must be lowercase words joined by hyphens."]
               ["admin" "Slug is reserved."]]]
        (let [{:keys [status body]} (full-page* path {:user-id 1 :admin true} state
                                                (mock/request :post path
                                                              (content-params {:slug slug})))]
          (is (= 422 status) (str kind " " slug))
          (is (str/includes? body message) (str kind " " slug))
          (is (empty? @(get state add-key)) (str kind " " slug)))
        (is (empty? @(:modules state)))
        (is (empty? @(:curricula state))))
      (let [existing (assoc (stored-content (random-uuid) "Existing")
                            :slug "shared")
            state {:lessons (atom []) :modules (atom (when (= kind :module) [existing]))
                   :curricula (atom (when (= kind :curriculum) [existing]))
                   :suggestions (atom [])}
            {:keys [status body]} (full-page* path {:user-id 1 :admin true} state
                                              (mock/request :post path
                                                            (content-params {:title "Another"
                                                                             :slug "shared"})))]
        (is (= 422 status) (str kind " duplicate"))
        (is (str/includes? body "already used by Existing") (str kind " duplicate"))
        (is (= 1 (count @(get state add-key))) (str kind " duplicate"))))))

(deftest saving-module-and-curriculum-allows-shared-slug-across-kinds-and-keeps-own-slug
  (let [state {:lessons (atom []) :modules (atom []) :curricula (atom [])
               :suggestions (atom [])}
        admin {:user-id 1 :admin true}
        module-res (full-page* "/learn/admin/module" admin state
                               (mock/request :post "/learn/admin/module"
                                             (content-params {:title "Shared Module" :slug "shared"})))
        curriculum-res (full-page* "/learn/admin/curriculum" admin state
                                   (mock/request :post "/learn/admin/curriculum"
                                                 (content-params {:title "Shared Curriculum"
                                                                  :slug "shared"})))
        module-id (:id (first @(:modules state)))]
    (is (= 303 (:status module-res)))
    (is (= 303 (:status curriculum-res)))
    (is (= "shared" (:slug (first @(:modules state)))))
    (is (= "shared" (:slug (first @(:curricula state)))))
    (let [{:keys [status]} (full-page* (str "/learn/admin/module/" module-id)
                                       admin state
                                       (mock/request :post (str "/learn/admin/module/" module-id)
                                                     (content-params {:_method "PUT"
                                                                      :title "Shared Module v2"
                                                                      :slug "shared"})))]
      (is (= 303 status))
      (is (= "Shared Module v2" (:title (first @(:modules state)))))
      (is (= "shared" (:slug (first @(:modules state))))))
    (full-page* "/learn/admin/curriculum" admin state
                (mock/request :post "/learn/admin/curriculum"
                              (content-params {:title "Second Curriculum" :slug "shared"})))
    (let [{:keys [status body]} (full-page* "/learn/admin/module" admin state
                                            (mock/request :post "/learn/admin/module"
                                                          (content-params {:title "Second Module"
                                                                           :slug "shared"})))]
      (is (= 422 status))
      (is (str/includes? body "already used by Shared Module v2.")))))

(ns galt.learn.external.routes
  (:require [clojure.string :as str]
            [galt.learn.adapters.handlers :as learn]
            [reitit.ring :as rr]
            [ring.util.http-status :as http-status]))

(defn- same-origin?
  [root-url origin]
  (or (nil? origin)
      (= (str/replace root-url #"/$" "") origin)))

(defn- wrap-same-origin
  [root-url handler]
  (fn [req]
    (if (and (not= :get (:request-method req))
             (not (same-origin? root-url (get-in req [:headers "origin"]))))
      {:status http-status/forbidden :body "Forbidden"}
      (handler req))))

(defn router
  [deps]
  (let [with-layout (:with-new-layout deps)
        with-deps-layout (partial with-layout deps)
        same-origin (partial wrap-same-origin (:galt-url deps))
        admin same-origin
        admin-page {:id :learn/admin :min-role :admin :conflicting true}]
    (rr/router
      [["/learn" {:id :learn
                  :name :learn
                  :get (with-deps-layout learn/show-learn)}]
       ["/learn/admin" (merge admin-page
                              {:name :learn/admin
                               :get (with-deps-layout learn/show-admin-studio)})]
       ["/learn/admin/lesson/new" (merge admin-page
                                         {:name :learn.admin/lesson-new
                                          :conflicting true
                                          :get (admin (with-deps-layout learn/new-lesson))})]
       ["/learn/admin/lesson/slug-check" (merge admin-page
                                                {:name :learn.admin/lesson-slug-check
                                                 :conflicting true
                                                 :get (admin (with-deps-layout learn/slug-check))})]
       ["/learn/admin/topics/search" (merge admin-page
                                              {:name :learn.admin/topics-search
                                               :conflicting true
                                               :get (admin (with-deps-layout learn/search-topics))})]
       ["/learn/admin/import" (merge admin-page
                                    {:name :learn.admin/import
                                     :conflicting true
                                     :post (admin (with-deps-layout learn/import-package))})]
       ["/learn/admin/import/staged/:token/:file" (merge admin-page
                                                         {:name :learn.admin/import-staged-file
                                                          :conflicting true
                                                          :get (admin (partial learn/staged-file deps))})]
       ["/learn/admin/import/:token/discard" (merge admin-page
                                                    {:name :learn.admin/import-discard
                                                     :conflicting true
                                                     :post (admin (partial learn/discard-import deps))})]
       ["/learn/admin/lesson" (merge admin-page
                                     {:name :learn.admin/lesson
                                      :post (admin (with-deps-layout learn/create-lesson))})]
       ["/learn/admin/lesson/:id/edit" (merge admin-page
                                              {:name :learn.admin/lesson-edit
                                               :conflicting true
                                               :get (admin (with-deps-layout learn/edit-lesson))})]
       ["/learn/admin/lesson/:id/preview" (merge admin-page
                                                 {:name :learn.admin/lesson-preview
                                                  :conflicting true
                                                  :get (admin (with-deps-layout learn/preview-lesson))})]
       ["/learn/admin/lesson/:id/publish" (merge admin-page
                                                 {:name :learn.admin/lesson-publish
                                                  :conflicting true
                                                  :post (admin (with-deps-layout learn/publish-lesson))})]
       ["/learn/admin/lesson/:id/unpublish" (merge admin-page
                                                   {:name :learn.admin/lesson-unpublish
                                                    :conflicting true
                                                    :post (admin (with-deps-layout learn/unpublish-lesson))})]
       ["/learn/admin/lesson/:id" (merge admin-page
                                         {:name :learn.admin/lesson-by-id
                                          :conflicting true
                                          :put (admin (with-deps-layout learn/update-lesson))
                                          :delete (admin (with-deps-layout learn/delete-lesson))})]
       ["/learn/admin/module/new" (merge admin-page
                                         {:name :learn.admin/module-new
                                          :conflicting true
                                          :get (admin (with-deps-layout learn/new-module))})]
       ["/learn/admin/module/slug-check" (merge admin-page
                                                {:name :learn.admin/module-slug-check
                                                 :conflicting true
                                                 :get (admin (with-deps-layout learn/module-slug-check))})]
       ["/learn/admin/module" (merge admin-page
                                     {:name :learn.admin/module
                                      :post (admin (with-deps-layout learn/create-module))})]
       ["/learn/admin/module/:id/edit" (merge admin-page
                                              {:name :learn.admin/module-edit
                                               :conflicting true
                                               :get (admin (with-deps-layout learn/edit-module))})]
       ["/learn/admin/module/:id/publish" (merge admin-page
                                                 {:name :learn.admin/module-publish
                                                  :conflicting true
                                                  :post (admin (with-deps-layout learn/publish-module))})]
       ["/learn/admin/module/:id/unpublish" (merge admin-page
                                                   {:name :learn.admin/module-unpublish
                                                    :conflicting true
                                                    :post (admin (with-deps-layout learn/unpublish-module))})]
       ["/learn/admin/module/:id" (merge admin-page
                                         {:name :learn.admin/module-by-id
                                          :conflicting true
                                          :put (admin (with-deps-layout learn/update-module))
                                          :delete (admin (with-deps-layout learn/delete-module))})]
       ["/learn/admin/curriculum/new" (merge admin-page
                                             {:name :learn.admin/curriculum-new
                                              :conflicting true
                                              :get (admin (with-deps-layout learn/new-curriculum))})]
       ["/learn/admin/curriculum/slug-check" (merge admin-page
                                                    {:name :learn.admin/curriculum-slug-check
                                                     :conflicting true
                                                     :get (admin (with-deps-layout learn/curriculum-slug-check))})]
       ["/learn/admin/curriculum" (merge admin-page
                                         {:name :learn.admin/curriculum
                                          :post (admin (with-deps-layout learn/create-curriculum))})]
       ["/learn/admin/curriculum/:id/edit" (merge admin-page
                                                  {:name :learn.admin/curriculum-edit
                                                   :conflicting true
                                                   :get (admin (with-deps-layout learn/edit-curriculum))})]
       ["/learn/admin/curriculum/:id/publish" (merge admin-page
                                                     {:name :learn.admin/curriculum-publish
                                                      :conflicting true
                                                      :post (admin (with-deps-layout learn/publish-curriculum))})]
       ["/learn/admin/curriculum/:id/unpublish" (merge admin-page
                                                       {:name :learn.admin/curriculum-unpublish
                                                        :conflicting true
                                                        :post (admin (with-deps-layout learn/unpublish-curriculum))})]
       ["/learn/admin/curriculum/:id" (merge admin-page
                                             {:name :learn.admin/curriculum-by-id
                                              :conflicting true
                                              :put (admin (with-deps-layout learn/update-curriculum))
                                              :delete (admin (with-deps-layout learn/delete-curriculum))})]
       ["/learn/topic-suggestions" {:id :learn/topic-suggestions
                                    :name :learn/topic-suggestions
                                    :conflicting true
                                    :min-role :user
                                    :post (same-origin (partial learn/suggest-topic deps))}]
       ["/learn/topic-suggestions/:id" (merge admin-page
                                              {:name :learn.admin/topic-suggestion-dismiss
                                               :conflicting true
                                               :delete (admin (partial learn/dismiss-topic-suggestion deps))})]
       ["/learn/:lesson-slug/progress/heartbeat" {:id :learn/lesson-progress-heartbeat
                                                  :name :learn/lesson-progress-heartbeat
                                                  :conflicting true
                                                  :min-role :user
                                                  :post (same-origin (partial learn/reading-heartbeat deps))}]
       ["/learn/:lesson-slug/quiz/check" {:id :learn/lesson-quiz-check
                                          :name :learn/lesson-quiz-check
                                          :conflicting true
                                          :min-role :user
                                          :post (same-origin (partial learn/check-quiz-answer deps))}]
       ["/learn/:lesson-slug/quiz/next" {:id :learn/lesson-quiz-next
                                         :name :learn/lesson-quiz-next
                                         :conflicting true
                                         :min-role :user
                                         :post (same-origin (partial learn/next-quiz-question deps))}]
       ["/learn/:lesson-slug/quiz/retake" {:id :learn/lesson-quiz-retake
                                           :name :learn/lesson-quiz-retake
                                           :conflicting true
                                           :min-role :user
                                           :post (same-origin (partial learn/retake-quiz deps))}]
       ["/learn/:lesson-slug" {:id :learn
                                            :name :learn/lesson
                                            :conflicting true
                                            :get (with-deps-layout learn/show-lesson)}]])))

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
        admin (partial wrap-same-origin (:galt-url deps))
        admin-page {:id :learn/admin :min-role :admin :conflicting true}]
    (rr/router
      [["/learn" {:id :learn
                  :name :learn
                  :get (with-deps-layout learn/show-learn)}]
       ["/learn/admin" (merge admin-page
                              {:name :learn/admin
                               :get (with-deps-layout learn/show-admin-studio)})]
       ["/learn/admin/lesson/new" (merge admin-page
                                         {:name :learn/admin/lesson-new
                                          :conflicting true
                                          :get (admin (with-deps-layout learn/new-lesson))})]
       ["/learn/admin/lesson/slug-check" (merge admin-page
                                                {:name :learn/admin/lesson-slug-check
                                                 :conflicting true
                                                 :get (admin (with-deps-layout learn/slug-check))})]
       ["/learn/admin/lesson" (merge admin-page
                                     {:name :learn/admin/lesson
                                      :post (admin (with-deps-layout learn/create-lesson))})]
       ["/learn/admin/topics-preview" (merge admin-page
                                             {:name :learn/admin/topics-preview
                                              :conflicting true
                                              :get (admin (with-deps-layout learn/topics-preview))})]
       ["/learn/admin/lesson/:id/edit" (merge admin-page
                                              {:name :learn/admin/lesson-edit
                                               :conflicting true
                                               :get (admin (with-deps-layout learn/edit-lesson))})]
       ["/learn/admin/lesson/:id/preview" (merge admin-page
                                                 {:name :learn/admin/lesson-preview
                                                  :conflicting true
                                                  :get (admin (with-deps-layout learn/preview-lesson))})]
       ["/learn/admin/lesson/:id/publish" (merge admin-page
                                                 {:name :learn/admin/lesson-publish
                                                  :conflicting true
                                                  :post (admin (with-deps-layout learn/publish-lesson))})]
       ["/learn/admin/lesson/:id/unpublish" (merge admin-page
                                                   {:name :learn/admin/lesson-unpublish
                                                    :conflicting true
                                                    :post (admin (with-deps-layout learn/unpublish-lesson))})]
       ["/learn/admin/lesson/:id" (merge admin-page
                                         {:name :learn/admin/lesson-by-id
                                          :conflicting true
                                          :put (admin (with-deps-layout learn/update-lesson))
                                          :delete (admin (with-deps-layout learn/delete-lesson))})]
       ["/learn/:module-slug/:lesson-slug" {:id :learn
                                            :name :learn/lesson
                                            :conflicting true
                                            :get (with-deps-layout learn/show-lesson)}]])))

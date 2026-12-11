(ns galt.comments.adapters.presentation-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.comments.adapters.presentation :as presentation]
   [galt.core.infrastructure.web.helpers :as web-helpers]))

(def ^:private sample-comments
  [{:id 1
    :author-name "Alice"
    :author-avatar "/files/alice.png"
    :content "Looking forward to this!"
    :created-at "2026-12-10 14:30"
    :level 0
    :datastar-modal-action "@get('/events/1/comments?action=open-modal&parent-id=1')"
    :replies [{:id 2
               :author-name "Bob"
               :author-avatar "/files/bob.png"
               :content "See you there"
               :created-at "2026-12-10 15:00"
               :level 1
               :datastar-modal-action "@get('/events/1/comments?action=open-modal&parent-id=2')"
               :replies [{:id 3
                          :author-name "Cara"
                          :author-avatar "/files/cara.png"
                          :content "Deep reply"
                          :created-at "2026-12-10 15:15"
                          :level 2
                          :datastar-modal-action "@get('/events/1/comments?action=open-modal&parent-id=3')"
                          :replies []}]}]}])

(deftest discussion-renders-form-and-reply-cap-for-signed-in-users
  (let [html (web-helpers/render-html
              (presentation/present {:add-comment-action "/events/1/comments"
                                     :return-to "/events/1"
                                     :signed-in? true
                                     :current-user-avatar "/files/me.png"
                                     :current-user-name "Me"
                                     :total-count 3
                                     :comments sample-comments}))]
    (is (str/includes? html "Discussion"))
    (is (str/includes? html "3 Comments"))
    (is (str/includes? html "Share a question or note for attendees..."))
    (is (str/includes? html "parent-id=1"))
    (is (str/includes? html "parent-id=2"))
    (is (not (str/includes? html "parent-id=3")))))

(deftest anonymous-visitors-see-login-callout-instead-of-comment-or-reply-controls
  (let [html (web-helpers/render-html
              (presentation/present {:add-comment-action "/events/1/comments"
                                     :return-to "/events/1"
                                     :login-url "/login?return_to=%2Fevents%2F1"
                                     :signed-in? false
                                     :total-count 3
                                     :comments sample-comments}))]
    (is (str/includes? html "Log in"))
    (is (str/includes? html "/login?return_to=%2Fevents%2F1"))
    (is (not (str/includes? html "Share a question or note for attendees...")))
    (is (not (str/includes? html "parent-id=1")))))

(deftest reply-modal-renders-parent-comment-and-hidden-parent-id
  (let [html (web-helpers/render-html
              (presentation/comment-form-modal {:parent-id 42
                                                :add-comment-action "/events/1/comments"
                                                :return-to "/events/1"
                                                :author-name "Alice"
                                                :author-avatar "/files/alice.png"
                                                :content "Original note"
                                                :created-at "2026-12-10 14:30"}))]
    (is (str/includes? html "Reply to Comment"))
    (is (str/includes? html "Original note"))
    (is (str/includes? html "name=\"parent-id\" type=\"hidden\" value=\"42\""))))

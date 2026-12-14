(ns galt.shared.translation-test
  (:require
    [clojure.set :as set]
    [clojure.test :refer [deftest is testing]]
    [galt.shared.translation :as translation]
    [galt.shared.translation.en :as en]
    [galt.shared.translation.es :as es]
    [galt.shared.translation.et :as et]))

(deftest dictionary-key-parity-test
  (let [en-keys (set (keys en/translations))
        es-keys (set (keys es/translations))
        et-keys (set (keys et/translations))]
    (testing "es has every key in en and no extra keys"
      (is (= #{} (set/difference en-keys es-keys))
          "Missing keys in :es dictionary")
      (is (= #{} (set/difference es-keys en-keys))
          "Extra keys in :es dictionary"))
    (testing "et has every key in en and no extra keys"
      (is (= #{} (set/difference en-keys et-keys))
          "Missing keys in :et dictionary")
      (is (= #{} (set/difference et-keys en-keys))
          "Extra keys in :et dictionary"))))

(deftest normalize-and-accept-language-test
  (is (= :es (translation/normalize-locale "es-MX")))
  (is (= :et (translation/normalize-locale "ET_ee")))
  (is (= :en (translation/normalize-locale :en)))
  (is (nil? (translation/normalize-locale "fr")))
  (is (nil? (translation/normalize-locale nil)))
  (is (= :et (translation/parse-accept-language "fr-FR,fr;q=0.9,et-EE;q=0.8,en;q=0.7")))
  (is (= :es (translation/parse-accept-language "en;q=0.5, es;q=0.9")))
  (is (nil? (translation/parse-accept-language "fr,de;q=0.8"))))

(deftest resolve-locale-precedence-test
  (is (= :et (translation/resolve-locale {:user-locale "et"
                                          :cookie-locale "es"
                                          :accept-language "en"})))
  (is (= :es (translation/resolve-locale {:user-locale nil
                                          :cookie-locale "es"
                                          :accept-language "en"})))
  (is (= :et (translation/resolve-locale {:user-locale nil
                                          :cookie-locale "fr"
                                          :accept-language "et,en;q=0.8"})))
  (is (= :en (translation/resolve-locale {:user-locale nil
                                          :cookie-locale nil
                                          :accept-language "de"}))))

(deftest translator-formatting-and-fallback-test
  (let [tr (translation/build-translator)
        inst #inst "2026-03-15T14:30:00Z"]
    (is (= "Connect" (translation/translate tr :en :nav/connect)))
    (is (= "Conectar" (translation/translate tr :es :nav/connect)))
    (is (= "Ühendu" (translation/translate tr :et :nav/connect)))
    (is (= "Connect" (translation/translate tr :fr :nav/connect)))
    (is (= "Mar 15, 2026" (translation/format-date tr :en inst)))
    (is (= "15 mar 2026" (translation/format-date tr :es inst)))
    (is (= "15. märts 2026" (translation/format-date tr :et inst)))
    (is (= "1,234.5" (translation/format-number tr :en 1234.5)))
    (is (= "1.234,5" (translation/format-number tr :es 1234.5)))
    (is (= "1 234,5" (translation/format-number tr :et 1234.5)))))

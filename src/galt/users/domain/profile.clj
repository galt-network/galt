(ns galt.users.domain.profile
  "Pure Profile field rules: a Name and a Handle."
  (:require
   [clojure.string :as str]))

(def name-min-length 3)
(def name-max-length 42)
(def handle-min-length 3)
(def handle-max-length 16)
(def handle-pattern #"[A-Za-z][A-Za-z0-9_]{2,15}")

(def handle-taken-error
  "Error key shown when another User already holds the requested Handle."
  :users/err-handle-taken)

(def handle-format-error
  "Error key shown when a Handle breaks the format or length rules."
  :users/err-handle-format)

(defn- trimmed
  [value]
  (str/trim (str value)))

(defn valid-name?
  "A Name is 3 to 42 characters after trimming."
  [name]
  (let [name (trimmed name)]
    (<= name-min-length (count name) name-max-length)))

(defn valid-handle?
  "A Handle is 3 to 16 characters after trimming, opens with an ASCII letter and
  holds only ASCII letters, digits and underscores. Stored capitalisation is kept;
  callers compare Handles with `same-handle?`."
  [handle]
  (let [handle (trimmed handle)]
    (and (<= handle-min-length (count handle) handle-max-length)
         (boolean (re-matches handle-pattern handle)))))

(defn name-error
  "The error key for an invalid Name, nil when it is valid."
  [name]
  (when-not (valid-name? name)
    :users/err-name-length))

(defn handle-error
  "The message for an invalid Handle, nil when it is valid."
  [handle]
  (when-not (valid-handle? handle)
    handle-format-error))

(defn same-handle?
  "True when two Handles name the same Handle, ignoring case and surrounding space."
  [a b]
  (and (some? a) (some? b)
       (= (str/lower-case (trimmed a)) (str/lower-case (trimmed b)))))

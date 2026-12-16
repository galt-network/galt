(ns galt.core.infrastructure.telemetry
  (:require
   [clojure.string :as str]
   [steffan-westcott.clj-otel.api.otel :as otel]
   [steffan-westcott.clj-otel.api.trace.span :as span]
   [steffan-westcott.clj-otel.context :as context]
   [steffan-westcott.clj-otel.exporter.otlp.http.logs :as otlp-http-logs]
   [steffan-westcott.clj-otel.exporter.otlp.http.trace :as otlp-http-trace]
   [steffan-westcott.clj-otel.resource.resources :as res]
   [steffan-westcott.clj-otel.sdk.otel-sdk :as sdk]
   [taoensso.telemere :as tel]
   [taoensso.telemere.open-telemetry :as otel-telemetry])
  (:import
   (io.opentelemetry.context Context)
   (io.opentelemetry.sdk.trace.samplers Sampler SamplingResult)))

(defonce ^:private active (atom nil))

(def route-modes #{:on :off :traces :logs})

(defn valid-route-mode? [mode]
  (contains? route-modes mode))

(defn logs-enabled? [mode]
  (not (contains? #{:off :traces} mode)))

(defn traces-enabled? [mode]
  (not (contains? #{:off :logs} mode)))

(defn route-sampler []
  (let [^Sampler delegate (Sampler/parentBased (Sampler/alwaysOn))]
    (reify Sampler
      (shouldSample [_ parent-context trace-id span-name span-kind attributes links]
        (if (context/get-value parent-context ::suppress-traces)
          (SamplingResult/drop)
          (.shouldSample delegate parent-context trace-id span-name span-kind attributes links)))
      (getDescription [_] "galt-route-aware-parent-based"))))

(defn with-suppressed-traces [f]
  (context/with-context! (context/assoc-value (context/dyn) ::suppress-traces true)
    (f)))

(defn route-aware-otel-handler [handler]
  (fn [signal]
    (when-not (false? (get-in signal [:ctx ::logs-enabled?]))
      (handler signal))))

(defn normalize-endpoint
  [endpoint]
  (-> (or endpoint "")
      str/trim
      (str/replace #"/v1/(?:traces|logs)/?$" "")
      (str/replace #"/+$" "")))

(defn endpoint-url
  [endpoint signal]
  (str (normalize-endpoint endpoint) "/v1/" signal))

(defn auth-header
  [auth]
  (let [auth (str/trim (or auth ""))]
    (if (re-find #"(?i)^(?:basic|bearer)\s+" auth)
      auth
      (str "Basic " auth))))

(defn stream-headers
  [auth stream]
  {"Authorization" (auth-header auth)
   "stream-name" stream})

(defn stream-name
  [env signal]
  (str "galt_" signal "_" env))

(defn enabled?
  [config]
  (and (:enabled config)
       (not (str/blank? (:endpoint config)))
       (not (str/blank? (:auth config)))))

(defn- start-sdk!
  [{:keys [endpoint auth env]}]
  (let [sdk-instance
        (sdk/init-otel-sdk!
         (str "galt-" env)
         {:resources [(res/host-resource)
                      (res/os-resource)
                      (res/process-resource {:include-command-attrs false})
                      (res/process-runtime-resource)
                      {:attributes {"deployment.environment.name" env}}]
          :tracer-provider
          {:sampler (route-sampler)
           :span-processors
           [{:exporters [(otlp-http-trace/span-exporter
                          {:endpoint (endpoint-url endpoint "traces")
                           :headers (stream-headers auth (stream-name env "traces"))})]
             :batch? true}]}
          :logger-provider
          {:log-record-processors
           [{:exporters [(otlp-http-logs/log-record-exporter
                          {:endpoint (endpoint-url endpoint "logs")
                           :headers (stream-headers auth (stream-name env "logs"))})]
             :batch? true}]}})]
    (span/set-default-tracer! nil)
    (try
      (tel/add-handler!
       :galt/otel
       (route-aware-otel-handler
         (otel-telemetry/handler:open-telemetry
          {:logger-provider (otel/get-logger-provider)}))
       {:async {:mode :dropping :buffer-size 1024 :n-threads 1}})
      (let [handle {:sdk sdk-instance}]
        (reset! active handle)
        handle)
      (catch Exception e
        (sdk/close-otel-sdk! sdk-instance)
        (throw e)))))

(declare stop!)

(defn start!
  [config]
  (when-let [previous @active]
    (stop! previous))
  (cond
    (not (:enabled config))
    nil

    (not (enabled? config))
    (do
      (tel/log! {:level :warn
                 :msg "OpenTelemetry enabled but endpoint or auth is missing; telemetry disabled"})
      nil)

    :else
    (start-sdk! config)))

(defn stop!
  [handle]
  (when (and handle (identical? handle @active))
    (reset! active nil)
    (tel/remove-handler! :galt/otel)
    (sdk/close-otel-sdk! (:sdk handle)))
  nil)

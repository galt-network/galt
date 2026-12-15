(ns galt.learn.domain.staged-import-store)

(defprotocol StagedImportStore
  (create-stage! [this user-id stage]
    "Persist stage data and file bytes privately and return the stage with :token.")
  (find-stage [this token user-id]
    "Return the active stage for the user, or nil when missing, foreign or expired.")
  (claim-stage! [this token user-id]
    "Atomically remove and return an active stage for the user, or nil.")
  (restore-stage! [this stage]
    "Put a claimed stage back so a failed save can be retried.")
  (discard-stage! [this token user-id]
    "Remove an active stage and its files.")
  (delete-stage-files! [this stage]
    "Delete the private files of a claimed or completed stage.")
  (purge-expired! [this]
    "Remove all expired stages and their files.")
  (close! [this]
    "Stop background work and purge every stage and staged file."))

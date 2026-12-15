(ns galt.learn.domain.github-client)

(defprotocol GitHubClient
  (resolve-ref [this owner repo ref]
    "Resolve a public branch, tag or commit ref to {:sha string} or {:error kind}.")
  (fetch-file [this request]
    "Fetch one public file as {:bytes bytes :size n :content-type type} or {:error kind}.
    request contains :owner, :repo, :sha, :path and :max-bytes."))

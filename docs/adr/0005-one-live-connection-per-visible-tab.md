# One live connection per visible tab

Every GALT page keeps one Server-Sent Events stream open while its tab is visible, and the app holds those streams in memory, indexed by User. That one mechanism provides presence (a User is Online while at least one such stream is open) and a channel for pushing updates (map refreshes, notifications) without polling. It costs about one socket per connection, because http-kit parks no thread on an open stream.

## Considered Options

- Polling: one request per tab per interval for data that rarely changes, and presence lags by the interval.
- WebSocket: a second protocol and its own fan-out, for no gain while Datastar already speaks SSE.
- Every open tab, hidden or not: background tabs left open for days would hold connections and keep absent Users Online, so Datastar's default of closing GET streams on hidden tabs was kept.
- A shared broker such as Redis pub/sub: pointless while one JVM serves the site and 100 simultaneous Users are the expected ceiling. The registry lives in memory, so a second JVM is the point to revisit.

## Consequences

- The stream needs a heartbeat, because proxies cut a silent response after about a minute.
- A hidden tab misses pushes and receives fresh state when it becomes visible again.
- A deployment drops every live connection; a tab that stays visible needs a fresh one.

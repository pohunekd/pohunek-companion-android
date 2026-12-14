# Architecture

Authoritative product and architecture document for Pohunek Companion Android.
Change it deliberately, in the same PR as the code that departs from it, and
say so in the PR. Owner decisions recorded here date from 2026-10-22.

## Product

A native Android client (Kotlin, Jetpack Compose) for remote Pohunek daemons.
It does the same job as the desktop companion
([pohunekd/pohunek-companion](https://github.com/pohunekd/pohunek-companion)):

- a session list with live state;
- a "Needs you" section;
- groups and filters;
- session actions and a new-session flow;
- the assistant;
- multiple hosts.

On top of that it has an **embedded terminal** that attaches to a session and
controls it. The desktop companion lists an embedded terminal as a non-goal;
here it is a goal.

Nothing runs on the phone except this app and the official NetBird app.

Non-goals: a local daemon, a tray, a desktop entry, a setup or install screen,
Open folder, iOS (out of scope for now).

## Platform

- applicationId `dev.pohunek.companion`.
- minSdk 33 (Android 13).
- compileSdk and targetSdk: the latest stable release at M1.
- Local network permission (Android 17, API 37): the platform drops a socket to an address it counts as local
  (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`, `100.64.0.0/10`, link-local, multicast) unless the app holds
  `ACCESS_LOCAL_NETWORK`; the drop is enforced whatever the target SDK, so the permission is declared and the
  Hosts screen asks for it once while it is missing. The check covers every host, because the NetBird overlay
  address is in `100.64.0.0/10` too. A connect failure while the grant is missing is reported as
  `local_network_blocked` instead of a bare timeout: the packets never left the phone, so the app names the
  phone-side cause rather than blaming the host. Below API 37 the permission does not exist and nothing is
  asked (`LocalNetworkPermission.enforced`).

## Protocol boundary

The app speaks the Pohunek public protocol only, pinned to one Pohunek tag:
`v0.46.0` today. The desktop companion is on its own schedule and does not set
the tag. The app follows the oldest release whose protocol window it speaks, so
a host that upgrades to that release or newer keeps working; the pin moves when
a Pohunek release changes the protocol version, and the toolchain image and
`scripts/ui-agent` run the same tag so every feature is verified against it. The
image also keeps two older releases, for the hosts the app must handle without
being pinned to them: v0.35.2, the protocol-4 host it refuses, and v0.45.0, the
last release whose daemon advertises no `subscribe_heartbeat`, so the probe and
re-seed paths a heartbeat host never takes stay verifiable (`ui-agent start
--showcase --legacy-host2` and `--old-host2`).

- Attention isolation: on a host that reports `session_attention_isolation_supported`
  (read with `host.inspect {skip_runtime_probes: true}` on every seed), a session below a
  parent that carries `pohunek.attention.children=isolate` in its `spawned_by` chain is
  never lifted into Needs you and never counted in it; it keeps its own state on its row.
  The rule is `isolatingAncestor` in `:core:domain`, and the M4 notification work must use
  the same rule.
- Transport: newline-delimited JSON over TCP on the overlay.
- Version: the request envelope advertises `v:{5,5}`, the single-version window
  of Pohunek 0.46. There are no adapters for older protocols; a
  `daemon/version_mismatch` answer is shown clearly.
- State: seed with `session.list` and `notification.list`, then keep current
  with one `subscribe` connection. `session.list` is read page by page (`limit` and
  `cursor`, page size `list_page_size`, halved while the daemon reports
  `session_list_too_large`, and one walk bounded by `list_walk_max_items` and
  `list_walk_max_bytes`); a daemon that predates paging ignores both fields and its
  whole-list answer is taken as the current set, under the same bounds. Re-seed on every reconnect,
  periodically, and at once after a `subscription_lagged` event, which tells that
  the daemon dropped events this client read too slowly.
- Owner state: the store derives, per session, one of Needs owner, Working, Idle,
  Runtime problem, Ended, and No agent state, with the rules of the desktop's
  `owner_state.rs`, plus Turn failed as the row state only (below). `agent_state`, `subagent_state` and `background_state` apply only
  when the event's runtime matches the snapshot and its revision is newer for the same
  (epoch, runtime); the attention set holds the unread or read `agent_blocked` and
  `approval_required` records that the seed lists (`notification.list` per kind, paged
  by `notification_page_size`, halved on `notification_list_too_large`) and the
  `notification_*` events keep current. A session idle without running work becomes Idle
  after `idle_threshold_secs`; the live loop wakes at that deadline, so no event is needed.
  A session whose last turn ended on a provider error carries `agent_error` (`class`, `at_ms`;
  the class is the closed set `credential`, `rate_limit`, `overloaded`, `other` or `unknown`, and
  a class this client does not model reads as unknown and is never sent back) and shows `Turn
  failed` on its row, while the daemon's own `activity` stays `idle` and the details screen names
  the class and the time. The rule is `showsTurnError` in `:core:domain`: a wait for the owner, an
  ended session and a runtime problem rank higher, so a failed turn never lifts a session into
  Needs you, and it is not a state chip either, so a failed row keeps its section, group and chip
  counts (whether a failed turn notifies is #346's decision, not this rule's). The daemon states
  the condition on the event that reports it and drops it on the next `working` edge, so this
  client keeps it until that edge and not only while an event repeats it.
- Store lifetime (departs from the desktop on purpose): the desktop builds a new store per connection. Here the registry keeps one
  store per followed route across reconnects, loop restarts and foreground returns, and drops it when the route is no longer
  followed. A seed on a new connection reconciles into it like a re-seed: idle clocks and activity baselines of unchanged sessions
  stay, a session on a different worker instance or runtime generation starts its idle clock again, and a list equal to the last
  one published is not published again. `idle_threshold_secs` is read from the configuration in force each time a loop starts.
- Last known sessions (departs from the desktop on purpose; decided on #160): the list of each configured host is written to
  `last_sessions.json` (app-private files, `AtomicFile`) whenever the host publishes a changed list, and the entry is dropped when the
  host is no longer configured. Discovered peers are not stored. The file is excluded from cloud backup and device transfer
  (`data_extraction_rules.xml` excludes the whole `file` domain; `allowBackup` is off). After a cold start the host's feed holds the
  stored rows as `lastKnown`, separate from `sessions`: the rows are shown dimmed (link `Connecting`), are not under the grace rule,
  never count in Needs you, and offer no daemon action (like the rows of an unreachable host they can still be rearranged, which is client-side layout), until the host's first seed replaces them. If the host does not answer the link is
  `Down` at once, with the unreachable text. A file that cannot be read or parsed is ignored, logged as `last_sessions.unreadable`
  (no content), and replaced by the next published list. Log lines about the file carry a host key and an error code only.
- Liveness (departs from the desktop on purpose): the desktop keeps its store
  when a periodic re-seed fails and has no heartbeat, which on a phone leaves a
  frozen list that looks live. Here the subscription itself says whether it is
  alive, and a periodic re-seed adds a check. On a daemon that advertises
  `subscribe_heartbeat` in `host.inspect` (v0.46.0 and later) the client asks
  `subscribe` for `heartbeat_ms` — `subscribe_heartbeat_ms` (default 10 s),
  clamped to the daemon's advertised `min_ms..max_ms`, and an advertised range
  that cannot be honoured (below one millisecond or inverted) counts as no
  capability, so a broken range never costs the connection — and the daemon sends a
  `heartbeat` whenever the stream was quiet for that long. A silence longer than
  the accepted interval plus `liveness_timeout_ms` ends the connection, no
  `daemon.health` probe runs (it would only open a second socket per host), and
  the re-seed suspicion below is not needed either: the heartbeat covers exactly
  that case. The capability is read on the subscription connection before it
  subscribes, so a host without it costs no extra connection and is subscribed
  with `params: null`. There a `daemon.health` probe (own connection, every
  `liveness_interval_ms`, bounded by `liveness_timeout_ms`) and a periodic
  re-seed are the checks, and `liveness_failures` (default 2) failed checks in a
  row end the connection; the loop then reconnects with backoff. A failed check
  is logged (`live.probe_failed`, `live.reseed_failed`, with the count and the
  error code), the next probe or re-seed follows after `liveness_retry_ms`
  (default 2 s), and a successful probe or re-seed resets the count. A broken
  subscription stream still ends the connection at once, with or without a
  heartbeat. Without a heartbeat a dead path is noticed within
  `liveness_interval_ms + liveness_failures × liveness_timeout_ms + (liveness_failures − 1) × liveness_retry_ms` (22 s by
  default). The probe detects a dead network path; it does not look at the
  subscription socket itself, and the daemon does not answer requests on a
  subscribed connection. A subscription that died while new connections still
  work is noticed by the periodic re-seed instead: a re-seed that changes the
  store with no buffered event to explain it (`live.reseed_corrected`) makes the
  connection suspect, and it ends if no event arrives within `liveness_retry_ms`.
  An event still in flight on a healthy stream arrives in that window and clears
  the suspicion. A dead socket is thus replaced within
  `reseed_interval_secs + liveness_retry_ms` of the first change it missed, and
  within `subscribe_heartbeat_ms + liveness_timeout_ms` where the host sends a
  heartbeat.
- Backoff reset (departs from the desktop on purpose): the desktop resets the failure count only after a connection held
  `reconnect_max`, so on a link that drops briefly every half minute the wait ratchets to the cap while the rows stay dimmed. Here a
  connection that was seeded and held at least `backoff_reset_ms` (default 5 s, never above `reconnect_max_ms`) resets it; failed
  attempts in a row, and connections that drop sooner, still double the wait up to `reconnect_max_ms`.
- Network events (departs from the desktop on purpose): while the loops run, a `ConnectivityManager` network callback (a request
  with `NET_CAPABILITY_INTERNET` and without `NOT_VPN`, so a physical network and a VPN network such as NetBird's both match) reports a
  network that becomes `VALIDATED`. Every loop that is waiting out a backoff then attempts at once, one attempt per event; a connected
  loop or one mid-attempt ignores it, no re-seed runs, and the failure count is kept. The callback is unregistered with the loops.
- Lifecycle: the live loops have one owner for the process, and they run once a configuration was
  accepted (`RuntimeConfig`) and while the app is visible (`ProcessLifecycleOwner` started) or
  background monitoring is on (a Settings switch, off by default,
  shown only outside demo mode and disabled until a host is configured while it is off; a switch that is
  already on stays usable, so monitoring can be turned off). When they stop, their sockets
  close; a new start reconnects and re-seeds at once, and the hosts keep looking connected for
  `unreachable_grace_ms` meanwhile, so a quick app switch is invisible in the session list, the
  needs-you records and the monitoring notification (#429): the notification counts a host in the
  grace as reachable and reports it unreachable only once the grace has passed. A mode change restarts the loops the same way, so with monitoring on an app
  switch is one reconnect and one re-seed per host (the background intervals bullet below). The rule
  is `liveLoopsMode` in `:core:domain`.
- Background intervals (departs from the desktop on purpose): a loop that runs only because background monitoring is on is a background loop
  and runs with its own intervals — `background_reseed_interval_secs` (900 s), `background_discover_interval_secs` (900 s),
  `background_probe_interval_ms` (120 s) and `background_heartbeat_ms` (30 s) — so the phone does little network work while nothing is on
  screen. Which mode applies is `liveLoopsMode` in `:core:domain` (visible wins over monitoring, an unaccepted configuration runs nothing),
  the intervals of each mode are `LiveIntervals` in `:core:data`, resolved by `LiveConfig.intervalsFor`, and a mode change restarts the loops:
  returning to the foreground therefore reconnects and re-seeds once and negotiates the foreground heartbeat again, and the background
  negotiates its own. On a host that sends a heartbeat the background cost is that heartbeat on the existing stream — no probe connection and
  no re-seed except the 900 s one; on a host without the capability the background probe and re-seed intervals apply to the unchanged probe
  and re-seed path. The bounds above follow the background intervals: a heartbeat host is noticed within the negotiated
  `background_heartbeat_ms + liveness_timeout_ms` of a missed change, a host without the capability within
  `background_reseed_interval_secs + liveness_retry_ms` of one and, for a dead path, within
  `background_probe_interval_ms + liveness_failures × liveness_timeout_ms + (liveness_failures − 1) × liveness_retry_ms`. `host.discover`
  follows the mode as well: every connected configured host is asked every `discover_interval_secs` while a screen is visible and every
  `background_discover_interval_secs` (900 s) in the background, so the background traffic is the heartbeat plus one discovery round per
  connected host per 900 s. The foreground intervals and their behaviour are untouched. Measured on the isolated emulator against a v0.46.0
  daemon, over a 62 minute window and a 69 minute window normalised to an hour (the snapshots and the table are on #357,
  the counters are the ones `scripts/ui-agent stats` prints: per host from its bridge, plus the app's own process totals): the background
  intervals cost 120 relayed chunks and 3.4 KB per host per hour, against 360 chunks
  and 10.1 KB when the background runs today's foreground values, and they cut what the app reads from 1.2 MB/h to 179 KB/h per host, because
  the old background paid a full `list` re-seed per host per minute and the background pays one per 900 s. Both measurements were taken while
  `host.discover` still ran on the foreground interval, so the background figures fall further by the discovery rounds they include (#427).
- Background monitoring: with the switch on, `SessionMonitorService` holds the process in the
  foreground with type `dataSync` (declared in the manifest with its permission; the service is not
  exported and never runs on the demo graph), so the loops keep running with the app closed. The
  service runs no loop and owns no protocol client: it reads the same `HostRegistry` the list reads.
  It is started only while the app is visible and a configuration was accepted, which needs no
  background-start exemption, and it is `START_STICKY`. A sticky start in a process whose settings
  cannot be read stops the service again, so it never runs a consumer of that configuration. Its one
  notification is on a low-importance channel without sound and says how many
  hosts are monitored and how many are reachable, or that no host is reachable while the overlay is
  down; its Stop action turns the switch off. Android 14 and later let the owner swipe the
  notification away, and the service keeps running. A start the system refuses is logged and
  recorded as a pause, with the switch left on because it is the owner's intent and with the reason shown in
  Settings as paused by the system; it is retried once the app was hidden and visible again, so a refusal
  cannot loop, and it never crashes the app. A missing notification permission does not stop the service,
  because the platform only hides its notifications. A process the system kills ends the service
  without a callback: the reason is read from `ApplicationExitInfo`
  at the next start (`monitoring.exit_reason`), and the service starts again from the switch. Android 15
  ends a `dataSync` service at its daily time limit (six hours in twenty-four) and
  calls `Service.onTimeout`: the service then records the pause (`MonitoringRun`, process-wide), stops the
  live loops so their sockets close instead of being cut off, marks the needs-you notifications as
  possibly out of date, posts one notification that says monitoring is paused and how to resume it, and
  calls `stopSelf` inside the seconds the platform allows, so the app is not killed for not stopping. A
  paused monitoring shows in Settings as paused by the system with the time it happened and why, while the switch
  stays on, because that is the owner's intent. Opening the app refills the limit, so the visible app starts the
  service again; the service clears the pause and drops the paused notification when it runs, so a start the
  system still refuses keeps both and the pause is never claimed resolved while nothing monitors. Turning the
  switch off (or the demo starting, or the configuration becoming invalid) clears the pause with the
  notification, so no state outlives what it describes. The limit is the system's and nothing of it survives
  the process.
- Needs-you notifications: while the service runs, each session the Needs-you section holds has one
  notification on its own high-importance channel (sound and vibration from the channel), in one group
  whose summary counts the waits; the title of the service notification counts them as well. The
  trigger is the section's own listing, `partitionNeedsYou(...).needsYou`, so attention isolation is
  the same rule as on the row and no raw record is read a second time. What to do is one pure rule,
  `needsYouChanges` in `:core:domain`: it takes the rendered listing, what the phone shows now and the
  hosts that are not connected, and returns post, update and cancel actions keyed by
  `(route, session id)`. A session that enters the listing posts once; a wait is identified by the
  session key and its `waitingSince`, so a re-seed, a reconnect, a restarted process or a host that was
  away never alerts again for a wait the owner was told about, while a later `waitingSince` posts
  again. A session that leaves the listing while its host is connected loses its notification; a host
  that is not connected keeps its notifications untouched until the first pass after the reconnect,
  and a dismissed notification it held is kept as told, so the reconnected host does not alert for it
  either. What is posted is read back from the notification manager, so a restarted service reconciles
  instead of alerting again, and a new run of the monitor forgets what the stopped service cleared. The
  terminal destination marks the session it shows (`OpenTerminal`), so the session the owner is looking
  at is not posted; when the owner leaves that terminal the notification comes back silently, because
  the wait was already announced. Only an action that announces a wait drops the standing notification
  first, since `FLAG_ONLY_ALERT_ONCE` would otherwise silence a later wait of the same session. The texts come from facts the list shows, never from
  the daemon record's `title` or `body`: the display name as the title and the host plus "needs you" as
  the text, sanitized and cut to `notification_text_max_chars`. The notification and its group summary
  are public, so the lock screen shows the same content as the shade; Android shows a public notification in full even where the
  device hides sensitive content, so that setting does not redact these, while the system's other lock-screen controls (hiding
  notifications on the lock screen) still apply. The app adds no setting of its own for quiet hours or per-host rules.
  The channels are one per kind of wait (#355), all high importance with sound, in one group "Sessions" and
  named by kind: permission prompt (which includes every `approval_required` record), question, sign-in and
  other (unspecified or a kind this build does not know). The kind comes from the session's `blocked_kind`, so
  the channel follows what the daemon reported while the session is blocked. A wait whose kind changes moves to the
  new channel silently, since the owner was told about it already, unless the channel it moves to alerts louder
  than the one it left: a wait that turns into a kind the owner did turn up rings once. The notifications of the single #353 channel
  move to the kind channels silently on the first pass after the upgrade, and that channel is deleted once no
  notification of it is left; a per-channel setting the owner made is the only thing the change can lose. The
  group summary counts waits of several kinds, so it posts on the loudest channel among them: it never alerts, and
  silencing one kind does not hide the count while a louder kind waits. Settings
  shows a Notifications entry under the monitoring switch that says whether notifications are allowed and opens
  the system notification settings, where the channels can be silenced per kind. The separate low-importance
  channel of the monitoring service itself is unchanged. A tap on
  one of the notifications opens that session's terminal
  (#354): the content intent is explicit and immutable and carries only the host
  route and the session id, never a name or a text; the summary's tap, which stands for several
  sessions, says only that it opens the list. `MainActivity` (`singleTop`) reads the extras of the
  intent it starts or resumes with, and takes them out of it once read, so a recreation of the same
  intent (a rotation, or the system restarting the activity) opens nothing while a tap for a process
  the system had killed is still read. The extras are untrusted input: `NotificationTarget`
  (`:core:domain`) accepts them only for a route the app knows and an id that could be a session id,
  and the tapped host's live list then says whether that session still exists. A tapped session opens
  above the session list, replacing an open terminal or form rather than stacking on it, so Back
  returns to the list; a session the connected host no longer lists opens the list with a short note,
  and extras that name nothing open the list alone. A tap on the summary opens the list. A process
  that just started reads its hosts and waits for the host's first answer, both bounded, and then
  opens the terminal, which says by itself what is wrong with a host that does not
  answer. Settings asks for the notification permission with the reason shown first; a refusal leaves
  monitoring on, and the Notifications entry then says that notifications are off and opens the system
  settings.
- Lost-host notifications: while the service runs, one notification stands for each followed host that
  background monitoring has not reached for `lost_host_threshold_secs` or longer, in the group "Sessions" on
  a channel of its own that is created at importance NONE: nothing is shown until the owner turns it on in the
  system's channel settings (#417). Reachability is the session list's own rule, `HostFeed.link` under
  `unreachable_grace_ms`, so a reconnect the list still shows as connected is no outage, and the feeds are the
  live loops of the same service, so nothing polls a daemon for it. What to do is one pure rule,
  `lostHostChanges` in `:core:domain`: one notification per host and outage, removed as soon as the host is
  reachable again or is not followed any more, and none for a host the app has not reached since it started,
  because nothing is known about a connection that was never there. A host that comes back and drops again is a
  new outage and posts again, and a notification the owner dismissed is kept as told, so one outage never alerts
  twice; a host the session list now calls something else is posted once more, which replaces the same
  notification without a sound. A pass does nothing before the configured hosts are known, and a host without a
  list from this run of the app, or one whose loop stopped reporting how it stands, keeps whatever the owner was
  told, so a process that just started neither posts nor drops a notification. Nothing is posted while the owner
  has the channel off or has not let the app notify, and such a host is not recorded as told, so the first pass
  after either is on posts what is still down; a channel keeps the importance it was created with, so a later
  start of the service never undoes the owner's choice. The notification is quiet, names the host as the session
  list does and says how long monitoring has not reached it; a tap opens the app, whose list and Hosts screen say
  why. Stopping monitoring, and its pause at the system's daily time limit, removes these notifications, because
  nothing watches the hosts then.
- Attach: `session.attach` returns a one-shot `stream_id` (10 s TTL). A second
  TCP connection sends `{"attach":"<id>"}\n` and from then on carries raw PTY
  bytes: the snapshot repaint arrives first, and the bytes are never assumed to
  be UTF-8. `session.resize` and `session.detach` go over the control
  connection, not the attach connection. A resize carries the attach stream id,
  so a stream the daemon does not consider the owner is refused with
  `not_attach_owner` and leaves the PTY at the owner's size; the terminal shows
  that as a view-only banner naming the owner (`attach_ownership` from
  `session.inspect`), not as a failure. The role comes from `session.attach`'s
  `is_owner`; an owner that disconnects keeps it for `attach_owner_grace` (30 s)
  and the daemon then promotes the next client. The terminal learns the role from
  the answer to its attributed resize: the owner's is accepted, a viewer's is
  refused, so while the terminal is marked a viewer it repeats its resize for the
  current geometry every `attach_viewer_probe_interval_ms` and clears the banner
  on the first accepted one, which is the promotion it cannot be told about
  otherwise (`session.inspect`'s `attach_ownership` carries no stream id to
  recognise itself by). A refused probe changes nothing, so a session the phone
  only views keeps the owner's PTY size. The attach is idle most of the time, so
  a connection that died without FIN or RST would show a frozen screen: while
  attached, a `daemon.health` probe on the control connection runs every
  `attach_liveness_interval_ms` and must answer within `attach_liveness_timeout_ms`, else the
  attach fails with a typed liveness error (at most the sum of both after the
  connection died).
- Re-attach: a failed or broken attachment is redone whole (`session.attach`,
  then the prelude, because the stream id is one-shot) with a doubling wait
  (`reattach_initial_ms` up to `reattach_max_ms`), the terminal is reset and
  repainted from the snapshot, and input typed meanwhile is discarded. Retrying
  ends with a final error when the daemon reports the session not found, not
  running, external, or its runtime lost (`session.resume` is the recovery for
  those), when the route or protocol version is unusable, or after
  `reattach_give_up_ms` without an attachment.
- Session actions: Stop and Remove each open a connection of their own (`session.stop`, `session.remove`, and
  `session.remove_accepting_unconfirmed` only after the owner confirmed that one call), whose request timeout is
  `session_action_timeout_ms`; a removal waits for the daemon to end processes and delete a checkout. Offers follow the desktop's
  `offer_stop` and `offer_remove`. Nothing is updated optimistically: the row changes when the daemon's `session_stopped` or
  `session_removed` event arrives. A timeout or a connection that broke after the request left is reported as an unknown outcome.
- New session: `NewSessions` reads a host's offer over a connection of its own (`project.list`, paged by `list_page_size` the way
  `session.list` is and shown at once, then
  `host.inspect` for the agents; an agent is launchable when `available` and `supported != false`) and starts a session with exactly one
  `session.new` over another, whose request timeout is `create_timeout_ms` (the cols and rows are `new_session_cols` and `new_session_rows`).
  `session.new` has no idempotency key, so the request is never resent: only a failure to open the connection proves it did not leave,
  a daemon error whose code the daemon documents as raised before anything is recorded is a refusal and leaves the form editable, any
  other daemon error (the daemon can fail after it recorded the session) and any other failure after the request left is unconfirmed.
  Every `session.new` carries a launch key of its own, `{"launch": "<32 lowercase hex>"}` in the request's `metadata`, so an
  unconfirmed outcome is resolved instead of guessing: the app asks `session.list` for the key (`metadata_eq launch=<key>`, following
  the pages) until a session carries it or the lookup window ends, and the form then says whether the session exists — created as
  `<id>`, which keeps Create disabled — or was not created, which makes the form editable again; a daemon error that may have followed
  the recording is resolved the same way and its text is kept next to the verdict. The window is bounded because a
  create in progress is listed only once the daemon records it: `launch_lookup_timeout_ms` is its length and
  `launch_lookup_interval_ms` the wait between two tries; the tries are scheduled from the start of the window, so a slow answer does
  not push it out and jumps to the deadline try, which always asks on the deadline. A lookup that cannot answer
  (the daemon is unreachable, or every try failed) leaves the outcome unknown and keeps Create disabled, so nothing is resent. The key
  is never logged next to a name or a prompt: the log carries the session id and the error code only. A reply whose
  `applied_input` is not true after a prompt was sent leaves the session and disables Create too. A session started from a row's
  "New session here" is created in that row's group: the form resolves the row's group id to its name from the layout and, for a
  group other than Inbox, sends `{"companion.group": "<name>"}` as the `metadata` of the `session.new`, so every client sees the
  session in the group and the phone keeps no pending placement of its own. An unknown group id (deleted since), Inbox, or a name
  that is not a valid group value sends no metadata, and the session starts unplaced. A fork needs no handling: the daemon
  copies the source's metadata, so a fork lands in its parent's group.
  Templates are the selected project's actions with provider `none` (`project.actions`, read when the host and project are known, over a
  connection of its own); choosing one reads its recipe (`project.action`) and fills agent and prompt, and its `branch` and `base_branch`
  go into the request. A prompt containing `${` (only static templates are supported), a recipe that cannot be read, or an agent the host
  cannot launch leaves the form on Blank with the reason shown. A Blank session may carry a branch and a base branch (Advanced); a branch
  or base branch is blocked when `host.inspect` reports no `git_available` or no `worktree_supported`, and a base branch without a branch
  is blocked because the daemon refuses it (`session.new base_branch requires branch`). The daemon's errors for a bad branch (`invalid_branch`,
  `worktree_*`, `not_a_git_repo`) are not documented as raised before anything is recorded, so they stay unconfirmed outcomes.
- Wire fixtures come from two sources: Pohunek `sdk/ts/protocol/fixtures` at the
  pinned tag (`protocol/src/test/resources/fixtures/`), and, where that
  directory has no fixture for a method or event the app uses, captures from
  the isolated `pohunekd` of the same tag that `scripts/ui-agent` runs
  (`protocol/src/test/resources/captured/`, with the capture command and the
  list of payloads built from captured ones in its README).
- Events: a `subscribe` line is decoded into a sealed `DaemonEvent`; an event
  name the app does not model decodes to `Unknown` and is ignored, so a daemon
  that adds events never breaks the stream.
- Enums: a daemon enum value the app does not model decodes to the enum's
  `Unknown` member, so a newer daemon cannot fail the message (a whole
  `session.list`, a snapshot event) that carries it. `Unknown` is never sent and
  never read as a known state: it is not idle, not ended, not attachable-refused.

## App data and configuration

- **Tunables** live in `app/src/main/res/values/config.xml`: each key is an
  integer default with a `<key>_help` string next to it. The rules (minimum,
  upper bound, a longest wait not below the first) are pure logic in
  `:core:domain` (`Tunable`, `checkOverrides`) and are shared by the start-up
  check and the Settings form. An invalid default shows a configuration error
  screen that names the key. A new key is added to the file, to `Tunable` and to
  `TunableResources`.
- **Overrides** are the values the owner changed on the Settings screen, stored
  in `settings.json` (only values that differ from the default, so a changed
  default still reaches the rest). `RuntimeConfig` merges them over the defaults
  and consumers read the value in force when they use it. Save checks the whole
  set, writes it and restarts the live loops when a value a running loop captured
  at its start changed, so that change applies at once to the connections; a
  value the loops read each round reaches them at their next round, and attach
  settings apply to the next terminal opened. Overrides that stop validating, or
  an unreadable file, show the configuration error screen with an action that
  discards them. Nothing that reads the values in force runs before a
  configuration was accepted: the live loops and the monitoring service wait for
  it, so an unreadable file shows that screen instead of ending the process in a
  loop.
- **App data** (hosts, layout, settings and recent projects) is JSON written with
  kotlinx-serialization through `AtomicFile` in the app's files directory. An
  unreadable file is shown as an error and never overwritten.
- **Recent projects** (`recent_projects.json`, `{"version":1,"views":{"<view id>":["<project label>", ...]}}`) are the phone's own
  state, never shared with the desktop or sent anywhere, and not part of `layout.json`. Choosing a project in the picker moves its label
  to the front of that view's list (clearing, All projects and No project change nothing); every list is cut to `recent_projects_size`
  (default 3, 0 turns the section off) on each write. The picker lists the recent labels that some project row still has, above the
  A to Z rows, while its query is empty. A file that cannot be read is logged once (`recent_projects.unreadable`, reason only), kept as it
  is and never overwritten: the picker then has no recent section.
- **Layout** (`layout.json`, schema version 2: the desktop's layout schema with its field names, plus `migrated_hosts`; a version-1 file loads as unmigrated and an older build shows a version-2 file as invalid and keeps it) holds the owner's groups, the
  placement of each session by `(route, session id)` and the collapsed state. Group membership is shared with the desktop
  companion through the session metadata key `companion.group`, whose value is the group's display name; group order, session
  order, collapse, views and filters stay on the phone and never go into metadata. A value is trimmed and is unusable (treated as
  absent, one warn line with route, session id and reason, never the value) when it is empty, longer than `group_name_max_bytes`
  UTF-8 bytes or holds a control or bidirectional-format character (`GroupKey.kt`). Names merge ignoring case across all sessions of all hosts
  and `Inbox` means Inbox. A session is placed by, in order: its local manual placement in `layout.json` (a move of a session that
  cannot carry the key); else a usable key; else Inbox. A manual placement wins over a key that another client placed: the key moves
  nothing and appends no learned group, so the owner's move is not undone and the group the key names neither takes the session back nor
  reappears as a learned one, and that holds while the key is there. A key that names the item's group confirms the placement and clears
  the item's `manual` flag (a migration write settles a placement that way); from then the key is the record, so a key that another client
  removes sends the session to Inbox rather than back to a stale local group. A key naming a group the phone lacks appends a learned group
  (`"origin": "learned"` in the file, absent for created groups); a learned group with no member is dropped once every host has sent a
  list, a created group stays until the owner deletes it. A session arriving in a group goes to its end. `Layout.applyGroupValues`
  does this on plain values after each reconcile, and the next `session_updated` or re-seed corrects the placement, since the
  list queues a host's list again whenever its ids, group values or external flags change. The layout lives in a process-wide `LayoutRepository`: every list a connected host sends is reconciled into it for that host
  only (new sessions join the end of Inbox, that host's missing ones leave), and it is saved only when its content
  changed. A host that is connecting or down never prunes, and neither does one that discovery no longer lists: only removing a
  configured host on the Hosts screen drops that route's placements and its `migrated_hosts` record, so a route added again
  starts clean. The removal is one file write: `hosts.json` loses the host and lists the route as removed in the same atomic write,
  so a process that stops before the layout is pruned cannot leave the removal half done. The next layout load seeds its set of
  removed routes from that list, drops what they left in the file and saves it. The removal holds until the route is configured
  again, whose write drops the marker: meanwhile a list or a migration of the route that was on its way changes nothing, so nothing
  the owner dropped comes back. A file that cannot be read or is invalid is shown
  as an error above the list and kept as it is; the app then runs with an unsaved Inbox-only layout. A chip row selects the
  view the list shows, stored in the file: My groups (the owner's groups, editable), By state, By project and By Work item. The
  last three
  are read-only regroupings of the same sessions (ported from desktop `view.rs`) that keep the My groups order inside a
  section and keep Needs you first; their collapsed sections are stored per view in `collapsed_sections` and ids no
  section has any more are dropped once every host has sent a list. A By state session that waits for the owner on a host
  that is not connected is not in Needs you, so it is shown in a trailing "Waiting (host not connected)" section. The owner creates, renames and
  deletes groups (a deletion has no confirmation and moves the sessions to the end of Inbox in their order; Inbox has
  neither) and moves a session to the end of a group from its action sheet, also into a new group. Create, reorder and
  collapse stay local. Reordering is a long press on a session row or a group header of My groups, dragged to a drop
  indicator (a session lands before or after a row or at the end of a group, a group before or after another group), or
  "Move up" / "Move down" in the row and group sheets for the same moves without a drag. The rest write `companion.group` with `session.set_metadata` (a merge patch, one call per session, from
  `SessionCommands.setGroup`; the daemon applies it under its sessions lock, so the last write wins per key) and change the
  layout only once the daemon holds the value, so there is no optimistic membership change: a move writes the group's name
  (`Inbox` for Inbox) and then places the row; a rename writes the new name to every member session (the sessions whose key
  names the group plus the group's local placements) and renames the group here only when every write that could be made
  succeeded; a delete writes `Inbox` to every member and removes the group here under the same condition. A member on a host
  that is not connected is not written and counts as not updated; a failed or refused write leaves that session where it is,
  and the owner sees one banner (`SessionList.groupNote`): how many of how many sessions were not updated, and the first
  failure's host and reason. Repeating the rename or delete writes only to the sessions that still carry the old name; a
  member that already got the new name shows under a learned group of that name, which the rename merges into the renamed
  group (a created group of that name refuses it). There is no retry queue. A name is written only when it is trimmed,
  non-empty, at most `group_name_max_bytes` UTF-8 bytes and free of control and bidirectional-format characters, and the same
  rules refuse a group name in the dialog. A session that cannot carry the key (`external`, or refused with
  `session_external_read_only`, a runtime that is not launchable on its host, or `method_not_found` from an older daemon)
  gets no write (an external session is never sent one); it keeps its local placement and is added to the in-memory
  `LayoutRepository.notShared` set. The list marks such a session, and every external one, with an "Only on this phone" label
  next to the Work badge (read by TalkBack as "This session's group is kept only on this phone") and the details screen shows a
  "Group: only on this phone" line; a session leaves the set and loses both when a usable key names its own group, so the key is the
  record, or when it goes from its host's list, while a key that its local placement overrules leaves the mark in place. The manual placements already in `layout.json` are migrated once per host route, after
  that host's first full list: each manual item whose session is listed, not external and without any `companion.group` key
  gets its group's name written, an item in Inbox `Inbox` (a present key is never overwritten), so rules on other clients keep
  leaving a manual Inbox item alone. A refused session is marked not shared and not retried; the route goes into `migrated_hosts` only when no write
  failed, and a failed write is tried again when the host reconnects or its list changes. That marker is one-shot, so the app
  accepts a gap instead of passing every route over again: a route that a build without the Inbox write migrated keeps a manual
  Inbox item of its sessions keyless. Such an item can come only from a build that had groups but no key write yet, it heals once
  the owner moves that session again (a move writes `Inbox` like any other), and a session that cannot carry the key keeps its
  placement by design. A second pass would need a marker of its own per route, which is another layout schema version, and it
  still could not write a session that cannot carry the key. Each edit is one `LayoutRepository` call that is
  applied, saved and logged by group and session id, or refused with nothing changed.
  A chip row of owner states and a search field in the top app bar narrow the list in every view (ported from desktop
  `filter.rs`): the states are stored per view in the layout file's `filters` (the default, every state but Ended, is stored
  as no entry, and Problem is re-added to a stored selection on load), the query is kept only in memory. A query splits on
  whitespace and every token must match a name, project label, agent or Work badge as a subsequence, or a session id or Work
  id as a substring. With a query, sections without a match are dropped and the rest shown expanded; with only states,
  sections the selection emptied are dropped. A chip row of projects (All, labels ordered ignoring case, No project while some
  session has none) and, with two or more hosts, a row of hosts (All hosts, each with connected or unreachable) narrow the
  list as well; they are stored per view in the same `filters` entry (`project_label`, `no_project`, `host`), a tap on the
  selected chip clears it, and a selected project or host that has gone keeps its chip and filters as empty. Like a query,
  they expand the sections that match.
- **Sub-sessions fold** (ported from desktop `sub_sessions.rs`, `:core:domain` `SubSessions.kt`): a session's parent is the
  session on the same host that its `spawned_by.session_id` names, and only that (no `work.role=manager` fallback; the list-only
  `children` count is not read because it goes stale after events). An orphan whose spawner is not listed is a root; a `spawned_by`
  cycle makes each of its sessions a root. The fold runs on the lists as they are shown, after the Needs-you lift and the filter:
  a session in Needs you stays there and is not repeated under its parent, a session whose parent is not shown (lifted, or hidden
  by the state selection) stays in its own place, and a non-empty query turns the fold off so every match shows. A parent row shows
  `N sub-sessions` and, while folding, that line expands or collapses its workers in place, indented by depth; the expanded set is in
  memory only. The `Sub-sessions` chip of the filter bar (present while some session has a parent) turns folding off and on per
  view; it is stored as `unfolded` in the view's `filters` entry, folding is the default, and Clear filters keeps it.
- **Hosts** (`hosts.json`, schema version 2: the host list plus the routes the owner removed from it; a version-1 file loads, and
  an older build shows a version-2 file as invalid and keeps it) are a list of `(route, optional label)`; a route is
  listed once, so the same daemon under two spellings of its address (such as
  `127.0.0.1:PORT` and `localhost:PORT`) counts as two hosts. One live loop
  per host runs in a process-wide registry (`HostRegistry`); a loop never
  touches another host's loop or rows. The list is the union of the hosts'
  latest sessions keyed by host and session id. The rows of a host that has been
  without a connection for `unreachable_grace_ms` stay, dimmed, with their last
  known facts; until then (a loss, or a loop start that keeps the last list) the
  host looks connected: rows undimmed, Needs you unchanged, no status line, a tap
  opens the terminal, and writes that need the daemon still require a connected
  host and report their own failure. A daemon refusal with a code, and a host
  that discovery no longer reports, are shown at once. The desktop marks a host
  down only after a reconnect update, never while it first connects; the grace
  period is the nearest equivalent that still shows a long outage.
- **Discovered hosts** join the configured ones without being stored. While the loops run, every connected configured host is asked for
  `host.discover {force:false}` (the request keeps `v:{5,5}`, so a protocol-4 peer comes back as `version_mismatch`) when it connects and then
  every `discover_interval_secs`, or every `background_discover_interval_secs` while only background monitoring runs, each question with its
  own connection and `discover_timeout_secs`. Every `reachable_daemon` peer with an IP `address` is followed at `address:port` without
  confirmation (the owner's choice for the desktop, pohunek-companion #139); `version_mismatch` peers are listed as incompatible,
  `unreachable` and `candidate` ones are ignored. A configured host naming the peer (its host part equals the peer's key, address, peer id,
  fqdn or name) keeps its entry and the peer is not followed twice; the address is compared too because the owner types the address of a host
  on the phone. A peer that leaves a successful answer stops its loop and keeps its rows, dimmed. A failed question keeps what the host's last
  answer listed and is shown on the Hosts screen, logged once per distinct cause.

### Demo mode

A Google Play reviewer has no NetBird overlay and no Pohunek host, and the app
needs both for real use, so the demo mode exists for the review and exposes no
daemon: the sessions are synthetic and nothing leaves the app. It is entered
only from the Hosts screen, and only while no host is configured; the flag
lives in process memory only, so a new process always starts outside the demo.

The demo runs on its own Koin graph (qualifier `demoGraph`) with its own hosts,
layout, recent projects and last sessions files under
`noBackupFilesDir/demo/`, and its live loops are fed by `DemoHostTransport` from
the in-app copy of the showcase dataset; it runs no discovery. One owner,
`DemoLoops`, runs those loops while the demo is active and the app is visible and
stops them when the demo ends or the app goes to the background: the demo has no
background monitoring and its transport never leaves the process. The rule is
`demoLoopsRun` in `:core:domain`, and it excludes the rule of `LiveLoops` in both
directions, so the real and the demo loops never run together. The demo routes
use the reserved `.invalid` name, which the protocol client refuses before any
lookup (#320), and a demo route opens the scripted terminal instead of an
attachment.

## Security boundary

The security boundary is the NetBird overlay. The daemon has no authentication
of its own. Consequently the app:

- never exposes or proxies a daemon;
- logs no secrets;
- treats all session metadata as untrusted input.

## Modules

| Module | Content |
|---|---|
| `:app` | Application shell. |
| `:core:ui` | Shared UI. |
| `:core:mvi` | MVI base types. |
| `:core:domain` | Pure Kotlin: reconcile, needs-you, filters, layout, discovery plan. |
| `:core:data` | Data layer. |
| `:protocol` | Pure Kotlin/JVM, no Android. |
| `:terminal` | Terminal view and the JNI bridge to libghostty-vt. |
| `:feature:*` | Feature modules. |

## Copied sources

Code is copied with attribution, not forked. Each copied file keeps its header.
`THIRD_PARTY_NOTICES.md` lists every file taken; the issue that copies a file
updates its entry.

- **expo-libghostty** (MIT), `https://github.com/arcboxlabs/expo-libghostty`
  at `f53920f2bc6945706cff21abf21fd55dd333dc87`, `android/` only:
  `GhosttyTerminalView.kt`, `GhosttyVt.kt`, `SnapshotFormat.kt`,
  `StickyModifier.kt`, `TerminalAccessoryBar.kt`, `cpp/ghostty_jni.cpp`,
  `CMakeLists.txt`. The Expo glue (`ExpoLibghosttyModule.kt`,
  `ExpoLibghosttyView.kt`) is not copied.
- **ghostty** (MIT), `https://github.com/ghostty-org/ghostty`: libghostty-vt
  built from source at commit `b0947378349eff70f7030dda0e6d022fae1e6fbd`,
  with Zig 0.15.2 and NDK 27.1.12297006. This is the commit expo-libghostty's
  JNI targets. The libghostty-vt C ABI is not stable, so the commit is always
  pinned.
- **opencode-mobile** (MIT), `https://github.com/beppe2880/opencode-mobile`
  at `4393d5f6e9dc49b6dc593d563a7dc969695f982d`, `android/`: Gradle setup
  (version catalog, convention plugins), module skeleton, Koin wiring,
  navigation, theme, connect flow, `SessionMonitorService` (foreground service
  type `dataSync`) with its notifier and notification action receiver. Its
  OpenCode API and network layers are not copied.
- **pohunek-companion `crates/core`** (MIT): logic ported to Kotlin from
  `live.rs`, `needs_you.rs`, `filter.rs`, `layout.rs`, `discovery.rs`,
  `view.rs`, `sort_key.rs`.
- **Pohunek wire fixtures** (MIT): `sdk/ts/protocol/fixtures` at the pinned tag
  `v0.46.0`.

## Development environment

A rootless Podman container image holds the whole toolchain. `scripts/gates`
and `scripts/ui-agent` run in it from the host worktree.

- Only `/dev/kvm` is passed into the container.
- Nothing of the toolchain is installed on the host.
- The image tag is a hash of `container/Containerfile`, so a pin change builds a
  new tag on first use; the run that builds it removes the tags it superseded,
  except those a container still uses.
- Each container has cgroup limits.
- Two parallel slots by default.
- CI builds the same image.

## Verification model

- **Unit tests:** few and deterministic, for pure logic only.
- **Main check:** an agent drives the real app in an emulator against an
  isolated daemon with synthetic sessions. The daemon's TCP listener binds only
  to an overlay address, so the emulator reaches it through a `socat` bridge to
  its Unix socket plus `adb reverse`.
- **Milestone checks:** the owner's phone over adb and NetBird, reported in
  words only.

## Phases

The phases are the repository milestones:

| Milestone | Outcome |
|---|---|
| M0 Repository and rules | Repository, agent rules, skills and the architecture document adapted from pohunek-companion. |
| M1 Toolchain and agent loop | Rootless Podman toolchain container, Gradle skeleton, gates and CI, libghostty-vt build, terminal module, ui-agent with emulator slots and an isolated daemon. |
| M2 Terminal over NetBird | Protocol client and terminal attach, verified on the owner's phone against a real daemon over NetBird. Go/no-go for libghostty-vt. |
| M3 Session list parity | Hosts, live session list, needs-you, filters, views, actions, new session, assistant and groups, at parity with the desktop companion where it applies. |
| M4 Background notifications | Opt-in foreground service monitoring that keeps the live connections open with the app closed, and needs-you notifications within Android background limits. |
| M5 Release | Signed release APKs on GitHub releases with checksums and attestation. |

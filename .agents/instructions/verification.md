# Verification

## Gate set

`scripts/gates` runs through `scripts/dev` (the toolchain container), in order,
each with its own exit code:

1. the gate-log wordings (`scripts/test-gates`, no build: it runs the matching
   functions of `scripts/gates-matchers` against `tests/gates/fixtures`)
2. Spotless (ktlint) check (`spotlessCheck`)
3. detekt (`detekt`, rules in `config/detekt.yml`)
4. Android lint (`lintDebug`)
5. unit tests (`unitTest`, `maxParallelForks` = `test_forks` in `config/dev.toml`)
6. `assembleDebug`
7. `scripts/check-fastlane` (the F-Droid store listing in `fastlane/`)

Before the first Gradle gate the run verifies the staged libghostty-vt
(`scripts/build-libghostty-vt --verify`) and builds it when it is missing or
stale, as CI does, so a fresh worktree needs no manual build (#33). The verify is
a no-op on a current output; a run that has to build it prints that step and
spends about a minute on the fetch. A build that fails stops the run before
Gradle with a message that names `scripts/build-libghostty-vt`.

The first gate reads no build and no repository: each case is one measured failure
block of a gate log (`tests/gates/fixtures/<case>/log.txt`, trimmed to the block)
with the classification it must get (`expected`, `coordinates`), and a Gradle
upgrade that rewords one of the sentences the classification matches fails there,
naming the case (#396; 76 ms measured locally, no build, no repository). The cases are the shapes of failure it has measured: a
metadata or an artifact request answered HTTP 429 or 503, a refused connection, a
host that does not resolve, a read timeout (each a repository failure), a module or
an artifact no repository has and a build error (each a plain build failure), a
buildscript classpath in `pluginManagement` (a plugin repository failure), and a
plugin marker under a rate limit next to a plugin marker no repository has — the
pair Gradle's sentence cannot tell apart, so both carry `report.txt`, the `answer`
line of `scripts/repository-check` that decides them.

Every gate runs even when an earlier one fails. The script prints one result per
gate (`passed` or `failed (exit N)`, plus `plugin repository`, `module repository`
or `plugin and module repositories` when the failure was a repository and not the
build) and exits non-zero if any failed. A gate that fails because a Gradle plugin
or a module dependency does not resolve also prints what each repository of the
block that resolves it answered for that coordinate (`scripts/repository-check`:
the HTTP status, or the DNS or connection error), once per pass and after all its
gates: the plugin repositories of `pluginManagement` for a plugin coordinate, the
dependency repositories of `dependencyResolutionManagement` for a module one, each
against its own `google()` group filter. When nothing but such repository failures
failed the run, the script runs those gates again, `gates_repository_retries`
times (`config/dev.toml`, 2 by default): a plugin marker, a module's metadata and
the artifact files behind them are pure network reads, and a rate limit (HTTP 429,
#382, #386) or a short outage outlives the Gradle retry budget of
`gradle.properties`. An immediate second pass meets the same 429, so each retry
waits first — `gates_repository_retry_wait_secs` (60 by default), doubling per
retry and capped at 600 s. That cannot hide a real failure, because a missing
module or a build error repeats. A plugin marker is the one coordinate Gradle's
sentence cannot classify: it prints the same text for a throttled lookup and for a
plugin that no repository has (#395). The report above supplies what the sentence
lacks, so a marker that every repository which could hold it answered HTTP 404 for
is a plain build failure — no repository label and no retry, since a retry cannot
help — while a marker any repository answered otherwise (429, a DNS, connection or
timeout error, or no answer at all) keeps the label and the retry. A plugin
artifact and a module carry their repository answer in the gate log itself, so they
keep the rule above (#368, #386). A formatting failure is fixed with `scripts/dev
./gradlew spotlessApply`.

CI runs the same set in the same container image, so a green local run predicts
the same gates green in the PR for everything both runs share. `ci` also restores
a Gradle dependency cache entry (`.github/workflows/ci.yml`: `caches/modules-2`
and the wrapper distribution under `$RUNNER_TEMP/gradle-home`, handed to the
container as `scripts/gates --gradle-home`), so a cold `ci` run resolves nothing
it has resolved before: Gradle asks a repository only for what the cache lacks.
The entry is restored by every run and saved only from a push to `main` or from a
pull request of this repository (GitHub scopes an entry to the ref that saved it,
and a fork cannot write); its key hashes the dependency pins, the build scripts,
and the toolchain image, and the wrapper zip checksum stays pinned in
`gradle-wrapper.properties`, so a restored distribution is verified, not trusted.
The local run reuses the warm shared Gradle cache (the podman volume
`pohunek-companion-android-gradle`), where a plugin or dependency that only a
cache entry resolves passes alone (measured in #368: a warm-cache
`scripts/dev --no-network scripts/gates` exits 0 in 11 s). A changed dependency
misses the exact key and the `gradle-home-` prefix turns that into a partial hit,
so only the changed artifacts are downloaded; the retry above covers a rate limit
among them, whether the artifact belongs to a plugin or to a module dependency. Read the
`ci` run as the last word; still run `scripts/gates` on the final revision before
every push and report each gate's real result. Never report a gate as passed when
it was skipped or its output was cut off.

## Testing policy

The app changes fast, and tests that pin UI or internal structure only slow it
down. Write the minimum set of tests that catch real regressions.

Write a test only for:

- **Non-trivial pure logic** where a bug is silent and costly: reconciling the
  daemon snapshot with the event stream, protocol framing and parsing, layout
  ordering and persistence, needs-you derivation, config validation, terminal
  input encoding.
- **A fixed bug in such logic**, as a regression test that fails without the
  fix. Do not add a regression test for UI glitches or one-line fixes.

Do not write:

- tests for UI layout, Composables, styling, or rendering;
- tests per function, getters, trivial mappings, or anything the type system
  already guarantees;
- mocks of the Pohunek daemon. Test logic on plain data (snapshots and event
  sequences as values, wire fixtures); exercise the real daemon only through
  manual verification;
- coverage targets.

Tests must be deterministic and parallel-safe:

- no sleeps and no real clocks: inject the clock and use virtual time from
  `kotlinx-coroutines-test`;
- no network;
- no shared mutable singletons;
- files only in the test's own temporary directory.

A flaky test is a bug: fix it or delete it. Delete a test that keeps breaking on
intentional changes without ever having caught a bug, and say so in the PR.

## Manual verification

UI and integration changes are verified by running the app in an emulator
against an isolated Pohunek daemon through `scripts/ui-agent`. The PR records
what was done and observed, with a screenshot for visible changes. Behaviour
that needs the owner's phone (NetBird, real network conditions) is left to an
owner-run milestone check described on the issue; it is reported as unverified
until run.

Agent sessions share the owner's machine. Never touch the owner's Pohunek
runtime directory or real daemon, never run the toolchain on the host outside
`scripts/dev`, and never point an emulator at the owner's daemon.

```bash
scripts/ui-agent start [--sessions N] [--showcase [--legacy-host2 | --old-host2] [--attention-tree] [--profiles] [--sub-sessions]] [--device phone] [--owner-daemon]
scripts/ui-agent install | restart | stop [CONTAINER] | status [CONTAINER]
scripts/ui-agent screenshot OUT.png | tree | find TAG | click TAG [N]
scripts/ui-agent type TEXT [--enter] | key esc|ctrl-c|tab|up|down|left|right|enter
scripts/ui-agent paste [--enter]   # stdin into the focused field, control characters included
scripts/ui-agent clear   # empty the focused text field
scripts/ui-agent demo-mode on|off | night on|off (emulator status bar fixed; dark theme)
scripts/ui-agent display WxH DPI|reset | font-scale F|reset | talkback on|off
scripts/ui-agent rotate | net-drop | net-restore | stall SECONDS|on|off | host-stop | host-start | host2-stop | host2-start | host2-upgrade
scripts/ui-agent health | log [app|daemon|daemon2|emulator]
scripts/ui-agent screen | session-screen ID [--size]
scripts/ui-agent record start | record stop OUT.mp4   # screenrecord, isolated emulator runs only
scripts/ui-agent swipe TAG up|down|left|right | long-press TAG [N] | drag TAG [N] --to TAG [M] [--after]
scripts/ui-agent background | foreground | clipboard | sockets
scripts/ui-agent stats
scripts/ui-agent notifications | notification-tap ID [TAG] | notification-action ID LABEL [TAG] | permission grant|revoke notifications
scripts/ui-agent doze on|off | service | kill-app
scripts/ui-agent app-file cat|put|rm PATH
scripts/ui-agent pohunek ARGS...
```

- **Geometry, font scale, TalkBack.** `ui-agent display 1080x2400 420` sets the
  guest display size and density (`wm size`/`wm density`; `tree` bounds follow,
  a 1080 px wide root at 1080x2400) and `display reset` restores the AVD's own
  values. `ui-agent font-scale 1.3` sets the system font scale (0.5 to 3.0) and
  `font-scale reset` restores 1.0; the running app gets the configuration
  change, `restart` applies it at the latest. `ui-agent talkback on|off` sets
  `enabled_accessibility_services` to TalkBack and clears it; `on` fails naming
  the package when the emulator image has none. All three change the emulator
  of an isolated run only, and are undone by `stop`.

- **Slots.** A run is one `scripts/dev` container named
  `pohunek-ui-agent-slot-N` (N below `slots` in `config/dev.toml`, default 2),
  claimed under a host `flock`; its owner is recorded in the container's labels,
  and a claim record beside the lock (`$XDG_RUNTIME_DIR/pohunek-companion-android`)
  names the container a worktree's start claimed, while that start runs. The
  container is still the containment and a record means nothing without it: the
  next claim drops every record whose container is gone. One
  run per worktree, so a second `start` in a worktree whose run is still booting
  refuses with the container it would have taken; a slot whose worktree no
  longer exists is reclaimed. `stop` deletes the claim record before it removes
  the container, so a `start` still booting that slot aborts at its next step
  with one line and exit 1 instead of bringing the slot back up after a `stop`
  that reported it gone (#443). `stop` and `status` also take the container name,
  checked against the slot names the configuration allows, so `scripts/ui-agent
  stop pohunek-ui-agent-slot-N` stops a run from any checkout, which is the only
  way left once the run's worktree is removed; `status` without a run of this
  worktree lists the slots there are, with the worktree of each, and names a slot
  whose worktree is gone. The container holds the emulator (console port
  `emulator_console_port_base + 2N`), the isolated `pohunekd --dev-subprocess`
  with its own XDG directories and synthetic sessions running `/bin/sh`, and a
  `socat` bridge from `127.0.0.1:(bridge_port_base + N)` to the daemon's Unix
  socket, reversed into the device with `adb reverse`. The app reaches the
  daemon at `127.0.0.1:(bridge_port_base + N)`; `status` prints the port.
  The container is the containment: `stop` removes it and with it every
  process and temporary directory of the run. Nothing of the host's
  environment, home directory, or Pohunek runtime directory enters it. Its
  task budget is `pids_limit` (podman `--pids-limit`, 4096 in
  `config/dev.toml`): the emulator, the daemon and the tooling hold about 300
  tasks, a live synthetic session costs 9 (`session_tasks`), and a slot keeps
  `session_task_headroom` tasks free. `max_live_sessions` is sized against them,
  and a `pohunek session new` or `pohunek session resume` (a stopped session
  started again) that would leave less than the headroom free is refused with one
  line naming the budget, before the daemon records a session it could not give a
  worker (#404, #411).
- **Start.** `start` boots the emulator from a quick-boot snapshot (created once
  per AVD in the `pohunek-companion-android-avd` volume, keyed by system image,
  emulator build, cores, RAM, and screen) in the slot's own copy of that AVD
  (`slots/N` in the volume, about 3.4 GiB, removed by `stop`), so slots never
  share a running AVD, its snapshot lock, or its pid-based lock check. It
  starts the daemon and sessions while `assembleDebug` runs, installs the APK,
  and launches `launch_activity` (`MainActivity`, the session list).
  `--sessions N` adds N generated sessions to the four fixed ones, at most
  `max_live_sessions`, and refuses a larger N with one line before it claims a
  slot; `--showcase` replaces them with a realistic dataset of synthetic
  `claude` and `codex` profiles that run a harmless shell program, on two
  synthetic hosts: the second is its own isolated daemon, reached through a
  second bridge on `showcase_second_host_bridge_port_base + N` (`status` prints
  it on the `host2` line), so the app shows the Host chip. The two blocked
  sessions are created in sequence, `showcase_blocked_gap_secs` apart, which
  fixes the Needs you order. A blocked showcase session answers its prompt in
  its terminal: `1` draws the working screen and `2` the idle screen, and the
  daemon reports the session `working` or `idle`, so it leaves Needs you.
  `--legacy-host2` (with `--showcase`) runs that second
  host on the protocol-4 release v0.35.2 kept in the image under `/opt/pohunek-legacy`
  (no projects, no sessions): the app refuses it and must show "Runs an older Pohunek
  (protocol 4)" on the Hosts screen and the session list while the first host works;
  `status` marks it `release=legacy-0.35.2`. `--old-host2` (with `--showcase`, and instead
  of `--legacy-host2`) runs that second host on the protocol-5 release v0.45.0 kept in the
  image under `/opt/pohunek-old`, with the second host's showcase sessions: the daemon
  advertises no `subscribe_heartbeat` (the first host's `ui-agent pohunek host inspect`
  shows the capability, the second host's does not), so the app connects to it and follows
  it with the `daemon.health` probe and the periodic re-seed, the paths a host with a
  heartbeat never takes; `status` marks it `release=old-0.45.0`, and its daemon is run and
  driven with the v0.45.0 binaries of that directory. `scripts/ui-agent pohunek` acts on the
  first host only; an inspect of the second is one `podman exec` of its own binaries with the
  `iso-host2` XDG directories, `<slot>` being the `status` container:

  ```bash
  podman exec pohunek-ui-agent-slot-<slot> env XDG_RUNTIME_DIR=/tmp/ui-agent/iso-host2/run \
    XDG_STATE_HOME=/tmp/ui-agent/iso-host2/state XDG_CONFIG_HOME=/tmp/ui-agent/iso-host2/config \
    XDG_DATA_HOME=/tmp/ui-agent/iso-host2/data XDG_CACHE_HOME=/tmp/ui-agent/iso-host2/cache \
    /opt/pohunek-old/cli/pohunek host inspect local --json
  ```

  `scripts/ui-agent log daemon2` prints that host's daemon log on whichever release it runs
  (the current one, `--old-host2` or `--legacy-host2`), the same way `log daemon` prints the
  first host's; a run without a second host says so and exits non-zero.

  `host2-stop` and `host2-start` stop and relaunch that second host on the release its marker file stands for
  (`release=old-0.45.0`, `release=legacy-0.35.2`, or the current release of a plain `--showcase`), on the tree it
  already has, so a run survives a second daemon that dies. `host2-upgrade` stays the way to
  move that host to the current release: it replaces the host, whichever release it runs, with the current release and
  its showcase sessions, leaving the first host alone, so the app connects to it without user action. `--attention-tree` (with `--showcase`) adds to the
  first host two idle manager sessions, `isolating-manager` with the metadata
  `pohunek.attention.children=isolate` and `plain-manager` without it, and a blocked
  worker spawned by each (created with the manager's `POHUNEK_SESSION_ID` and a fixed
  synthetic `POHUNEK_DAEMON_ID`), to check that Needs you skips the isolated worker; it
  needs a Pohunek that reports `session_attention_isolation_supported` (v0.43.0 or newer).
  `--profiles` (with `--showcase`) adds to the first host the profiles `reviewer` (label "PR reviewer", audience `owner`),
  `spawned-worker` (`agent`) and `internal-probe` (`hidden`), an idle `labelled-session` from `reviewer` and the profile `tuned` (label "Tuned agent", options `mode` and `depth`, the `mode` choice `next` unavailable), to check the New
  session picker's labels, "Show all agents" and option pickers; it needs a Pohunek that reports `audience` (v0.43.0 or newer).
  `--sub-sessions` (with `--showcase`) adds to the first host `fold-manager` (idle) with two
  children, `fold-worker-idle` and `fold-worker-blocked`, and `fold-grandchild` under
  `fold-worker-idle` (the same origin-pair mechanism), to check the sub-session fold.
  `type` cannot
  enter a literal `%s` (`input text` turns it into a space) and cannot enter a control
  character or text outside ASCII at all; `paste` takes the exact bytes on standard input
  (`printf 'a\001b' | scripts/ui-agent paste`), so it is the way to reach a daemon refusal
  for a control character. `paste` and `clear` both need a focused text field and fail
  otherwise. `paste` carries the text through the device clipboard, so its first use
  compiles `scripts/ui-agent-clipboard/SetClipboard.java` with the toolchain's `javac`
  and `d8` and pushes the dex to `/data/local/tmp`; nothing is installed on the device.
- **Install and restart.** `install` builds the debug APK and installs it; it
  then compares the SHA-256 of the installed `base.apk` with the built file and
  fails if they differ, so a success always means the device runs the current
  build. `restart` is `install` followed by a force-stop and launch. Builds are
  signed with a debug key in the Android home volume, the same for every
  worktree; an app on a device that carries another key fails with
  `INSTALL_FAILED_UPDATE_INCOMPATIBLE` and is never uninstalled automatically
  (that would erase its data); an app installed before the shared key existed needs one manual `adb uninstall dev.pohunek.companion`.
- **libghostty-vt.** `start`, `install`, and `restart` verify
  `vendor/libghostty-vt` (`scripts/build-libghostty-vt --verify`) and run
  `scripts/build-libghostty-vt` when it is missing or stale, as CI does. In a
  fresh worktree the first `start` therefore spends about a minute on that
  build and fetches the pinned ghostty commit.
- **Commands.** `tree` prints one JSON array of the nodes that have a test tag
  (`id`), text, or description, with `bounds` and `center` in screen pixels;
  `find TAG` filters by exact tag and `click TAG [N]` taps the centre of the Nth
  match. `type` and `key` go to the focused view (tap the terminal first).
  `net-drop` and `net-restore` cut and restore the bridge and the `adb reverse`;
  `stall` is the black-hole case: `stall SECONDS` (or `stall on` and `stall off`) freezes the bridge
  (`socat` listener and its per-connection children) with `SIGSTOP` and resumes it with `SIGCONT`, closing no
  socket. A new TCP connect from the device completes while the listener's backlog has room (the kernel accepts
  it) but no byte passes in either direction, so requests time out instead of failing, where `net-drop` closes the sockets and
  the app sees the loss at once. `status` shows `stall=on since=TIME` while frozen; `stall off`, `net-drop`,
  `net-restore` and `stop` resume the bridge first, and `stall` refuses a second `on` and a down bridge. It
  works only in isolated emulator runs, like the gesture commands. A stall too short to fail
  `liveness_failures` probes in a row cannot end the live connection; one longer than the detection bound in
  `docs/architecture.md` (Liveness) ends it with `request_timeout`. Latency and packet loss
  cannot be injected: the slot container has no `tc`, no `ip` and no capabilities, and the emulator's network
  shaping does not apply to `adb reverse` traffic. `host-stop` and `host-start` stop and restart the daemon with the same
  directories. `health` sends one `daemon.health` line from the device with
  toybox `nc` through the reversed port and prints the reply.
- **Session list.** `MainActivity` opens the Hosts screen with the host form on a fresh install (no host
  configured): tap `HostForm.route`, `type 127.0.0.1:PORT` (PORT from `status`), optionally tap
  `HostForm.label` and type a name, then `click HostForm.save`; saving the first host returns to the list.
  `SessionList.overflow` (the top bar's More options menu: items `SessionList.refresh`, `SessionList.hosts`, `SessionList.settings`; tap the icon, then the item) and its item `SessionList.hosts` (and `SessionList.addHost` on an empty list) open the Hosts screen: `Hosts.row` per
  host (tap to edit), `Hosts.status` with its connection (Connected, Connecting, `Reconnecting (attempt N):
  reason`, `Connection refused (code): reason`), `Hosts.add`, `Hosts.back`. Below the configured hosts the screen shows `Hosts.discoveryError` (one line per configured host whose
  `host.discover` failed: the isolated daemon has no NetBird CLI, so it answers `netbird_cli_missing` and the app log has one
  `discovery.failed` warn per host and cause, however many rounds follow), then `Hosts.discoveredHeader` with a `Hosts.discoveredRow`
  per followed peer (not editable; `Hosts.status` reads `Not reported by discovery` once the peer left the answer, and its rows stay
  dimmed in the list) and a `Hosts.incompatibleRow` with `Hosts.incompatibleNote` per peer on another protocol. The isolated daemon
  has no peers, so a run that needs them puts a throwaway `socat` in the slot container in front of the daemon: it answers
  `host.discover` from a file and forwards every other request to the bridge, `adb reverse` exposes its port, and the app adds it as
  `localhost:PORT`; the log's `discovery.peers` line carries the counts of followed, left and incompatible peers. The form shows `HostForm.error`
  for a refused route or a duplicate route; `HostForm.cancel` (when a host exists) and `HostForm.clear`
  (remove the host being edited; removing the last host reopens the empty form) appear. A route is listed
  once: for the same daemon twice use `localhost:PORT` next to `127.0.0.1:PORT`. The top bar title is the view button
  `SessionList.viewMenu` (it reads the current view's name); a tap opens a menu with the items `SessionList.view.my-groups`,
  `.by-state`, `.by-project` and `.by-work-item`, the current one checked. The list shows
  `SessionList.row` nodes from every host (the row text is the title, then `<owner state> · <agent>`, then
  the runtime detail of a conflict or incompatible runtime, then `host unreachable` when its host is down)
  with the host's label, else its route, in `SessionList.host`, and follows the daemons without a tap
  (subscribe, periodic re-seed, reconnect with backoff, one loop per host). Sessions that need the owner on
  a connected host are under the `SessionList.needsYou` header, oldest wait first; the other rows follow in
  the owner's groups, Inbox first, each under a `SessionList.groupHeader` (name, count, chevron; a tap collapses
  or expands the group, a collapsed group keeps its count and still lifts its needs-you sessions into Needs you).
  The layout is `files/layout.json` (`scripts/ui-agent app-file cat layout.json`; groups, then one item per session
  by host route and session id, then `collapsed` per group, then `migrated_hosts`, version 2); it changes when a host's list adds or drops a
  session, a session's `companion.group` value changes, the owner collapses a group, edits groups or moves a session, or the migration of a host
  finishes, and a host that is connecting or down never prunes. Removing a host on the Hosts screen (`HostForm.clear`) drops that route's
  items and its `migrated_hosts` record from the file (`layout.host_pruned` with the number of dropped items), so the other hosts' items
  stay and adding the route again starts clean; the route stays marked removed in `hosts.json` until it is configured again, whose write drops the
  marker. A removal the app did not get to prune before it stopped is pruned by the next start: `app-file put hosts.json` with the route in
  `removed` and no hosts, a `layout.json` that still holds its items and its `migrated_hosts` record, then `restart`, leaves that file with the
  empty Inbox alone. Configuring the route again drops the marker and lets its list place its sessions anew. A group edit writes `companion.group` to the sessions first (read it back with
  `pohunek session list --json`, or set it with `pohunek session metadata ID --set companion.group=NAME`) and changes the layout only once the daemon
  holds it. `app-file put layout.json` with a version-1 file whose items have `"manual":true`, then `restart`, runs the migration after the first list
  (`layout.migration_run` with the counts written and failed, then `layout.migrated`); a second `restart` writes nothing. The isolated daemon keeps
  metadata only in memory for its plain shell sessions, so `host-stop` and `host-start` drop every `companion.group` key (zajca/pohunek#1556) and its sessions
  come back ended (show them with the Ended chip); to make a write fail with sessions intact, freeze the daemon with `kill -STOP` of `pohunekd` in the
  slot container and resume it with `kill -CONT`. A layout file that cannot
  be read (`app-file put layout.json` with broken JSON, then `restart`) shows `Layout.error` above the list, keeps the
  file byte for byte, and runs with an unsaved Inbox-only layout. A host that lost its connection (or restarted its loop with a list) looks connected for
  `unreachable_grace_ms`: rows undimmed, Needs you unchanged, no `SessionList.status`, a tap opens the terminal; a refusal with a code
  is shown at once as its own `SessionList.statusRefused` line. After that grace the rows of a host that is not connected stay, dimmed, never count in Needs you, and a tap
  opens nothing and shows `SessionList.refusal`; one `SessionList.status` line covers every reconnecting host: with one it reads
  `<label>: Reconnecting (attempt N): reason`, with more `N of M hosts reconnecting · <first host>: attempt K (reason)`; a tap opens the Hosts screen
  (`Hosts.status` holds each reason in full). A daemon refusal such as `version_mismatch` keeps its own `SessionList.statusRefused` line
  (`<label>: Connection refused (code): reason`). Recovery can take up to the current backoff, so
  wait up to `reconnect_max_ms` after `net-restore` or `host-start`. Pull-to-refresh and
  the menu item `SessionList.refresh` ask every host for a re-seed, `SessionList.empty` and `SessionList.loading` carry the
  other states, each row has `SessionList.rowWork` (project, Work badge and role) and, on a connected host, `SessionRow.more`, which opens the action sheet `RowSheet` (a long press does too, except on a row of My groups outside Needs you, where it lifts the row for a drag) (`RowSheet.title`, `RowSheet.openTerminal`, `RowSheet.details`, `RowSheet.rename` on a connected host's non-external session, `RowSheet.resume` on an ended session the daemon can resume (`RowSheet.resuming` while the request runs), `RowSheet.resumeRefusal` with the daemon's reason on an ended session it cannot, `RowSheet.openLink` when the session has an openable link, `RowSheet.stop` and `RowSheet.remove` per the desktop's offer rules, `RowSheet.moveUp` and `RowSheet.moveDown` for a row shown in a group of My groups (absent at the first or last shown row); the sheet is a separate window, so `tree` lists it only while it is open), `RowSheet.details` opens `SessionDetails.list` full screen (`SessionDetails.title`, `SessionDetails.back`,
  `SessionDetails.copyAll`, and per field `SessionDetails.value.KEY` and `SessionDetails.copy.KEY`, KEY being `session_id`, `host`,
  `cwd`, `work_link`, ...; scroll with `swipe SessionDetails.list up`); it follows the daemon live and shows
  `SessionDetails.removed` once the session is gone, and `ui-agent clipboard` reads what Copy put on the clipboard, `RowSheet.rename` opens the dialog `RenameDialog` (`RenameDialog.name` prefilled with the name, empty when the row shows its id; `RenameDialog.save`, `RenameDialog.cancel`, `RenameDialog.error` with `Cannot rename <id>[ on <host>]: <msg> (<recover>)`; it is a separate window like the sheet; the row changes when the daemon's session event arrives; paste `na\001me` into `RenameDialog.name` to see the daemon refuse a control character), `RowSheet.stop` and `RowSheet.remove` open `ActionDialog` (a window of its own, listed
  while open: `ActionDialog.title`, `.subject`, `.consequence`, `.dismiss` focused by default, `.confirm` or `.progress` while the call runs,
  `.error` in place, `.notice` with `.close` after a removal that left worktrees or processes; the row changes only when the daemon's event
  arrives, and the app log has `session.action_requested`, `session.action_dismissed`, `session.action`, `session.action_done` or
  `session.action_failed` with host key, session id, method and error code; the isolated daemon's own log records no requests, so a dismissal is
  shown by the absence of `session.action` and by `pohunek session list`; the debug build's `ActionDialogDemoActivity` (`am start -n
  dev.pohunek.companion/.debug.ActionDialogDemoActivity`; `ActionDemo.remove`, `ActionDemo.busy`) walks the "Remove anyway" steps the isolated
  daemon cannot produce), and a tap on an ended session that can be resumed (a stopped, done or failed one, or one with a lost runtime) sends `session.resume` instead of opening a terminal, like `RowSheet.resume`, and then opens the terminal when the reply says it runs, else `SessionList.resumeNote` reads `Resumed <name>; attach once it is running.`; a failure reads `Cannot resume <id>[ on <host>]: <msg> (<recover>)` in the same `SessionList.resumeNote` (dismiss with `SessionList.resumeNoteDismiss`), a tap on one the daemon cannot resume shows its reason there, `SessionDetails.value.resume` carries the same reason, and a changed agent profile (`agent_profile_changed`) names `pohunek session resume --accept-profile-change SESSION` to run on the host, `RowSheet.move` opens `MoveSheet` (`MoveSheet.title`, one `MoveSheet.group` per group in order, `MoveSheet.newGroup`; a separate window like the sheet) and a group writes `companion.group` (`Inbox` for Inbox) to the session and then moves it to the end of the group;
  `SessionList.newGroup` (last item of the list) and `MoveSheet.newGroup` (the new group takes the session) open the dialog `GroupName` (`GroupName.name`, `GroupName.save`, `GroupName.cancel`,
  `GroupName.error` in place: `a group name cannot be empty`, `a group named "x" already exists`, compared without case); every group but Inbox has `GroupHeader.more`, which opens `GroupMenu`
  (`GroupMenu.title`, `GroupMenu.rename` into the same dialog, `GroupMenu.moveUp` and `GroupMenu.moveDown` (absent at the first or last group), `GroupMenu.delete` at once, the sessions going to the end of Inbox; both write the new name or `Inbox` to every member session first and change the layout only when every write that could be made succeeded, else `SessionList.groupNote` (with `SessionList.groupNoteDismiss`) reads `N of M sessions were not updated. First failure on HOST: REASON` and the group stays as it was; `GroupName.error` also refuses a name over `group_name_max_bytes` bytes or with a control character); the app log has `layout.group_created`, `layout.group_renamed`,
  `layout.group_deleted`, `layout.session_moved`, `layout.group_write_skipped` (a write not sent: host not connected, or a name that cannot be a value; error code only) and
  `session.command` or `session.command_failed` with method `session.set_metadata`, group and session ids only, and `layout.json` shows the result, `ConfigError.message` replaces the app when a value in
  `app/src/main/res/values/config.xml` is invalid. the bottom bar chip `SessionList.filter.state` (`State`, or `State·N` while the selection is not the default; a tap opens the sheet `StateSheet` with a row `StateSheet.state.KEY` per offered state, KEY being `needs-you`, `working`, `idle`, `ended`, and `runtime-problem` and `no-agent-state` while a session has
  that state, each with its count after the project, host and search; a tap on a row toggles the state of the shown view at once, a tap on the scrim (`click StateSheet`) closes the sheet, Ended is off by default, and `layout.json` keeps the selection under `filters`, nothing when it is the default) and `SessionList.clearFilters` (shown while the states, project or host differ from the default; resets them and keeps the search query),
  the bottom bar `SessionList.filterBar`, which slides out of the tree while the list is scrolled down and is back on any scroll up, at the top, with the keyboard open and with touch exploration on (a swipe on `SessionList.list` moves it; the list keeps its size, `SessionList.newSession` rides above the bar or the navigation bar), with the always-present field `SessionList.search` (a tap focuses it and opens the keyboard, the bar rides on the keyboard; it takes the whole bar while focused and collapses to the icon `SessionList.searchIcon` when the chips leave it less than `PohunekTheme.filterBarSearchMinWidth`; `SessionList.searchClear` empties it; Back with the field focused closes the keyboard and keeps the query; type to narrow the list; the query is not stored;
  `SessionList.noMatch` when nothing matches; the bottom bar chip `SessionList.filter.project` (`Project`, or the selected label or `No project`; offered while there is more than one choice; a tap opens the sheet `ProjectSheet` with the field `ProjectSheet.search` (not focused, "Filter N projects"), the rows `ProjectSheet.all`, `ProjectSheet.project` per label (`click TAG N` counts from 0) and `ProjectSheet.none` (while some session has no project), each with its count after the state, host and search filters and a mark when a session needs you; a tap selects and closes, a tap on the selected row or on All projects clears; a tap on the scrim, `click ProjectSheet`, closes without a change; while the field is empty a Recent section lists the view's last picks as `ProjectSheet.recent` rows, up to `recent_projects_size`, kept per view in `recent_projects.json` (`app-file cat recent_projects.json`; an unreadable file is kept as it is, the section is absent and the log has one `recent_projects.unreadable`)) and, while the host selector is offered (two or more hosts, or a selected host that is no longer followed), the bottom bar chip `SessionList.filter.host` (`Host`, or the selected host's label) that opens the sheet `HostSheet` with `HostSheet.all` and a `HostSheet.host` per host (`click TAG N` counts from 0; label, `connected` or `unreachable`, and the count after the state, project and search filters; a tap selects and closes, a tap on the selected row or on All hosts clears; `click HostSheet` closes it without a change); both choices are stored per view under `filters`
  (`project_label`, `no_project`, `host`) and the app log has `layout.project_changed` and `layout.host_changed`; delete characters with `adb shell input keyevent KEYCODE_DEL` as for Settings), the app log has `layout.states_changed`. The app log
  (`scripts/ui-agent app-file cat logs/app.log`) records `host.added`, `host.edited` and `host.removed` with
  the host key, and `live.owner_state` with the session id and the previous and new owner state each time a
  session changes state, which is how a `pohunek notification create` is observed without waiting for
  a re-seed. The loops run
  only while the app is visible: after `background` (the process lifecycle stops about 700 ms
  later) `sockets` shows no ESTABLISHED connection to the daemon, and `foreground` reconnects and
  re-seeds. The saved hosts survive
  `restart`. `ui-agent` has no way to clear a text field yet: delete characters
  with `podman exec pohunek-ui-agent-slot-N adb -s SERIAL shell input keyevent
  KEYCODE_DEL` (SERIAL from `status`).
- **Settings.** The overflow menu item `SessionList.settings` opens `Settings.list`: per tunable `Settings.key.KEY`, the field `Settings.value.KEY`
  (KEY is the `config.xml` key), `Settings.default.KEY` (or `Settings.error.KEY` with the refusal reason), `Settings.reset.KEY` when the
  text is not the default; `Settings.resetAll`, `Settings.save` (enabled when an entry differs from the value in force),
  `Settings.refusal` (nothing saved; one line per broken rule), `Settings.saved`, `Settings.storageError`, `Settings.about`, `Settings.back`,
  and the Background monitoring switch `Settings.monitoring` with `Settings.monitoringUnavailable` (no host configured, see the
  background-monitoring bullet), `Settings.monitoringPermission` (the notification permission is off while monitoring is on) and `Settings.monitoringError`
  (the switch could not be stored) beside it.
  Edits are drafts until Save; Save stores the overrides in `files/settings.json` (`app-file cat settings.json`), restarts the live
  loops and logs `settings.changed` per key. A field cannot be cleared by `ui-agent`: tap it, then send `KEYCODE_MOVE_END` and
  `KEYCODE_DEL` with `podman exec pohunek-ui-agent-slot-N adb -s SERIAL shell input keyevent ...`. `Settings.about` opens `About.list`
  (`About.version`, `About.protocolTag`, `About.notices`, `About.back`). `Settings.logsContent` states what the log holds and `Settings.exportLogs` copies `files/logs/app.log.1` and `app.log` into `cache/log-export/pohunek-companion-logs.jsonl` (read it with `podman exec pohunek-ui-agent-slot-N adb -s SERIAL shell run-as dev.pohunek.companion cat cache/log-export/pohunek-companion-logs.jsonl`) and opens the share sheet for that one file; `Settings.exportEmpty` and `Settings.exportError` carry the other outcomes, and the app log gets `logs.exported` (bytes) after the copy, so it is the one line the export lacks. A saved override that no longer validates shows
  `ConfigError.message` with `ConfigError.discard`; `app-file put settings.json` can plant one.
- **Gestures and device state.** These commands work only in isolated emulator
  runs and refuse `--device phone` and `--owner-daemon` runs with a message.
  They address elements by test tag like `click`; `android:id/content` (the
  whole screen) is a tag too, for scrolling a list that has none of its own.
  `swipe TAG DIR` moves the finger across the middle half of the element in
  that direction (`swipe ... down` on a list is pull-to-refresh, `up` scrolls
  down). `long-press TAG [N]` holds the Nth match. `drag TAG [N] --to TAG [M]
  [--after]` long-presses the source, moves in steps, sends a last move event
  at the drop point, then releases, so the drop always registers; the drop
  point is the target's centre, or three quarters down its height with
  `--after`. Hold time, step count and step pause are `gesture_*` keys of
  `config/dev.toml`. `background` presses home and `foreground` brings the
  app's task back by its launcher intent; both print the app's pid, and
  `foreground` fails if the process changed. `clipboard` prints the device
  clipboard text through a debug-only broadcast receiver (the app must be in
  the foreground: Android lets only the focused app read the clipboard).
  `app-file cat|put|rm PATH` reads (stdout), writes (stdin) or removes a file
  below the app's private `files/` directory through `run-as` (debug build
  only; PATH is relative with plain components). `sockets` prints the app's
  TCP connections in the device as `STATE LOCAL REMOTE` lines, read from
  `/proc/net/tcp*` by the app's uid. `pohunek ARGS...` runs the Pohunek CLI
  of the slot against the isolated daemon (`session new|rename|stop|rm`, ...);
  `--host` is refused. The CLI has no `notifications create`, so
  `pohunek notification create --title T [--body B] [--session ID] [--kind K]
  [--severity S] [--provider P] [--dedupe-key KEY]` sends `notification.create`
  on the daemon socket (kind `agent_blocked` or `approval_required`, the only
  kinds the inbox stores; default `agent_blocked`, severity
  `action_required`, provider `ui-agent`; a session-scoped create with a hooked
  provider such as `claude` is refused by the daemon), and `pohunek
  notification list|watch ...` is the CLI's `notifications` group. The daemon
  clears the attention records it projects itself: a session that enters `working`
  or ends resolves them with `notification_updated`. A record made with
  `notification create` stays `unread` (it is never resolved by the daemon), and
  the app drops its Needs you row once the session is removed. The debug build's `GestureDemoActivity` (open it with `am start -n
  dev.pohunek.companion/.debug.GestureDemoActivity`) is a scratch list for
  `drag`: rows `GestureDemo.row`, the current order in `GestureDemo.order`,
  and `GestureDemo.copy` puts that order on the clipboard.
- **Traffic counters.** `stats` prints one line per host and one for the app: in one call, the
  counters #357's background measurement was assembled by hand (#357, #426). `host=N bridge=ADDR
  open_bytes=N open_chunks=N relayed_bytes=N relayed_chunks=N`: `open_*` sums `/proc/<pid>/io`
  (`rchar`, `syscr`) of the `socat` children, one forked process per connection open at that moment,
  whose counters start at zero, so it is the payload that connection carried in both directions and
  the chunks it relayed since it opened. `relayed_*` is everything the bridge carried since it
  started: the kernel adds a reaped child's io accounting to the listener's, so the listener holds
  its own startup reads plus every connection that already closed — a `daemon.health` probe or a
  re-seed, each of which opens a connection of its own — once its child has exited and been reaped.
  `rchar` counts the bytes read and written, i.e. the relayed payload and not wire bytes with their
  framing; `syscr` counts read calls, one per relayed chunk (a chunk is one read call, not a protocol
  message), the proxy #357 used for the wake-ups the radio could have seen — not a radio
  measurement. It prints `host=N bridge=down` while
  that host's bridge is not running (after `net-drop`). `app package=... pid=N read_bytes=N
  read_calls=N write_bytes=N write_calls=N sockets=N` is the app's own `/proc/<pid>/io` through
  `run-as` (`rchar`, `syscr`, `wchar`, `syscw`) and the number of sockets `sockets` lists. Every
  counter only grows between resets, so two calls a minute apart give the interval: `open_*` starts
  again when its connection is replaced, `relayed_*` when the bridge is (`net-restore`), and the
  app's when the process is. Nothing here is a battery figure, and nothing here separates the app's
  foreground traffic from its background traffic. Isolated emulator runs only.
- **Notifications, services, Doze and the app's task.** These commands also
  refuse an owner-daemon or phone run. `notifications` prints the app's posted
  notifications as a JSON array, one object per record (`id`, `tag`, `key`,
  `channel`, `importance`, `title` and `text` of the private and of the public
  version, `ongoing`, `group`): the keys of the app's package come from `cmd
  notification list`, each record from `cmd notification get`, and a group
  summary is skipped. The list is `[]` while the app posts nothing, and it is
  read from the notification service, so `demo-mode on` changes nothing in it
  even though the demo asks SystemUI to hide the rows for screenshots.
  `notification-tap ID [TAG]` opens the shade and taps the row of that record,
  found by the title on the row's first line, so a test reaches a
  notification's content intent without coordinates; it names the record when
  there is none, and one whose row does not show the record's title on that
  line is not found; an id that several records share without a tag to pick one
  is refused with the tags it could mean. Two records can show the same title, and the rows carry
  nothing that names their record, so the shade's own order tells them apart:
  the i-th row titled TITLE belongs to the i-th record that shows it, and a
  disagreement fails instead of tapping another record's row (the rows of one title
  are paired while one viewport holds them all; rows that do not fit one are a
  disagreement, not a guess). The order and the rows are read from one shade: the
  command reads the key order before it reads the rows and requires it unchanged
  once the row is found, because a record cancelled and another record with the
  same title posted in between keeps every count the pairing checks equal and moves
  the rows under them, so it fails instead of tapping a row the pairing never read.
  That read is the last one before the press, so a shade that moves later than it is
  the window left; expanding a group or a row moves no key, because SystemUI lists a
  collapsed group's children too and the tree is what hides them.
  A collapsed group shows only its first children,
  and SystemUI reports no row at all for its other children, so neither a tap on
  a row nor a scroll reaches them: the command expands that group before it
  scrolls. The group is picked by the child count its expander badge reports
  against the number of records `notifications` shows in the record's group: that
  tells the record's own group from a group of another size, and it is the only
  thing the badge carries, so two collapsed groups of the same size are
  indistinguishable by it and the scan expands the topmost of them first. Nothing
  is pressed twice, at most eight groups are expanded, and each expansion starts
  the window again, so a group of the wrong size wastes one tap, not the scan, and
  a record in no group, or the only member of one, expands nothing (a row that is
  merely below the fold still reaches the viewport by scrolling alone). An
  expansion makes the list longer, so it starts the scan's window again: the rows
  it revealed need swipes of their own, and every read of the rows is a dump of
  the tree, which takes seconds. A row that sits in
  a collapsed group is not a tap target of its own, since a tap on it opens the
  group's summary, which stands for other records; the command expands the group
  by its own expander first. The tree reports only the rows the shade shows, so a row
  below the fold has no coordinates to tap: the command scrolls the shade's list
  with a bounded `input swipe` inside it until the row appears, and expanding a
  group re-reads the rows with the same scroll, because the expansion pushes the
  rows below it. A row that never comes into view fails naming the viewport
  rather than the record, with what the scan read: `the shade shows no row titled
  '<title>' within the viewport: after a drag up its list from Npx the tree shows
  no list, so no row below that position was read`, `... N drag(s) up left its
  list at Npx without a row below it`, or `the shade shows no row titled '<title>'
  within the viewport, and N swipe(s) up its list did not bring the row into it
  before the scan's 20s window ran out`, and each message adds `; while it showed
  its list, the shade showed a group, which hides its rows until it is expanded`
  when the tree showed a group summary at the start of the scan, or `; expanding
  the N-child group that hides its rows did not bring the row into the viewport`
  when an expansion was tried and did not help. `notification-action ID LABEL
  [TAG]` presses the centre of the action button whose text is `LABEL` in that
  record's own row, expanding collapsed rows first and scrolling a row that the
  expansion moved out of the viewport back into it; a label the record's row does
  not show fails naming the record and the labels it shows; a row without any
  action is reported as such.
  `permission grant|revoke notifications` runs `pm grant`/`pm revoke` for
  `android.permission.POST_NOTIFICATIONS`, reads the state back from `dumpsys
  package` and fails when it is not the requested one; a package that does not
  request the permission is refused before the call, because the platform
  records nothing for it (`pm` still exits 0). `doze on` reports the battery as
  unplugged and forces the device into deep idle, waiting until `dumpsys
  deviceidle get deep` reads `IDLE`; `doze off` unfreezes the device and resets
  the battery. `service` prints the app's running services as a JSON array
  (`service`, `foreground`, `foreground_id`, `types` named as `ServiceInfo`
  names the foreground service types, `manifest` for the all-types
  placeholder), `[]` while the app runs none, so "the service runs" and "the
  service stopped" are checkable. `kill-app` removes the app's task the way the
  recents swipe does, `am stack remove` on the stack that holds it, without
  `force-stop`; it prints the pid that is left and fails when the task is still
  listed, and a service and its notification outlive the task.
- **Background monitoring.** `Settings.monitoring` starts `SessionMonitorService` and keeps the live loops running with the app hidden;
  it is off by default, absent in demo mode, and disabled with `Settings.monitoringUnavailable` while no host is configured (still
  usable while it is on with every host gone, so the owner can stop it). With the switch on, `service` shows
  `dev.pohunek.companion/.monitoring.SessionMonitorService` with `foreground` true and types `data_sync`, `notifications` shows one
  record on the `monitoring` channel (importance 2, `ongoing`, "Monitoring N hosts", "C connected, U unreachable", or "No host
  reachable. Is NetBird connected?" while none is connected), and `app-file cat monitoring.json` reads
  `{"version":1,"enabled":true}`. `background` then keeps the loops running on the background intervals: the `sockets` connections
  are new ones (the mode change restarts every loop) and the log shows one `live.connecting` and one `live.seeded` per host at that
  moment instead of a `live.reseeded` on the old stream, with `background`/`foreground` each costing one reconnect and one re-seed
  per host. `kill-app` keeps the service, its notification and the connection, and `net-drop`/`net-restore` switch the notification
  text between the counted and the unreachable one within the liveness bound. The notification's action row (`android:id/action0`,
  "Stop") is pressed by `notification-action 1 "Stop"`, which ends the service, the connection, the record (`notifications` `[]`) and
  the switch (`monitoring.json` off). With the switch off, `background` closes the connections as before.
  Revoking the notification permission (`permission revoke notifications`) removes the app's notifications and keeps the service, the
  connections and the switch (`monitoring.json` still on); Settings shows `Settings.monitoringPermission` with the button
  `settings_monitoring_permission_open`, which opens this app's notification settings, and granting it again posts the waiting
  sessions at the next pass. A process killed with `run-as dev.pohunek.companion kill -9 PID` is restarted by the system for the
  sticky service: the log has `monitoring.exit_reason` with a state (`signaled`, `anr`, `low_memory`, `package_updated`, ...) and the
  loops reconnect and re-seed with only the launcher on screen.
- **Needs-you notifications.** With the switch on, each session of the Needs-you section has one record on the `needs_you` channel
  (importance 4, the session's display name as the title, `<host> · Needs you` as the text, the group
  `dev.pohunek.companion|g:needs_you`, and no public version, so the lock screen shows the same content as the shade),
  plus one group summary
  (`needs_you:summary`, "N sessions need you", no text, flagged `GROUP_SUMMARY`) while two or more wait, which `notifications`
  skips and which therefore never competes with the `monitoring` record that carries the same title; the `monitoring` record's
  title counts the same sessions ("N sessions need you") and its text keeps the host counts. The taps are found by title with `notification-tap`, which
  reaches the row of the session its id and tag name even while another session's record shows the same name, since the shade's
  own order pairs those rows with the records (the rows carry neither):
  `app-file cat logs/app.log` has `needs_you.apply` with `posted`, `updated`, `restored` and `cancelled` counts whenever a pass changed a
  record, and `state: no_permission` while the notification permission is off (the counts are then the decision, not what the phone
  shows).
  A session that leaves Needs you while its host is connected (it works again, ends, or is removed) loses its record: stop it with
  `pohunek session stop ID` and the log has `live.owner_state` `NeedsOwner` to `Ended` and `cancelled 1`. A pass after a re-seed, a
  reconnect, `kill-app` or a restarted service posts nothing for the same wait (`attention_changed 0` and no `needs_you.apply` line),
  and `net-drop` past the grace keeps the records untouched. A worker below an isolating parent (`start --showcase --attention-tree`)
  has no record while `plain-worker` has one. Open the session's terminal and press back: the record is cancelled while the terminal
  is on screen and `needs_you.apply restored 1` brings it back without a sound once the terminal is closed. Without the notification
  permission nothing is posted and nothing throws.
  The notifications are public, so a locked device shows the same title and text as the shade. The emulator's lock screen is
  reached with `podman exec pohunek-ui-agent-slot-N adb -s SERIAL shell locksettings set-disabled false` followed by
  `input keyevent KEYCODE_SLEEP` and `input keyevent KEYCODE_WAKEUP`: `dumpsys window` then has `mDreamingLockscreen=true` and the
  keyguard is showing, and `tree` (which dumps the lock screen's own `com.android.systemui` window) has the session's display
  name as `android:id/title` and `<host> · Needs you` as `android:id/text`. The record stays public in `notifications`
  (`public_title` and `public_text` are absent) and `dumpsys notification` shows `vis=PUBLIC`.
- **Drag to reorder.** In My groups a long press on a session row (outside Needs you) or on a group header lifts it: `SessionList.dragGhost`
  follows the finger above the touch point, the source stays dimmed in place and `SessionList.dropIndicator` marks the landing (a line
  between entries, or a tint over a header). `ui-agent drag SessionList.row N --to SessionList.row M [--after]`: the top half of a row
  lands before it, the bottom half after it (no flag drops on the exact centre, which is the bottom half); a header receives a session at
  the end of its group; a dragged group lands before a header's top half and after its bottom half or rows. Needs you, the derived views
  and the New group button are neither sources nor targets there (a long press opens `RowSheet`). Within a group a drop is local (no
  `companion.group` write); into another group it writes the key like "Move to group". Near the top or bottom edge of the list it scrolls,
  so a drop target there is not stable: keep targets away from the edges. The app log has `layout.session_moved` and `layout.group_moved`.
  To observe a drag, set `gesture_drag_step_ms` to 1500 in a local, uncommitted `config/dev.toml` (the drag then takes about 19 s) and
  `screenshot` or `tree` meanwhile; a session created with `ui-agent pohunek session new` in that window does not move the drop.
- **New session.** `SessionList.newSession` (the button over the list) and `RowSheet.newSessionHere` (host, project and group of the
  row preselected) open `NewSession.form`: `NewSession.host` per followed host (a peer on another protocol is a disabled
  `NewSession.hostIncompatible`), `NewSession.loading` or `NewSession.loadError` with `NewSession.retry` for the selected host,
  `NewSession.projectSearch` and one `NewSession.project` per project (shown as soon as `project.list` answers), one `NewSession.agent`
  chip per agent (a launchable one first; `NewSession.agentNote` names why another cannot start), `NewSession.name`,
  `NewSession.templateBlank` and one `NewSession.template` per static template of the selected project (`NewSession.templateLoading`,
  `NewSession.templateError` for a template that cannot be used), `NewSession.prompt`, `NewSession.advanced` (Blank only; opens
  `NewSession.branch`, `NewSession.baseBranch` and `NewSession.worktreeNote` when the host has no git or no worktrees), `NewSession.attach` (open the terminal after creating; starts as `attach_after_create` in `config.xml`),
  `NewSession.create` (disabled while `NewSession.blocker` gives a reason), `NewSession.notice` (the daemon's refusal, an error that may have come after the session was recorded, a request that never
  left, an unconfirmed create or an unconfirmed prompt) and `NewSession.back`. Scroll with `swipe NewSession.form up`; `click TAG N` counts
  from 0. A create the daemon did not answer within `create_timeout_ms` is shown as unconfirmed and Create stays disabled: write
  `{"version":1,"overrides":{"create_timeout_ms":30}}` with `app-file put settings.json` and `restart` to force it against the isolated
  daemon (a response takes about 100 ms), then `pohunek session list` shows exactly one new session; the daemon's own log records no
  requests. Templates are files of the project: write `.pohunek/templates.toml` (`[template.NAME]` with `agent`, `prompt`, optional
  `base_branch`), `.pohunek/actions.toml` (`[action.NAME]` with `template`, `provider = "none"`, optional `branch`) and
  `.pohunek/prompts/PROMPT.tmpl` into the project's work directory with `podman exec pohunek-ui-agent-slot-N` (the showcase projects are
  git repositories under `/tmp/ui-agent/iso/work/`), check them with `ui-agent pohunek project actions ID`, and read a branch with
  `ui-agent pohunek session inspect ID`. The app log has `new_session.choices_loaded`, `new_session.choices_failed`, `new_session.templates_loaded` and `new_session.templates_failed` (a count or the error code), `new_session.template_loaded`, `new_session.template_refused` and `new_session.template_failed` (no template name), `new_session.create`, `new_session.created`,
  `new_session.create_refused` (a prompt too large for a control line), `new_session.create_failed` (error code only),
  `new_session.prompt_pending` (the daemon holds the prompt behind the agent's startup dialog), `new_session.prompt_unconfirmed`, `new_session.attach_skipped` (the new session was not running yet) and
  `new_session.group_skipped` (the requested group's name was not a valid `companion.group` value, so none was sent; error code only); none carries a name or a prompt.
  "New session here" on a row of a group other than Inbox sends `companion.group` in the `session.new` metadata (read it back with
  `pohunek session list --json`); `SessionList.notShared` marks a row whose group is only on this phone and
  `SessionDetails.value.group` reads `only on this phone`.
- **Terminal.** Tapping a `SessionList.row` of a running session opens `Terminal` full
  screen: `Terminal.view` is the terminal (tap it before `type` or `key`), `Terminal.status`
  and `Terminal.error` (with `Terminal.back`) float over it while connecting, while
  reconnecting (`Terminal.status` reads "Reconnecting (attempt N)", `Terminal.back` leaves)
  or after a final failure. After `net-drop` the status appears within the liveness bound and
  `net-restore` re-attaches on its own, within `reattach_max_ms`; `host-stop` loses the
  session's runtime in the isolated daemon (its workers are children of the daemon), so the
  terminal ends with a final message there; `kill -STOP`/`-CONT` of `pohunekd` in the slot
  container freezes the daemon without losing the sessions. System back detaches and returns to the list (the daemon records
  `attach_closed`; press it twice while the soft keyboard is open, the first press hides
  it, and never past the list, which leaves the app). An external or
  starting session, and an ended one that is not resumable, opens nothing and shows `SessionList.refusal` or `SessionList.resumeNote` (`SessionList.refusalDismiss`
  clears it). `screen` and `session-screen ID` work on it (see "Screen dumps"), and
  rotation resizes the PTY in place.
- **Screen dumps.** `screen` writes the visible grid of the open `Terminal` as text through
  a debug-only broadcast receiver (absent from release builds) and `session-screen ID` prints
  the isolated daemon's rendering of the same session; both are trimmed of trailing whitespace
  and blank lines, so `diff` compares them, and `session-screen ID --size` prints the PTY size
  as `COLSxROWS`. `screen` fails with a message when no terminal is open. It can print session
  content: on `--owner-daemon` or `--device phone` runs it is not publishable. Rotation is
  handled in place and sends `session.resize`. The debug build's `TerminalDemoActivity`
  (`am start -n dev.pohunek.companion/.debug.TerminalDemoActivity`) shows a terminal on a local
  demo session without a daemon.
- **Phone.** `--device phone` uses the adb Wi-Fi address in
  `UI_AGENT_PHONE_ADB=HOST:PORT` instead of an emulator and never changes the
  phone's settings. Pair it once with `scripts/dev --android-home adb pair
  HOST:PAIRING_PORT` (the key persists in the Android home volume). With
  `--owner-daemon` no daemon or bridge starts and the app uses the daemons it is
  configured for, which an emulator cannot reach: use it with `--device phone`.
  Both are exercised only by the owner (#16).
- **Cleanup.** After `stop`, `podman ps -a` shows no `pohunek-ui-agent-slot-*`
  container and `pgrep -af 'qemu|pohunekd|socat'` shows nothing of the run.
  The slot's AVD copy is gone from the volume (`slots/` is empty). A slot that
  died without `stop` leaves its copy until that slot number starts again. The
  AVD volume is shared and kept; remove it with `podman volume rm
  pohunek-companion-android-avd` when no slot is running.

### Protocol client check

`:protocol` has a hand-run check (`protocol/src/manual`, not part of the suite)
that sends `daemon.health` and `session.list` through the real client. The
bridge listens on the loopback of the run's own slot container, so the check
runs there with a classpath built by one `scripts/dev` call:

```bash
CP=$(scripts/dev ./gradlew -q :protocol:manualClasspath | sed -n 's/^MANUAL_CLASSPATH=//p')
podman exec -w "$PWD" pohunek-ui-agent-slot-N java -cp "$CP" \
  dev.pohunek.companion.protocol.manual.ListSessionsCheckKt 127.0.0.1:PORT CONNECT_MS REQUEST_MS
```

`PORT` is the bridge port from `scripts/ui-agent status`. The check prints ids,
agents, and states only; scan any output for paths before publishing it.

`AttachCheckKt` (same classpath and invocation, arguments `HOST:PORT SESSION_ID
CONNECT_MS REQUEST_MS`) attaches to a synthetic session with a 100x30 view, types
`echo hi`, resizes to 60x20, and detaches through the real client, printing byte
counts and the printable output.

### Measurements

Network and wake-up figures of a background-cost measurement are the per-host relay counters the
slot's bridge reports, which `scripts/ui-agent stats` prints (#357, #426): the payload and the read
calls of the bridge per host, plus the app's own `/proc/<pid>/io` and its socket count. The AVD
attributes no battery to the app, so `dumpsys batterystats` gives no per-uid network or CPU numbers
here and is not used (#426).

Measured on the owner's machine (24 threads, 60 GiB, KVM), API 36 `google_apis`
x86_64 emulator, 720x1600, 2 cores and 2 GiB RAM, container limit 4 CPUs and
10 GiB, two slots running:

| What | Result |
|---|---|
| AVD creation, once: cold boot, settle, snapshot save | 40 s |
| Cold boot without snapshot | 16 s |
| Per-slot AVD copy (`slot_avd_secs`; full copy, the emulator's NOCOW files cannot be reflinked) | 0.5 to 9 s |
| Boot from the quick-boot snapshot (`boot_secs`) | 3 to 4 s alone, 10 s while two slots start and copy at once |
| `start` end to end, two worktrees at once, warm Gradle cache | 35 s |
| `start` end to end, second worktree after the first is up | 22 s |
| `assembleDebug` incremental, one debug source file changed | 9 s (6 to 7 s when nothing changed) |
| Slot idle (terminal demo screen) | 0.06 cores, 4.3 GiB container memory |
| Slot busy (alt-screen animation, repeated taps) | 0.9 cores |

CPU is the delta of the container's cgroup `cpu.stat` over the interval, not
`podman stats` (which reports a lifetime average).

## Published evidence

The repository is public. Screenshots, logs, and PR or issue text must not show
the owner's real sessions (names, ids, working directories, Work links) or any
host name, overlay address, or token.

- `scripts/ui-agent start` (the default) runs the app against an isolated
  Pohunek daemon with synthetic sessions in its own temporary directories.
  Everything published comes from this mode.
- `--owner-daemon` and `--device phone` connect to the owner's real daemons or
  phone. Describe what was checked in words only; never attach or paste their
  screenshots, element trees, logs, or session lists. Do not tap rows or edit
  anything through them.
- Raw `tree`, `find`, and `log` output can contain session names: treat it like
  a screenshot.

### Screenshots

`scripts/capture-screenshots` writes the public screenshot set to
`docs/screenshots/`: `<id>.png` per entry of `shots.json` (id, caption, alt) and
`manifest.json` (`schema` 1, `appTree` = `git rev-parse HEAD:app/src/main`,
`device` from `emulator_screen`, per shot `id`, `file`, `caption`, `alt`,
`width`, `height`, `sha256`). It takes no option, starts its own
`ui-agent start --showcase` run (and fails if the worktree already has one),
adds both showcase daemons as hosts ("Showcase" and "Second host"; the steps are
`scripts/showcase-prelude`, which other captures source), forces the dark theme
(`ui-agent night on`) and a fixed status bar (`ui-agent demo-mode on`: clock
10:00, full battery and wifi, no notifications; the command fails if the clock
does not read it), sets `idle_threshold_secs` to a few seconds through
`settings.json` so the showcase's idle sessions show as Idle, then stops the
run. The showcase dataset carries the "New session" templates of
`pohunek-companion` and a `netbird` that reports no peers (no discovery failure
on Hosts); the groups shot assigns owner groups through `companion.group`. It refuses to run with uncommitted
changes under `app/`, and fails naming the id when `shots.json` and the capture
steps in the script disagree. A new shot is a `shots.json` entry plus a
`shot_<id>` function. Open every PNG before committing the set: each must show
the intended screen with showcase data only. Run it before tagging a release.

### Demo video

`scripts/capture-video` writes the public demo video to `docs/media/`: `demo.webm`
(VP9), `demo.mp4` (H.264 High), `poster.png` and `manifest.json` (`schema` 1, the
format pohunek.dev reads: `appTree`, `device`, `poster`, `width`, `height`,
`durationMs`, `alt`, a `description` line per scene, and per file `file`, `type`,
`codecs`, `bytes`, `sha256`). Like `capture-screenshots` it owns its
`ui-agent start --showcase` run, sources `scripts/showcase-prelude`, takes only `--keep-raw DIR`
and needs a clean `app/`. It records one clip per scene with `ui-agent record`, cuts
each clip's static head and tail, adds fixed holds, joins the clips at a constant
30 fps and 720 px, and fails when the first and last frame differ (the video
loops). `scripts/check-media` holds the size and length budgets (WebM 2.5 MB, MP4
3.5 MB, poster 250 KB, 35 s), checks files against the manifest and runs on the
`capture-video` output before `docs/media` is replaced. Before it records it waits (at most `quiet_wait_secs`) for a quiet host: no other
`ui-agent` slot and a low load average. The terminal fling clip is gated on frame
pacing: the raw recording's frame intervals (p95/p99) and, on the converted 30 fps clip, the scroll
offset of every frame (`scripts/scroll-pacing`, needs python3 with numpy): the median
step-to-step deviation and the largest deviation among the peak-speed steps, where a single dip
shows; a stalled or repeated frame between two moving steps stays inside its burst and counts as a dip.
The list scroll clip is gated only on a stalled or repeated frame inside a scroll burst (an injected
drag is uneven by itself, so no peak-step rule applies to it). Outside the limits in the pacing block of `scripts/capture-video` the clip is recorded again, and
after `pacing_attempts` the command fails, so a juddering clip is never written. The numbers are
printed; quote them when judging scroll smoothness. The recorder stamps frames with jittering times
(12 to 33 ms between frames the display shows 1/60 s apart, each frame's content advancing evenly), and
a conversion that picks frames by those times turns one late stamp into a 0.5x then 1.5x step. Before the
conversion, frames closer than `retime_gap_ms` are therefore placed on the `retime_hz` grid in recording
order; larger gaps keep their time and a frame whose content jumped still jumps, so a real dropped frame
stays visible to the gate. Touches (the emulator draws none) are composited by `scripts/touch-overlay`,
which finds each tap's pressed state or result in the clip itself and fails when a gesture has no onset.
`--keep-raw DIR` keeps the raw recordings and gesture logs for offline work. A scene is a `scene_*` function and a `clips`
entry. Review the frames before committing the set: only showcase data may appear.

## CI

`.github/workflows/ci.yml` has one job named `ci`: it builds the same container
image and runs `scripts/gates`. It is the only required status check once the
owner adds it to the `main` ruleset (agents may not change rulesets).

Keep CI fast: before adding a job or a step, measure its cost on a PR run and
state it in the PR. A slow or flaky CI is a bug: file it.

## Changelog

`scripts/test-changelog` checks the changelog tooling against the contract
fixtures in `tests/changelog/fixtures`, byte for byte, and `scripts/changelog
check` validates the fragments. The `changelog` workflow runs both on every pull
request. They run on the host runner, not in the toolchain container, because
the tooling needs only bash, git and coreutils. They are not part of
`scripts/gates`; run them locally before pushing a change to `scripts/changelog`
or to a fragment.

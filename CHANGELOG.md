# Changelog

User-facing changes of Pohunek Companion Android, newest version first. Each
section is folded from the fragments in `changelog.d/` when its release is prepared.

## 0.1.0-pre.17 - 2026-12-10

### Added

- Background monitoring in Settings keeps the session list's live connections open while the app is closed, with a permanent notification that shows how many hosts are reachable and can stop monitoring. ([#352](https://github.com/pohunekd/pohunek-companion-android/issues/352))
- While background monitoring runs, each session that needs you gets its own notification, with the session name and host, and it disappears when the session no longer waits for you. Tapping one opens the app. ([#353](https://github.com/pohunekd/pohunek-companion-android/issues/353))
- Tapping a needs-you notification now opens that session's terminal, from any state of the app: with the app in the background, after it was closed by the system, and on a cold start. The session list stays below the terminal, so Back returns to it, and a tap replaces an open terminal or form instead of stacking on top of them. A session that was removed, or a tap whose extras name no known host or session, leaves the session list open with a short note. ([#354](https://github.com/pohunekd/pohunek-companion-android/issues/354))
- Declare the Android 17 local network permission and ask for it on the Hosts screen. A host that Android keeps off the local network now shows that reason instead of a bare timeout. ([#359](https://github.com/pohunekd/pohunek-companion-android/issues/359))

### Changed

- Hosts on Pohunek 0.46 are supported, and a host that reports dropped subscription events refreshes the session list at once instead of at the next periodic re-seed. ([#344](https://github.com/pohunekd/pohunek-companion-android/issues/344))
- A needs-you notification shows the session's name, its host and what it waits for on the lock screen too, not only in the notification shade. ([#388](https://github.com/pohunekd/pohunek-companion-android/issues/388))

### Fixed

- Removing a host on the Hosts screen now also forgets where its sessions sat in the groups, so the app keeps no data of hosts you stopped following and adding that address again starts from an empty arrangement instead of the old one. ([#105](https://github.com/pohunekd/pohunek-companion-android/issues/105))
- A new session whose answer was lost is now looked up by a launch key, so the form says whether it was created instead of leaving the outcome unknown: it names the session when the daemon recorded it, and lets you create the session again when the daemon lists none. ([#111](https://github.com/pohunekd/pohunek-companion-android/issues/111))
- Exporting the logs no longer stalls the app while a very large log is copied. ([#120](https://github.com/pohunekd/pohunek-companion-android/issues/120))
- Moving a session into a group whose rename or delete is still writing its members is now refused up front, with the note the list already shows for an edit it cannot apply, instead of writing the group name to the session and making a deleted group reappear. ([#135](https://github.com/pohunekd/pohunek-companion-android/issues/135))
- A session you put in Inbox by hand is now recorded as `Inbox`, so the rules of other clients keep leaving it there. ([#138](https://github.com/pohunekd/pohunek-companion-android/issues/138))
- Background monitoring now stops cleanly when Android ends its `dataSync` service at the daily time limit: the app no longer crashes, one notification says monitoring is paused and how to resume it, the sessions that need you stay listed as possibly out of date, and opening the app starts monitoring again. ([#356](https://github.com/pohunekd/pohunek-companion-android/issues/356))
- A host with many sessions or projects is read page by page, so its list shows up instead of failing with a list-too-large answer, and the page size and the bounds of one walk are settings. ([#369](https://github.com/pohunekd/pohunek-companion-android/issues/369))
- A session whose last turn ended on a provider error no longer looks idle: its row reads "Turn failed" and the session details name the reason class and when the program reported it. ([#370](https://github.com/pohunekd/pohunek-companion-android/issues/370))
- Rotating the phone no longer moves the terminal of a session another client owns. The terminal says that it is viewing only and names the client that owns the session. ([#374](https://github.com/pohunekd/pohunek-companion-android/issues/374))
- Removing a host on the Hosts screen no longer leaves that host's session placements behind when the app stops right after the removal. ([#384](https://github.com/pohunekd/pohunek-companion-android/issues/384))
- A `files/settings.json` that cannot be read, or that holds a value the app refuses, no longer ends the app at launch: the configuration screen names the problem and offers to discard the saved settings, and the app returns to the session list without losing its hosts, layout or other data. ([#390](https://github.com/pohunekd/pohunek-companion-android/issues/390))
- The terminal drops the view-only banner once the daemon makes it the owner of the session, without waiting for a rotation. ([#401](https://github.com/pohunekd/pohunek-companion-android/issues/401))
- Demo mode shows the synthetic sessions again instead of staying on "Loading sessions": its own live loops run while the demo is active and the app is visible. ([#412](https://github.com/pohunekd/pohunek-companion-android/issues/412))

## 0.1.0-pre.16 - 2026-11-30

### Added

- The app now supports Pohunek v0.45.0 hosts. When New session sends a prompt that the agent holds behind a startup dialog, the app opens the terminal, or tells you to answer the dialog there, instead of reporting the prompt as delivered. ([#338](https://github.com/pohunekd/pohunek-companion-android/issues/338))
- Session details show a "First prompt" line while the prompt still waits for you to answer the agent's startup dialog, and when it was not delivered, with the reason. ([#339](https://github.com/pohunekd/pohunek-companion-android/issues/339))

## 0.1.0-pre.15 - 2026-11-24

### Added

- A fresh install offers **Try the demo** on the Hosts screen: synthetic sessions on two made-up hosts, with no network. **Leave demo** on the Hosts screen ends it. ([#322](https://github.com/pohunekd/pohunek-companion-android/issues/322))
- In the demo, opening a session shows a terminal with a scripted run; nothing is sent anywhere. ([#323](https://github.com/pohunekd/pohunek-companion-android/issues/323))
- In the demo, a banner marks the synthetic data, and actions that need a Pohunek host say so instead of failing. ([#324](https://github.com/pohunekd/pohunek-companion-android/issues/324))

## 0.1.0-pre.14 - 2026-11-16

### Fixed

- The Project chip in the filter bar keeps its label when the Sub-sessions chip is shown; the chips scroll sideways when they do not all fit. ([#307](https://github.com/pohunekd/pohunek-companion-android/issues/307))
- The picked project on the filter bar's Project chip shows a longer name instead of cutting it to a few letters, and the scrolling chip row fades at the edge that has more chips beyond it. ([#311](https://github.com/pohunekd/pohunek-companion-android/issues/311))

## 0.1.0-pre.13 - 2026-11-16

### Added

- The New session agent picker lists your profiles by their labels and hides the ones meant for agents or hidden from pickers behind "Show all agents"; session rows and details show the label too (Pohunek v0.43.0 hosts). ([#263](https://github.com/pohunekd/pohunek-companion-android/issues/263))
- New session shows a picker for each option a host profile declares, such as model, effort or mode, with the defaults preselected and the choices the host cannot run disabled with their reason. A session's details list the choices it launched with. ([#264](https://github.com/pohunekd/pohunek-companion-android/issues/264))
- Sessions that another session spawned fold under their parent, which shows how many sub-sessions it has and expands them in place; the Sub-sessions chip in the filter bar shows every session in its own place again. ([#265](https://github.com/pohunekd/pohunek-companion-android/issues/265))
- A session row shows how many of its sub-sessions, at any depth, wait for you, unless the nearest ancestor that flags attention isolation withholds them. ([#266](https://github.com/pohunekd/pohunek-companion-android/issues/266))

### Fixed

- A session list refresh no longer lets a delayed activity update that the refresh already includes show an older activity on a row. ([#262](https://github.com/pohunekd/pohunek-companion-android/issues/262))
- The app no longer declares support for 32-bit ABIs (armeabi-v7a and x86), where its terminal library cannot load, so 32-bit-only devices are no longer offered it. ([#274](https://github.com/pohunekd/pohunek-companion-android/issues/274))

## 0.1.0-pre.12 - 2026-11-15

### Added

- The app now works with Pohunek v0.43.0 hosts. A session below a parent that isolates attention (`pohunek.attention.children=isolate`) no longer appears in Needs you or its counts, even while it waits for its manager; its own row still shows its state. ([#261](https://github.com/pohunekd/pohunek-companion-android/issues/261))

## 0.1.0-pre.11 - 2026-11-12

### Changed

- The terminal's jump-to-bottom button is now a larger accent-coloured circle that stands out on any theme, and TalkBack offers it as a "Jump to bottom" action. ([#252](https://github.com/pohunekd/pohunek-companion-android/issues/252))

### Fixed

- A session whose state the app does not recognize, for example from a newer Pohunek host, no longer blanks the host's session list or drops that session's updates. ([#255](https://github.com/pohunekd/pohunek-companion-android/issues/255))

## 0.1.0-pre.10 - 2026-11-10

### Changed

- **Breaking:** The app now connects to hosts running Pohunek 0.41 and no longer connects to hosts on an older Pohunek, which refuse it until they are upgraded. ([#245](https://github.com/pohunekd/pohunek-companion-android/issues/245))
- A host that runs a Pohunek older than 0.41 now says "Runs an older Pohunek (protocol 4). Upgrade it to Pohunek 0.41 or newer." instead of showing a raw `version_mismatch` refusal, and a host on a newer protocol says to update the app. The same applies to hosts found by discovery, and an upgraded host connects by itself. ([#246](https://github.com/pohunekd/pohunek-companion-android/issues/246))

## 0.1.0-pre.9 - 2026-11-06

### Fixed

- The session list shows a project's name instead of its id for sessions that appear while the app is open, without waiting for Refresh. ([#197](https://github.com/pohunekd/pohunek-companion-android/issues/197))
- The Clear button in the session list filter bar stays fully on screen on narrow phones when State, a project and a host are all set. ([#234](https://github.com/pohunekd/pohunek-companion-android/issues/234))
- A terminal fling no longer shows one short scroll step at the moment the finger lifts; the scroll carries on at the release speed. ([#238](https://github.com/pohunekd/pohunek-companion-android/issues/238))
- A terminal fling no longer jumps a double step when the finger lifts in the same frame as its last move. ([#240](https://github.com/pohunekd/pohunek-companion-android/issues/240))

### Security

- Host keys in the exported log are now derived with a secret that stays on the phone, so a shared log can no longer be used to confirm a host's address. Log lines written by earlier versions are removed on upgrade. ([#121](https://github.com/pohunekd/pohunek-companion-android/issues/121))

## 0.1.0-pre.8 - 2026-11-06

### Added

- The project picker lists the projects you chose last first, per view, so the projects you switch between are two taps away. The number is the new recent_projects_size setting. ([#203](https://github.com/pohunekd/pohunek-companion-android/issues/203))

### Changed

- The session list top bar shows the Pohunek logo, and Refresh, Hosts and Settings are in the More options menu instead of four text buttons. ([#198](https://github.com/pohunekd/pohunek-companion-android/issues/198))
- The view switch (My groups, By state, By project, By Work item) is a menu on the title of the session list, which frees the row of view chips for sessions. ([#199](https://github.com/pohunekd/pohunek-companion-android/issues/199))
- Search lives in a bar at the bottom of the session list, next to the keyboard and within thumb reach, instead of the top bar. ([#200](https://github.com/pohunekd/pohunek-companion-android/issues/200))
- The state filter is a State chip in the bottom bar that opens a sheet with the number of sessions per state, and a Clear button resets the view's filters in one tap. ([#201](https://github.com/pohunekd/pohunek-companion-android/issues/201))
- The project filter is a Project chip in the bottom bar that opens a searchable list of projects with their session counts, so a project among many is reached in a few taps. ([#202](https://github.com/pohunekd/pohunek-companion-android/issues/202))
- The host filter is a Host chip in the bottom bar that opens a sheet with the connection and session count of each host, so no filter row scrolls sideways any more. ([#204](https://github.com/pohunekd/pohunek-companion-android/issues/204))
- Hosts that are reconnecting share one status line above the session list, and tapping it opens the Hosts screen; a refused connection keeps its own line. ([#205](https://github.com/pohunekd/pohunek-companion-android/issues/205))
- The bottom filter bar slides away while the session list is scrolled down and comes back on any scroll up, so the list has the full height for reading. It stays while the keyboard is open or TalkBack is on. ([#206](https://github.com/pohunekd/pohunek-companion-android/issues/206))

## 0.1.0-pre.7 - 2026-10-31

### Changed

- The terminal draws text and backgrounds in runs instead of cell by cell, which makes each redraw cheaper and scrolling smoother. ([#183](https://github.com/pohunekd/pohunek-companion-android/issues/183))

### Fixed

- Scrolling the terminal history while output is arriving is smoother: the grid is drawn once per display frame instead of up to four times. ([#183](https://github.com/pohunekd/pohunek-companion-android/issues/183))
- A program that repaints the screen in synchronized-output mode, such as Claude Code, no longer shows half-drawn frames in the terminal. ([#183](https://github.com/pohunekd/pohunek-companion-android/issues/183))
- Keystrokes and scrolling in the terminal reach the host without waiting for network acknowledgements, so input feels smoother over Wi-Fi. ([#183](https://github.com/pohunekd/pohunek-companion-android/issues/183))
- Scrolling a full-screen program such as Claude Code by touch now sends one evenly spaced scroll step at a time instead of bursts, so it scrolls steadily on any display rate. ([#183](https://github.com/pohunekd/pohunek-companion-android/issues/183))

## 0.1.0-pre.6 - 2026-10-31

### Added

- After the app was closed by Android, the session list opens with each host's last known sessions, dimmed, instead of a loading screen; they turn live when the host answers and never count as needing you before that. ([#178](https://github.com/pohunekd/pohunek-companion-android/issues/178))

### Fixed

- A session list that stopped receiving live updates because its connection to the daemon died silently now reconnects at the next periodic refresh instead of staying stale. ([#83](https://github.com/pohunekd/pohunek-companion-android/issues/83))
- Idle sessions stay Idle and the list no longer redraws when you switch apps or the connection drops and returns, as long as nothing changed on the host. ([#86](https://github.com/pohunekd/pohunek-companion-android/issues/86))
- A host is shown as unreachable only after 10 seconds without a connection, so switching apps or a short network drop no longer greys out the session list; the time is the new `unreachable_grace_ms` setting. ([#161](https://github.com/pohunekd/pohunek-companion-android/issues/161))
- After a short network drop the session list reconnects within seconds, even when another drop happened half a minute earlier. A new setting, `backoff_reset_ms`, sets how long a connection must hold before the reconnect wait starts over. ([#162](https://github.com/pohunekd/pohunek-companion-android/issues/162))
- A single slow health check or failed refresh no longer drops a healthy connection to a host on a poor network. Two new settings, `liveness_failures` and `liveness_retry_ms`, set how many failures in a row end the connection and how soon the next check follows. ([#163](https://github.com/pohunekd/pohunek-companion-android/issues/163))
- When Wi-Fi, mobile data or the VPN comes back, the session list reconnects at once instead of waiting out the rest of its reconnect delay. ([#164](https://github.com/pohunekd/pohunek-companion-android/issues/164))
- The Needs you section stays in view when it comes back after a reconnect, instead of sitting above the visible part of the list. ([#168](https://github.com/pohunekd/pohunek-companion-android/issues/168))
- A host whose name lookup hangs now times out after the connect timeout instead of stalling the connection attempt. ([#175](https://github.com/pohunekd/pohunek-companion-android/issues/175))

## 0.1.0-pre.5 - 2026-10-30

### Fixed

- Scrolling the terminal follows the finger smoothly instead of jumping a row at a time, and a swipe over a full-screen program such as Claude Code now sends its wheel input at a steady, per-frame pace. ([#154](https://github.com/pohunekd/pohunek-companion-android/issues/154))

## 0.1.0-pre.4 - 2026-10-27

### Fixed

- Swiping in the terminal now scrolls full-screen programs such as Claude Code: the swipe reaches the program as mouse wheel input or arrow keys, as in a desktop terminal, and still scrolls the local history for ordinary output. ([#151](https://github.com/pohunekd/pohunek-companion-android/issues/151))

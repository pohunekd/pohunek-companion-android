---
kind: changed
---
On a daemon that advertises heartbeat support (Pohunek 0.46 and later) the live connection now asks the daemon for a heartbeat and ends a subscription that stays silent for longer than the heartbeat interval plus the probe timeout, so a dead connection is replaced within seconds instead of waiting for the next periodic re-seed to notice a missed change. Hosts without heartbeat support keep the previous behaviour.

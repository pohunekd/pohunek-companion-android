---
kind: added
---
Three settings now control how often the monitoring service checks its hosts while the app is not visible: the background re-seed interval, the background probe interval for hosts that cannot send heartbeats, and the heartbeat interval asked from a host that can. Their defaults keep the background quiet, and the app returns to the foreground intervals with one re-seed when you open it.

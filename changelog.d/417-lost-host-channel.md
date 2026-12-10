---
kind: added
---
A new notification channel "Monitoring lost a host" posts one quiet notification when background monitoring cannot reach a host it had reached for longer than `lost_host_threshold_secs`, and removes it when the host is back. The channel is off by default; turn it on in the app's notification settings to be told.

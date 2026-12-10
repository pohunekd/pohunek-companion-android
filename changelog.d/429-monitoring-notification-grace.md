---
kind: fixed
---
The monitoring notification keeps counting a host as connected while its connection reconnects, so switching away from the app no longer reports that nothing is reachable. A host is reported unreachable only after the grace period.

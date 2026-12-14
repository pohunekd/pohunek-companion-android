---
kind: fixed
---
Moving a session whose daemon cannot store its group (an external session, or one whose runtime the host cannot launch) now keeps the group you moved it to when another client had already placed it in a group: that key no longer moves it back, and a group you rename or delete no longer reappears from it. The local group holds for as long as the key is there.

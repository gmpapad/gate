# Gate

A phone that asks what you came for. Personal Android app for a Pixel 7 Pro.

- **WhatsApp / Messenger** open only when someone on your list wrote, a chat piled up, or someone calls.
- **Instagram, YouTube, Vinted, Temu** (apps or sites in Firefox) ask why and for how long. "Open anyway" after 15 seconds.
- **Night lock** 03:00 to 07:00. Calls, alarms, maps still work. 150 typed words to unlock early.
- **Morning ritual** from 07:00: write at least 120 words and tap Save to Notes (one journal entry per day, edits replace it), then sit 7 minutes on Gate's own timer. One skip a week.
- **Rapid use**: 5 launches of restricted apps (apps set to "wait" or messaging) within 3 minutes start a 3-minute break, before the 5th app opens. Counted across restarts.
- **Messaging**: WhatsApp and Messenger open freely up to 3 times in 10 minutes each; the 4th open shuts that app (and feeds) for 20 minutes. Calls always pass.
- **Order of rules**: emergency exit > calls > night lock > rapid-use break > morning ritual > messaging limit > feed lock > wait gate.
- **Reliability**: Gate re-checks the app on screen every 10 seconds and after any restart. If its screen doesn't appear over a blocked app, it retries twice, then sends you Home.
- **Grey**: stays on when the service stops; a repair alarm (about every 5 min, after reboot and after updates) restores it in its hours and restores your colours after 08:30.
- **Grey screen** 23:00 to 08:30 (your own display setting is restored afterwards) (needs `adb shell pm grant com.gmpapadopoulos.gate android.permission.WRITE_SECURE_SETTINGS` once).
- **Home screen** (optional): today's priorities, capture inbox, people shortcuts, apps opened by typing.
- No internet permission. Gate itself never sends anything anywhere. Notes and health reports leave the phone only when you copy or share them yourself, and the report hides names unless you ask for the detailed one.

Every push to `main` builds a signed APK and publishes it under Releases.

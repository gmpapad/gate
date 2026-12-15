# Gate

A phone that asks what you came for. Personal Android app for a Pixel 7 Pro.

- **WhatsApp / Messenger** open only when someone on your list wrote, a chat piled up, or someone calls.
- **Instagram, YouTube, Vinted, Temu** (apps or sites in Firefox) ask why and for how long. "Open anyway" after 15 seconds.
- **Night lock** 03:00 to 07:00. Calls, alarms, maps still work. 150 typed words to unlock early.
- **Morning ritual** from 07:00: write 200 words, then 7 minutes in Calm (Gate counts the time). One skip a week.
- **Loop detector**: 3 opens of the same app in a minute, or 4 apps in 90 seconds, means a 3-minute break.
- **Grey screen** 23:00 to 08:30 (your own display setting is restored afterwards) (needs `adb shell pm grant com.gmpapadopoulos.gate android.permission.WRITE_SECURE_SETTINGS` once).
- **Home screen** (optional): today's priorities, capture inbox, people shortcuts, apps opened by typing.
- No internet permission. Gate itself never sends anything anywhere. Notes and health reports leave the phone only when you copy or share them yourself, and the report hides names unless you ask for the detailed one.

Every push to `main` builds a signed APK and publishes it under Releases.

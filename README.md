# Gate

A phone that asks what you came for. Personal Android app for a Pixel 7 Pro.

- **WhatsApp / Messenger** open freely up to 3 times in 10 minutes each. The 4th open shuts that app and the feeds for 20 minutes. Calls always pass.
- **Instagram, YouTube, Vinted, Temu** (apps or sites in the browser) ask why and for how long. "Open anyway" after 15 seconds. Shut 23:00 to 08:30.
- **Rapid use**: 5 openings of restricted apps or sites within 3 minutes start a 3-minute break, before the 5th opens.
- **Browser pace**: a new tab or a jump to another site counts as one. A popup at 6 in a rolling minute, the 3-minute break at 10.
- **Popups** while you're in it: before a limit, halfway through a feed, after 10 minutes in messages and every 20 in the browser. Never during a call.
- **Study focus**, 25 or 50 minutes: feeds shut, messages open only when someone on your list wrote, Do Not Disturb lets starred contacts through.
- **Night lock** 03:00 to 07:00. Calls, alarms, maps still work. 150 typed words to unlock early.
- **Morning ritual** from 07:00: at least 120 words saved, then 7 minutes on Gate's own timer. One skip a week.
- **Grey screen** 23:00 to 08:30 through Android's Modes (Android 15 and later, needs only Do Not Disturb access). With the optional adb permission `adb shell pm grant com.gmpapadopoulos.gate android.permission.WRITE_SECURE_SETTINGS` Gate also uses colour correction and can switch itself back on.
- **Notes** are kept in Gate and handed to Google Keep. Gate opens Keep's new note and presses Save.
- **Travel mode**: 24 hours without message limits, 4 times a month, at most twice in 14 days. **Pause**: 30 minutes, twice a day.
- **Emergency exit**: 60 seconds and a typed word, 30 minutes. The night lock and the ritual come back afterwards.
- **Order of rules**: emergency exit > calls > night lock > break > morning ritual > study focus > messaging limit > feed lock > wait gate.
- **Reliability**: the app on screen is judged again every 10 seconds and after a restart. If Gate's screen doesn't appear over a blocked app it retries twice, then sends you Home.
- No internet permission. Health reports hide names unless you ask for the detailed one.

Every push to `main` builds a signed APK and publishes it under Releases.

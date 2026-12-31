# Gate

A phone that asks what you came for. Personal Android app for a Pixel 7 Pro, Android 15 or later.

- **Feeds** (Instagram, YouTube, LinkedIn, TikTok, Facebook, X, Reddit, Threads, Vinted, Temu, as apps or as sites in the browser) ask what you came for and open for 5, 10 or 20 minutes after 15 seconds. All feeds together get 55 minutes a day, a video in a corner included. The limit goes down at any time and up by 10 once a week, and once a week Gate asks whether 5 minutes less would do. Shut 23:00 to 08:30.
- **Errands**: to answer someone, post something or look something up, Gate goes past the feed, straight to the messages, a new post or the search results, where the place has a link for that.
- **Heavier feeds**: after 3 minutes each swipe makes the next one wait, up to 1.5 seconds. Not on an errand.
- **Notifications of feed apps** come together at 9:00, 13:00 and 18:00. Messages and calls in them come at once.
- **WhatsApp and Messenger** open freely, 3 times in 10 minutes each. The 4th opening shuts that app and the feeds for 10 minutes. Coming back from a photo, the map or the calendar is the same visit. A message from someone on your list opens the chat at any time but the night lock, and never counts.
- **Calls** are never covered: phone, WhatsApp, Messenger, Meet, Zoom, Teams, the emergency dialer. Meet, Zoom and Teams also open at night, so a meeting link works.
- **Breaks**: the 4th feed within 10 minutes, or the 6th opening of other apps from the home screen within 3 minutes, rests the phone for 3 minutes. The 3rd break within an hour takes 20, or 700 steps. The basics, calls and messages have no part in this.
- **Fast browsing**: 10 new tabs or sites within a minute start the same break. A popup comes at 6.
- **Popups** while you're in it: before a limit, halfway through a feed, after 10 minutes in messages, every 20 in the browser. Never during a call.
- **Study focus**, 25 or 50 minutes: feeds shut, messages only from your list.
- **Night lock** 03:00 to 07:00. 150 typed words open it early.
- **Morning ritual** from 07:00: 30 minutes without the phone, on a clock that starts when you press Start and runs on wherever the phone is, with 3 early starts a week. Then 120 words, saved. Then 5 minutes of sitting. Headspace and Calm open for it, and the time runs in them, on Gate's own screen and with the screen off. The phone opens by itself at the end. One skip a week for all of it.
- **Grey screen** 23:00 to 08:30 and **quiet** 23:00 to 07:00 and during focus, as two Android Modes of Gate's own. Quiet silences notifications. Calls ring, alarms and music play. Another mode of the phone that is stricter, like Bedtime, can still silence calls, and Health says so.
- **Notes** are kept in Gate and offered to Google Keep: one tap opens Keep with everything new in one note, and you press Save there. Gate doesn't touch or read Keep's screens. It says when it handed notes over, and one tap sends the same ones again.
- **Your week**: unlocks, message openings and feed minutes per day against the week before, and the sites that took your browser time, each with a button that puts it behind the gate.
- **Travel mode**: 24 hours without message limits, 4 times a month, at most twice in 14 days.
- **Emergency exit**: everything but feeds for 30 minutes. The wait is 1 minute, then 5, then 10, and 10 during the morning's half hour. It always opens.
- **Recent apps view**: closed, because it shows every chat and jumps back into it. A switch in the settings brings it back.
- **Protection**: Gate is a device admin, so Android refuses to uninstall, stop or clear it. Once everything is set up, its pages in Android's Settings (accessibility, admin, notification access, modes, app info, uninstall) are closed at every hour, with an invisible pane against quick taps while Gate checks which page has opened. Updates install as usual. Gate's own settings close late, until the morning ritual is done, during any lock and for 10 minutes after Gate stopped you, and asking for them takes 10 minutes. A clock changed by hand is ignored for a day.
- **Removing it on purpose**: Health, Remove Gate. It takes 24 hours, then there are 30 minutes to do it. Safe mode, a factory reset and a computer always work.

## Setup

Accessibility, notification access, Do Not Disturb access, uninstall protection. Gate's home screen shows a button for whatever is missing. Optional, once, from a computer, so Gate can switch itself back on after safe mode and take itself off the volume key shortcut:

    adb shell pm grant com.gmpapadopoulos.gate android.permission.WRITE_SECURE_SETTINGS

## How it works

`GateService` sees what is on screen, `Policy` decides, `Rules` and `Config` hold the numbers, `Locks` the timers, `Modes` the grey and quiet, `Stats` the counts. No internet permission. Health reports hide names unless you ask for the detailed one.

## Tests

Unit tests run on every build. A push to `main` builds the signed APK and publishes it under Releases. The emulator tests in `device-test` only run by hand and describe version 0.16.

## Where the rules come from

- A short wait with an easy way out before an app opens, one sec: https://pubmed.ncbi.nlm.nih.gov/36795756/
- Slowing swipes works better than locking an app, InteractOut: https://arxiv.org/abs/2401.16668
- Light locks that only escalate when needed, GoalKeeper: https://ic.kaist.ac.kr/files/papers/kim2019goalkeeper.pdf
- Notifications three times a day: https://scholars.duke.edu/publication/1402953
- Less, not nothing, lasts longer: https://pubmed.ncbi.nlm.nih.gov/35389685/
- Exercise and therapy against heavy phone use, a review: https://pubmed.ncbi.nlm.nih.gov/42119142/
- People who need social media for their work, twelve musicians: https://www.frontiersin.org/journals/psychology/articles/10.3389/fpsyg.2025.1542407/full

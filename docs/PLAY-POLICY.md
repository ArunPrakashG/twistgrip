# Play policy: what to declare

What the Play Console asks for when Twistgrip (`com.arunprakashg.twistgrip`; Pitwall is the codename and the Kotlin namespace) goes up, and the answers. Written 2026-10-20 against the phase 6 build; data safety and privacy updated 2026-11-08 for accounts, groups and live group rides. Public ranking is built but shut (server flag); do not open it until this file and the privacy page cover it. Play's policies change, so check each item again on the day of submission.

## Sensitive permissions

### Call log (`READ_CALL_LOG`): dropped

Declared as "Connected device companion app" and refused on 2026-11-05 ("Unable to verify core functionality of app": the reviewer did not accept that showing the caller on the cluster enables sending and receiving calls). The 0.7 submission was rejected with it.

- **What changed (0.8):** `READ_CALL_LOG` and `READ_CONTACTS` are removed from the manifest. Since Android 9 the number of a ringing call goes only to holders of `READ_CALL_LOG`, so the cluster now shows "Call" instead of the caller. Ringing, missed-call count and handlebar answer and reject are unchanged.
- **The name without the call log:** Caller's name, off by default under Settings → Experimental, reads it from the phone's call notification through the listener that directions and now playing already use. See Notification access below. Resubmitting the declaration, with a video and verification steps (a 5 to 8 day review), is still open.

The remaining call permissions are not restricted:

- `READ_PHONE_STATE`: ringing, off-hook, idle.
- `ANSWER_PHONE_CALLS`: handlebar answer and reject.

Both are requested together, in context, when the rider turns on the first call switch on the Cluster screen. Nothing is asked for at install.

### Background location (`ACCESS_BACKGROUND_LOCATION`): location declaration

- **Feature:** GPS tracks for ride logs when a ride starts with the app closed. The bike wakes the app over Bluetooth (companion device presence) while the phone is in a pocket.
- **Prominent disclosure:** Settings → Background location → *Allow background location* shows the disclosure dialog before any system prompt. The dialog says:
  - "collects location data … even when the app is closed or not in use";
  - what the location is used for;
  - that it stays on the phone, except for rides taken on a group ride, whose route that group sees; and that it is never used for ads.

  Declining leaves the app fully usable. Rides started from the app still get GPS through the foreground location service.
- **Video:** the disclosure, the system prompt with "Allow all the time", then a ride started with the screen off whose log has a GPS track.
- **Fallback if refused:** drop the permission and record routes only for rides started from the app, a widget or the notification. This is already listed as an open question in TECH-STACK.md.

### Notification access

This isn't a Play declaration, but reviewers check it. `LabsListener` reads only:

- the ongoing notification from `com.google.android.apps.maps`, with Turn-by-turn directions on;
- the active media session, with Now playing on;
- the call notification of the default phone app or the system's call screen, for the name or number it shows, with Caller's name on. It is held in memory while the phone rings, sent only to the bike, and left out of the exported log;
- WhatsApp's call notification (`com.whatsapp`, `com.whatsapp.w4b`), with WhatsApp calls on: the name it shows, and its answer, decline and hang up buttons, which the handlebar presses. The same handling as above. Its message notifications are not read.

It ignores every other notification. The switches are under Settings → Experimental, which shows a disclosure before sending the rider to the system screen. They are off by default.

### Motion sensor (Crash check)

No permission and no declaration: it reads the accelerometer at the ordinary rate, so `HIGH_SAMPLING_RATE_SENSORS` isn't needed. Off by default, under Settings → Experimental. It is read only while a ride records from the bike with the switch on. The readings are compared with a limit and dropped. What is kept is the moment itself: time, speed, gear, how long the bike took to stop, the rider's answer and note.

It asks in the app and logs the answer. It doesn't call or message anyone, so don't describe it in the listing as crash detection, an emergency feature or a safety feature. The same goes for "Need help" on a group ride: it tells the riders on that ride and nobody else.

## Foreground service types

| Type | Service | Declaration text |
|---|---|---|
| `connectedDevice` | `BikeService` | Keeps the Bluetooth link to the motorcycle's instrument cluster while it is on: live speed, fuel and alerts, and calls and navigation sent to the cluster. Starts when the paired bike comes in range (CompanionDeviceManager presence). If the rider paired an action camera, the same service starts and stops its recording with the ride; if they set it to keep recording after a ride, the service stays until it has stopped, 15 minutes at most, with a notification that can stop it at once. No location goes to the camera. |
| `location` | `BikeService` while a ride records | Records the route of a ride the rider is on. Stops when the ride ends. |

Video for both: the bike turning on, the ride notification appearing, and the ride ending.

## Data safety form

| Question | Answer |
|---|---|
| Does the app collect or share user data? | **Collects, does not share**. There is no sign-in. Everything below is optional: it applies only when the rider makes a group account (a display name and a random key) to use groups. Without one nothing is collected, except the rain check's rough area when the rider turns that on (next row). Map tiles come from OpenFreeMap with no identifiers, and there is no analytics or crash SDK. |
| Data collected, all "optional", purpose "App functionality" and "Account management" | Personal info: name (the display name the rider picks). Location: precise location (routes of rides taken on a group ride, and your position during a live group ride, which is held in memory only). App activity: other actions (rides taken on a group ride, with their once-a-second engine and speed readings, and the efficiency score worked out from them; and signals sent during a live group ride, which are held in memory only). Riders who used the Google sign-in backup in versions up to 0.15 keep that data, including their email address, until they delete the account; declare email address while any such accounts remain. Photos and videos: a group picture you upload. User IDs: our own account ID. Other user-generated content: display name, group titles and descriptions, reports. Device or other IDs: none. The VIN and raw Bluetooth captures never upload. |
| Rain check (since 0.24) | Off by default, behind its own consent dialog. When the paired bike is switched on, at most once an hour, the end of the last ride rounded to 0.1 degrees (about 10 km) goes to Open-Meteo (OpenMeteo GmbH, Switzerland) over HTTPS and a forecast comes back. No name, account, device or bike identifier; the server sees the IP address and says it deletes its logs after 90 days. Declare **approximate location: collected, optional, app functionality**. It is sent by the rider's own choice after a clear disclosure, so it is not declared as shared. Location is not read for it, so it adds no permission. The free service is for apps without ads or subscriptions; look at its terms again if that ever changes. |
| Shared with other users (groups) | Only inside a group the rider joined, by their own action: display name, role, and for each group ride the rider joined, its date, distance, duration, efficiency score and route; during a live group ride, name, speed rounded to 5 km/h, moving or stopped, low fuel and distance away (no coordinates), and any signal the rider chooses to send (fuel, break, wait or need help). Never email address or solo rides. This is a user-initiated in-app feature between riders, not a transfer to a third party, so the form keeps "does not share". Say so in the Console's optional notes if the form allows it. |
| In-app updates and in-app review (since 0.25) | Google Play's own two libraries (`app-update`, `review`). They only talk to the Play Store app on the phone, and Twistgrip uses them only when Play installed it. [Google says](https://developer.android.com/guide/playcore/in-app-updates#data-safety) the update check collects device metadata, the app's version and its installed modules, encrypted, not shared, deleted after a fixed time. Play runs it as part of the store, and nothing reaches us or anyone else, so the form's answers stay as they are |
| Data types processed on the device only | Location (precise: ride routes, the parking spot, and the last known location that Find my bike and its widget read to show the distance, which is not saved), phone calls (ringing state, and the name or number in the phone's call notification if the rider turns on Caller's name, and the one in WhatsApp's with WhatsApp calls on; no call log or contacts since 0.8), the phone's battery level and signal bars (told to the bike while the bike service runs, for the icons on its display; no permission, not kept), app activity (ride logs, and the routes ridden often, worked out from where logged rides start and end; the name and the two ends of a route the rider names or leaves out are kept until the ride history is deleted; with Crash check on, a hard knock felt by the motion sensor, with the rider's answer and note), photos and files (copies of papers such as insurance or PUC that the rider adds under a bike, with their end dates; kept in the app's private storage, not in Android's backup, and the location is stripped from photos; and a small copy, without its details, of a picture the rider picks with the system's photo picker to put on the bike shown in the Garage, also kept in private storage, not in Android's backup, and deleted when no bike's look uses it). Also expenses and long trips the rider adds, and copies of route files (GPX) the rider opens to follow, which are not in Android's backup. Following a route reads no extra location: it uses the fixes of the ride being recorded. None leaves the device unless the rider exports or shares a ride, a paper or a history report (a PDF made on the phone, which never has routes, places, speeds, insurance or crash checks in it). Sharing is user-initiated and goes through the Android share sheet, which Play does not count as sharing. |
| Ride events for automation apps | Off by default; the rider switches them on in Settings. They are implicit broadcasts that any app on the phone can receive, with ride figures (distance, time, speeds, fuel, cost) and no location. Because the rider turns them on to feed an app they chose, this reads as user-initiated sharing. If Play review disagrees, declare "App activity: other actions" as shared, for app functionality, optional. |
| Encrypted in transit | Yes. HTTPS only |
| Deletion | Yes. Settings → Groups → Delete group account, or the public page https://twistgrip.arunprakashg.com/delete-account/ (Play's account deletion URL). Delete rides in the logbook; uninstall removes local data. A group ride's data is removed from the group when the rider leaves it or removes the ride. Android's own backup is on (rides, garage records, settings and the group account key; no frame logs, no pairing, no session token). |

## Asking for a rating

Google's [rules for the review window](https://developer.android.com/guide/playcore/in-app-review) forbid a question before it ("Do you like the app?"), a button that opens it, and any reward. `store/Reviews.kt` keeps to them: it comes after a saved ride, from the fifth ride and a week of use, once per version at most and never within 90 days, and never while the bike is connected, in the demo or on a day the app crashed. "Rate Twistgrip" in Settings opens the store page, not the window.

## Content and store listing

- **Category:** Auto & Vehicles. **Target audience:** 18+ (riders).
- **Ads:** none. **In-app purchases:** none.
- **Trademark:** "TVS", "Apache" and "RTR" are TVS marks. The app name, Twistgrip, uses none of them; keep them out of the title and icon too, since Play removes listings for impersonation or trademark complaints. Search India's trademark registry (class 9) for "Twistgrip" before publishing. Don't use TVS or Apache logos in the listing. Name the bike only to describe compatibility, e.g. "for the TVS Apache RTR 310". The demo VIN and MAC in screenshots are invented: DEMO310RTR0000001 and 02:00:00:31:00:01.

## Privacy policy text

The policy is the live page, `apps/site/privacy/index.html`, at https://twistgrip.arunprakashg.com/privacy/. Paste that URL in the Console. Change the page, and this file's data safety table, whenever the app changes what it collects.

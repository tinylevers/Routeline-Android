# Privacy

Routeline has no account, no analytics, no advertising, and no server of its own. Nothing about you or your device is sent to the author.

## What stays on your device

- **Location** (optional, while using the app): used locally to center the map, find nearby stops, and plan trips from your current location. Never transmitted to any Routeline server.
- **Settings, favourites, saved places, saved/recent trips, My buses commute rules, pinned timetable choice, language choice, and the local data meter**: stored only in app-private storage.
- **Notifications** (optional): evaluated and scheduled locally on the device via WorkManager / AlarmManager; no push notification server is used.

## What goes over the network

| Destination | What | Why |
|---|---|---|
| `transitdata.cityofmadison.com` (City of Madison, WI) | Conditional download of `mmt_gtfs.zip` (at most daily; Wi-Fi only by default) | Static bus timetable |
| `metromap.cityofmadison.com` (City of Madison, WI) | Public GTFS-Realtime feeds (`vehicles`, `trips`, `alerts`) | Live bus positions, arrival predictions, and service alerts |
| Android platform `Geocoder` (only when you search for a named place) | The search query bounded to Madison, WI (never your GPS position) | Finding places in the trip planner |

Offline map tiles (OpenStreetMap via Protomaps) are stored locally in the app, so viewing the map makes zero network requests.

## Retention, deletion, and permissions

- All data stays on your device until you change or remove it in the app, use **Settings → Reset settings**, clear app storage, or uninstall Routeline.
- You can revoke location or notification permissions at any time in Android Settings; Routeline continues to work without them.

## Questions

Visit the [Support page](https://tinylevers.pages.dev/routeline/support/) or open an issue in the repository.

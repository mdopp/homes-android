# Homes for Android

**Your home on your home screen: switch a lamp, watch the solar power,
keep your phone's backups and your location history at home, all with your
own box and without Google.**

> **Language:** the pages and the app speak German today; English, Spanish and French are on the way.

The Homes app is the phone side of [Homes](https://github.com/mdopp/homes),
the family's page on a [Laib](https://github.com/mdopp/laib) box. Pair it
once, and your favourite devices, the energy and the household's shared
contacts and calendar are on the phone.

<p align="center">
  <img src="docs/img/start.webp" width="260" alt="The app's start screen: favourite devices with their state and buttons, the widgets to add, Mehr">
  &nbsp;
  <img src="docs/img/regler.webp" width="260" alt="A lamp's level opens a sheet with a slider and 25, 50, 75 and 100 %">
</p>
<p align="center">
  <img src="docs/img/widget-geraete.webp" width="820" alt="Device widgets: garage door, front door, kitchen light at 60 %, hall light, shutter, bathroom temperature">
</p>

<sub>Real renders from the app's preview tests, on demo data.</sub>

## What you get

- **Your devices first:** the ones you pinned with ☆ in Homes, on the
  app's start screen. A tap switches, holding a device offers the rest
  (favourite, its widget, everything about it in Homes), and a lamp's brightness or a shutter's position opens a sheet
  with a slider.
- **Widgets:** one device per widget (its state as a picture, a tap
  switches it). The energy is a tile on the start screen (2026-11-28): it
  opens Homes' Energie page, and its line says what the house draws and
  what the sun made today. The energy, notes and documents widgets went: one
  already on the home screen says to remove it.
- **Live while you look:** while the screen is on, the widgets stay
  current through one live connection to Homes. When the screen goes off,
  the app stops listening. No polling.
- **Share → Homes:** a link becomes a note, photos from the camera go into
  the document inbox, and an old Google Maps timeline (or a GPX or GeoJSON
  file) goes into your location history.
- **Daten sichern:** every day, on Wi-Fi while charging, your WhatsApp and
  Signal backups go to the box. If you want, also your contacts, and your
  call log, encrypted on the phone before it leaves it. On a new
  phone the app brings the Signal and WhatsApp backups back. The screen
  shows one line per source; everything at a glance is Homes' page
  „Daten sichern“, one tap away.
- **The household on the phone:** the shared contacts, calendars and
  reminders appear as an Android account „Homes“, so the dialer, WhatsApp,
  mail and the calendar app see them.
- **Standortverlauf:** if you switch it on, the phone records where you
  were and keeps it in your own Reitti on the box, nobody else's.
- **Measures for the Werkstatt, only with your yes:** when the box's
  Werkstatt asks („Die Werkstatt möchte vom Telefon aus prüfen: …“), the
  phone checks one address — in the house or on the Internet — from where
  you are: reachable, its name, a printer's state, your own network. You
  tap Erlauben or Ablehnen each time (or allow ten minutes), and see what
  it found.
- **Without Google:** no Google Play services, no Firebase, no ads. The
  app talks to your box and nothing else, but for podcasts, which it loads
  from their publishers, and a measurement you allowed. Contacts, calls and
  location are asked for only when you switch on the part that needs
  them.

## How it fits together

```mermaid
flowchart LR
  phone["<b>Homes app</b><br/>widgets, favourites,<br/>backup, location"]
  homes["Homes<br/>the family's pages and /napi"]
  laib["Laib<br/>runs and checks the box"]
  svc[("Home Assistant, Radicale,<br/>Reitti, the archive, …")]

  phone -- "/napi with the paired phone's key,<br/>live stream while the screen is on" --> homes
  homes -- "talks to" --> svc
  laib -. "installs, updates, backs up" .-> homes
  laib -.-> svc
```

The app talks to Homes; only podcasts come straight from their publishers, and
the network drive at home straight from the box. Homes talks to the household's services, and
Laib runs all of them on the box. The exact seam is
[`docs/CONTRACT.md`](docs/CONTRACT.md).

## Get it

You need a Laib box that runs Homes. The app is not on Google Play yet:

1. On the phone, download and install the
   [latest release](https://github.com/mdopp/homes-android/releases/latest/download/app-release.apk).
2. Open the app, enter your Homes address and confirm the pairing on the
   page that opens.

When there is a newer release, the start page says so at its bottom; one
tap downloads it and Android asks before it installs. On a Samsung device,
*Auto Blocker* (Settings, Security) stops every app from outside the stores,
this one's updates too.

If you want every new build, not only releases,
[Obtainium](https://github.com/ImranR98/Obtainium) follows
`https://github.com/mdopp/homes-android` with *Include prereleases*.

## Contributing / Mitmachen

Ideas, bugs and wishes are welcome as
[issues](https://github.com/mdopp/homes-android/issues). The app is plain
Kotlin with Gradle, tested with Robolectric, and every pull request is
built and checked by CI.

- [`AGENTS.md`](AGENTS.md): the rules, code gates, build, test and
  release, for people and coding agents alike.
- [`docs/CONTRACT.md`](docs/CONTRACT.md): every call between the app and
  Homes.
- [`docs/DESIGN.md`](docs/DESIGN.md): colours, type and how screens and
  widgets look.

## License

Copyright 2026-2027 Michael Dopp. [Apache License 2.0](LICENSE): use it, change it,
sell it, also without showing your code. Keep the [NOTICE](NOTICE) with its name
in what you pass on. A contribution comes under the same license.

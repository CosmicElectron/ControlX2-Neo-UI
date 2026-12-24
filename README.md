# ControlX2 Neo-UI

An Android app for phones and Wear OS watches that shows and controls a Tandem t:slim X2 or Mobi insulin pump, built on [PumpX2](https://github.com/jwoglom/pumpx2).

This is a fork of [jwoglom/controlX2](https://github.com/jwoglom/controlX2). Every screen of the phone and the watch app is drawn anew, and many faults behind them are fixed.
[What behaves differently](docs/redesign/changes) is written down page by page.

> **Please read**\
> This is unofficial, experimental software, and it can change how your pump delivers insulin.\
> It comes with no warranty: everyone who uses it does so at their own risk.\
> It is not made or approved by Tandem, Dexcom or anybody else.

> **Note**\
> The new apps pass more than 2,000 automated tests and were used on an emulator with a pretended pump. Release 3 was used with a real t:slim X2 and a watch, boluses included. What is new since then was tried with the pretended pump only.
> Compare what they say with your pump's own screen until you trust them.

<img src="docs/images/phone.png" alt="Home, the bolus page, a bolus under way as a drop that fills, and a bolus that is delivered" />

<img src="docs/images/notifications.png" alt="Three notifications: the pump with glucose and a chart, a running bolus with its Stop button, and the question about a bolus from the watch" />

<img src="docs/images/phone-more.png" alt="The pump's alerts in plain words, the pump tab, an insulin profile, and how long insulin and battery last" />

<img src="docs/images/watch.png" alt="The watch: home, a bolus, the question, delivering, delivered" />

<img src="docs/images/phone-light.png" alt="The light theme: home, bolus, a bolus under way, alerts" />

## What it does

**On the phone**

* Glucose with its arrow and age, insulin on board, basal rate, Control-IQ, a chart of 3 to 24 hours with boluses, carbs, basal, sleep and exercise, and time in range
* A bolus from units, carbs and glucose, worked out with the pump's own settings. Each part of the sum is shown, and a correction can be left out
* A bolus is followed to its end, in the app, in a bar above the tabs and in a notification, and can be stopped from each of them
* The pump's alerts and alarms in plain words, with what to do about them
* How long the insulin and the battery will last: once from the basal rate alone, once from your own past boluses and when they happen
* A widget with glucose, its arrow and age, insulin on board and the last three hours
* The change since the last reading, and Control-IQ's own forecast in the chart
* A notice when nothing has come from the pump or the sensor for 30 minutes and, if you want it, a quiet one when Control-IQ gives a bolus
* If you want it, your fingerprint or screen lock before a bolus
* Insulin profiles, Control-IQ, limits, quick bolus and sounds of the pump
* Data for [xDrip+](https://github.com/NightscoutFoundation/xDrip) on the same phone, and uploads to Nightscout
* Glucose in mmol/L or mg/dL everywhere, a dark and a light theme, large text and TalkBack

**On the watch**

* Home page, bolus, chart, alerts, sensor, profiles and history, made for a round screen
* A bolus from the watch is approved on the phone
* On the watch face: glucose with its arrow or its age, on a scale of colours where the face can draw it, insulin on board and the pump's battery

**What the pump allows.** A t:slim X2 takes a bolus, and the stop of one, from a phone, and nothing else: the library says that features which change anything but a bolus are not supported in the current software of a t:slim X2, and people
with software 4.1 had every such change refused. So for a t:slim X2 this app shows the values (safety limits, profiles, Control-IQ, sleep schedules, quick bolus, sounds, the pump's clock, the sensor, the cartridge) and offers no
way to change them. Each page ends with one line that says where to do it on the pump. Nothing that cannot work is offered: no button, no switch, no shortcut, no button in the notification. A Tandem Mobi takes everything, and
as long as the app does not know which pump it is, nothing is offered that depends on it. The developer commands under Settings, Debug are not changed.

## Setup

### Installing

1. Take `mobile-release.apk` for the phone, and `wear-release.apk` for the watch if you want it, from the [releases of this fork](https://github.com/CosmicElectron/ControlX2-Neo-UI/releases), or build them yourself as described below.
2. The apps of this fork are signed with a key of their own. Android does not install them over the original ControlX2: uninstall that one first. The pump then has to be paired again.
3. Open the app. It leads through the permissions and the pairing.

The pump works with one phone app at a time. If it is still paired with Tandem's own app, unpair it there first; the setup says how.

### Building from source
Clone the repo, open in Android Studio, and build the module for:

* `mobile` - Android phone application
* `wear` - Android Wear OS application

Enable ADB debugging on your phone or watch and then select "Run" using the correct module, or build on the command line:

```bash
./gradlew :mobile:assembleRelease :wear:assembleRelease
```

Without a key of your own the release builds are signed with the public `debug.keystore` of this repository. Anyone can sign an update for such an app, so do not keep using it. To sign with your own key,
create it with `keytool`, write its path and passwords into a `keystore.properties` outside the repository (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`), and name that file in `local.properties`:

```
release_keystore=/path/to/keystore.properties
```

### Building with local PumpX2
Clone the PumpX2 repository and publish it to the local Maven repository. You can do this with:

```bash
$ git clone https://github.com/jwoglom/pumpx2
$ cd pumpx2
$ ./gradlew build
$ ./gradlew publishToMavenLocal 
```

The PumpX2 library files will be published to `$HOME/.m2/repository/com/jwoglom/pumpx2/`.

Then, set the `use_local_pumpx2` Gradle property `true` in either your command-line execution with `./gradlew build -Duse_local_pumpx2=true`,
or edit your `local.properties` file for it to be reflected in Android Studio.

If the PumpX2 libraries are rebuilt, either bump the version number in both PumpX2 and ControlX2's gradle
configurations or run `./gradlew build --refresh-dependencies` in ControlX2. Otherwise, if the version
number was not bumped, rebuilding ControlX2 may still use a cached version of the old code from that version.

## Working on the interface

[DESIGN.md](docs/redesign/DESIGN.md) and [DESIGN-WATCH.md](docs/redesign/DESIGN-WATCH.md) say how the apps look, speak and move, and which parts there are.

Every page can be drawn in every state without a pump, dark and light:

```bash
./gradlew :mobile:recordRoborazziDebug --tests "*HomeGallery*"
./gradlew :wear:recordRoborazziDebug --tests "*WatchHomeGallery*"
```

The pictures land in `src/test/snapshots/gallery` of each module and are not kept in the repository. The pictures that are kept, and compared with every change, are those of
`ComposePreviewSnapshotTests` in `mobile/src/test/snapshots/roborazzi`. When a change is meant to look different, record them again with `./gradlew :mobile:recordRoborazziDebug`, look at them, and commit them
together with the change.

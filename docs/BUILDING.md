# Building YTN

Requirements: JDK 17+ (21 recommended) and the Android SDK with platform 37 (Android Studio installs these for you).

```bash
git clone https://github.com/1immortal/ytn.git
cd ytn
./gradlew assembleFullDebug          # APK -> app/build/outputs/apk/full/debug/ (also named truenas-companion-debug.apk)
./gradlew testFullDebugUnitTest      # unit tests (full / GitHub flavor)
./gradlew testFullDebugUnitTest -Pscreenshots --tests '*ScreenshotTest*'   # render UI previews (Robolectric + Roborazzi) to ./screenshots
adb install -r app/build/outputs/apk/full/debug/truenas-companion-debug.apk
```

There are two phone product flavors under the `distribution` dimension: `full` (default, GitHub release: Wear OS Data Layer + in-app updater) and `fdroid` (store build: no Play services, no in-app updater). Both keep `applicationId` `app.truenascompanion`. `assembleDebug` / `assembleRelease` still work and build every flavor; prefer the flavor-specific tasks. The Wear module is not flavored.
Or open the folder in **Android Studio** and press *Run*.

Debug builds use the application id `app.truenascompanion.debug` (launcher label "YTN Preview") and are signed with the standard Android debug key. A release build needs your own signing config. The package ids stay `app.truenascompanion[.debug]` after the rename to YTN, so updates install in place.

## Continuous integration

Every push to `main` runs `.github/workflows/android.yml`: it validates the Gradle wrapper, then runs `./gradlew assembleFullDebug assembleFdroidRelease testFullDebugUnitTest lintFullDebug`, checks the F-Droid APK (`tools/check-fdroid-apk.sh`), and uploads the debug APK, the F-Droid APK and the test/lint reports. CI release builds are unsigned (no keystore on the runner); CI debug builds use the runner's debug key, so they can't be installed over release APKs.

Supply-chain hygiene (1.8.0): every GitHub Action is pinned to a full commit SHA (the tag is kept as a comment), checkout doesn't keep the token (`persist-credentials: false`), the workflow only has `contents: read`, `gradle-wrapper.properties` carries `distributionSha256Sum` so the wrapper refuses a tampered Gradle download, and Dependabot (`.github/dependabot.yml`) proposes weekly updates for the actions and the Gradle dependencies. Since 1.8.1 the dependencies themselves are checksum-verified too (see [Dependency verification](#dependency-verification)); a Dependabot pull request fails CI until the checksums are regenerated.

## Dependency verification

Since 1.8.1 every dependency and plugin the build downloads is checked against a SHA-256 checksum in [`gradle/verification-metadata.xml`](../gradle/verification-metadata.xml) (Gradle [dependency verification](https://docs.gradle.org/current/userguide/dependency_verification.html)). If a file from Maven Central, Google Maven or the Gradle Plugin Portal doesn't match, the build stops with *Dependency verification failed* and points to an HTML report. CI and local builds use the same file.

**When you add or update a dependency or plugin** (or merge a Dependabot pull request), regenerate the checksums with the tasks that resolve every configuration, then review the diff:

```bash
./gradlew --write-verification-metadata sha256 \
    assembleFullDebug assembleFullRelease assembleFdroidDebug assembleFdroidRelease \
    assembleFullDebugAndroidTest testFullDebugUnitTest lintFullDebug lintFdroidDebug -Pscreenshots
git diff gradle/verification-metadata.xml   # only the new/changed versions should appear
```

- The command adds entries and keeps existing ones. Old versions you no longer use stay in the file; that's harmless, but you can delete the file and run the command again for a clean list. Run it once with an empty Gradle cache (`GRADLE_USER_HOME=$(mktemp -d)`, plus any init scripts you use) before relying on it: a fresh download fetches a few extra metadata files (BOMs, `.module` files) that a warm cache never asks for, and CI always starts fresh.
- `assembleFullRelease` / `assembleFdroidRelease` need a signing config; without one, leave them out (they resolve the same libraries as the debug tasks of that flavor). After adding or removing a flavor-only dependency, include both flavors.
- `aapt2` comes as a separate jar per operating system. Gradle records only the one for your machine, so the file also lists the macOS and Windows jars of the current version, taken from Google Maven. After an Android Gradle Plugin update, add them again (`https://dl.google.com/dl/android/maven2/com/android/tools/build/aapt2/<version>/aapt2-<version>-{osx,windows}.jar`, `sha256sum` each).
- Sources and javadoc jars (downloaded by IDEs) are trusted without checksums; they never end up in the APK.
- Robolectric downloads its Android framework jars (`android-all-instrumented`) itself at test time, outside Gradle, so they aren't in this file.
- Never "fix" a failure by copying the reported checksum without checking why it changed. A mismatch for a version you already had means the downloaded file isn't the one that was published.

## UI previews

Screenshot tests (Robolectric + Roborazzi) only run with `-Pscreenshots`. They render every screen with made-up example data, in light and dark themes and at 1.3× font scale, into `./screenshots/`.

## Testing the WireGuard tunnel

`app/src/androidTest/.../TunnelE2ETest.kt` checks the built-in tunnel on an emulator or phone against a real WireGuard peer: the tunnel comes up and handshakes, only the NAS address goes through it (split tunnel), holders are reference counted, and a dead endpoint falls back to the remote address. A small HTTP server on the peer side answers `/whoami` with the caller's source address.

Example with a Linux host running the emulator (`10.0.2.2` is the host as seen from the emulator):

```bash
# Host: WireGuard peer + two fake "NAS" addresses + the whoami server
ip link add wge2e type wireguard && wg set wge2e listen-port 51820 private-key srv.key peer $(cat cli.pub) allowed-ips 10.99.0.2/32
ip addr add 10.99.0.1/24 dev wge2e && ip link set wge2e up
ip addr add 192.168.77.10/32 dev lo && ip addr add 192.168.77.11/32 dev lo
python3 -c 'import http.server as h
class H(h.BaseHTTPRequestHandler):
    def do_GET(s): s.send_response(200); s.end_headers(); s.wfile.write(s.client_address[0].encode())
h.ThreadingHTTPServer(("0.0.0.0", 8080), H).serve_forever()' &
# cli.conf: [Interface] PrivateKey/Address 10.99.0.2/24, [Peer] host public key, AllowedIPs 0.0.0.0/0, Endpoint 10.0.2.2:51820
# bad.conf: the same with an endpoint port nothing listens on

./gradlew assembleFullDebug assembleFullDebugAndroidTest
adb install -r -t app/build/outputs/apk/full/debug/*.apk
adb install -r -t app/build/outputs/apk/androidTest/full/debug/*.apk
adb shell appops set app.truenascompanion.debug ACTIVATE_VPN allow   # pre-grant the VPN consent
adb shell am instrument -w -e wgConf $(base64 -w0 cli.conf) -e badConf $(base64 -w0 bad.conf) \
  -e nasIp 192.168.77.10 -e otherIp 192.168.77.11 -e port 8080 -e tunnelIp 10.99.0.2 \
  app.truenascompanion.debug.test/androidx.test.runner.AndroidJUnitRunner
```
Make sure the emulator has a working network first (`adb shell ping 10.0.2.2`; `adb shell svc data enable` if not).

## App icon

The YTN "Bay-Y" icon is an adaptive icon made of three vector layers: `ic_launcher_background.xml` (navy), `ic_launcher_foreground.xml` (the Y and drive bays) and `ic_launcher_monochrome.xml` (Android 13+ themed icons), wired up in `mipmap-anydpi-v26/`. The source SVGs are in `tools/icon/ytn/`. The launch (splash) screen uses the same foreground on the theme navy, so a cold start doesn't flash grey.

Debug builds add a small badge through a debug-only layer (`app/src/debug/res/drawable/ic_launcher_foreground_debug.xml` and `mipmap-anydpi-v26/`), so the release resources stay untouched.

`V180IconTest` renders the real icon from the built resources (round, squircle and themed shapes, a home-screen mock-up, the 512 px README icon `docs/images/ytn-icon-512.png` / `icon.png`) and the widget preview image, with `-Pscreenshots`.

## Wear OS capability check

Phone and watch find each other through `@array/android_wear_capabilities` (`ytn_phone` / `ytn_watch`). Release builds shrink resources, so the array is kept by `res/raw/keep.xml` in both modules (CI checks the rule in `V1123WearTest`; CI doesn't build release). After a release build, check both APKs still carry it:

```
aapt2=$ANDROID_HOME/build-tools/<version>/aapt2
$aapt2 dump resources app/build/outputs/apk/full/release/truenas-companion-release.apk | grep -A2 android_wear_capabilities   # [ytn_phone]
$aapt2 dump resources wear/build/outputs/apk/release/wear-release.apk | grep -A2 android_wear_capabilities  # [ytn_watch]
```

The F-Droid flavor is checked with `tools/check-fdroid-apk.sh` (no Play services, no `REQUEST_INSTALL_PACKAGES`, and no `0x504B4453` dependency-metadata block on a signed APK). After `assembleFullRelease assembleFdroidRelease` (and the Wear release), `tools/name-release-apks.sh` copies each APK to the published asset name if Gradle has not already done so. Attach `truenas-companion-fdroid.apk` and its `.sha256` next to the existing three assets. See [docs/fdroid/README.md](fdroid/README.md).

No output means R8 removed the array, and the watch will say *Not set up* (issue #12).

## Release signing

Release builds look for `/home/box/secure/keystore.properties` (or pass `-PkeystoreProperties=/path/to/keystore.properties`) with `storeFile`, `storePassword`, `keyAlias`, `keyPassword`. The keystore itself must never be committed. Without that file, release builds are unsigned; debug builds always use the Android debug key (`applicationId` suffix `.debug`).

# Publishing YTN on F-Droid and IzzyOnDroid

This is a checklist, not a submission. Do not file an inclusion request until a release that contains the `fdroid` flavor has been tagged and `truenas-companion-fdroid.apk` (plus a `.sha256` file) is attached to the GitHub release.

**Three-month rule.** The official [Inclusion Policy](https://f-droid.org/docs/Inclusion_Policy/) (Quality Control, item 6) says an app "should have been actively developed for at least 3 months", unless it "has been proven to have some users", its author already maintains other apps on F-Droid, or it is made for an event. YTN's first public commit is 25 September 2026, so the straightforward date is around 25 December 2026. Before that, the request can point to the "proven users" exception: GitHub release downloads and the user-reported issues on this repository.

## What the two phone builds are

| Asset | Flavor | Wear OS companion | In-app GitHub updater |
|---|---|---|---|
| `truenas-companion-release.apk` | `full` (default) | Yes (needs Google Play services) | Yes |
| `truenas-companion-fdroid.apk` | `fdroid` | No | No (updates come from the store) |

Both use the same application id (`app.truenascompanion`) and the same signing key, so either APK can replace the other. Installing the F-Droid build over the GitHub build drops Wear support and the in-app updater. The Wear APK (`truenas-companion-wear-release.apk`) stays a GitHub-only sidecar and only talks to the `full` phone build.

## Before a release

1. `./gradlew assembleFullRelease assembleFdroidRelease assembleWearRelease` (with the release keystore).
2. `tools/name-release-apks.sh` if the published names are not already next to the Gradle outputs.
3. `tools/check-fdroid-apk.sh app/build/outputs/apk/fdroid/release/truenas-companion-fdroid.apk` — no Play services, no `REQUEST_INSTALL_PACKAGES`, no `0x504B4453` dependency-metadata block.
4. Wear capability check on the *full* phone APK and the Wear APK (`docs/BUILDING.md`).
5. Attach `truenas-companion-release.apk`, `truenas-companion-debug.apk`, `truenas-companion-wear-release.apk`, `truenas-companion-fdroid.apk`, and a `.sha256` file for each.

`fastlane/metadata/android/en-US/` is the store listing (title, descriptions, icon, screenshots, changelog). Bump `changelogs/<versionCode>.txt` when you bump `versionCode`.

## Recommended order

### 1. Official F-Droid first

F-Droid builds the `fdroid` flavor from source and, because the build is reproducible, can publish it with the developer signature.

- Policy and process: [Inclusion Policy](https://f-droid.org/docs/Inclusion_Policy/), [Submitting to F-Droid Quick Start](https://f-droid.org/docs/Submitting_to_F-Droid_Quick_Start_Guide/), [Build Metadata Reference](https://f-droid.org/docs/Build_Metadata_Reference/), [Reproducible Builds](https://f-droid.org/docs/Reproducible_Builds/).
- Fork <https://gitlab.com/fdroid/fdroiddata>, copy `docs/fdroid/app.truenascompanion.yml` to `metadata/app.truenascompanion.yml` (it is already filled in for the current release, `v1.13.2` / versionCode 42). Leave `subdir: app`, `rm: [wear]` and `gradle: [fdroid]` as they are.
- `rm: [wear]` deletes the Wear OS module before the build and before F-Droid's source scanner runs (it needs Google Play services). `settings.gradle.kts` only includes `:wear` when the folder exists, so nothing else has to be patched.
- `Binaries` plus `AllowedAPKSigningKeys` ask F-Droid to rebuild the `fdroid` flavor and reuse the developer signature if the bytes match. The GitHub asset they compare must be `truenas-companion-fdroid.apk`, not the full APK.
- After the metadata merge, the app typically appears in the main repository in 24–48 hours. The first review itself is volunteer-paced and can take weeks.

### 2. IzzyOnDroid (optional, later)

IzzyOnDroid publishes the developer-signed APK from the GitHub release (it does not rebuild) and has no three-month rule. Its [App Inclusion Policy](https://izzyondroid.org/docs/general/AppInclusionPolicy/) has rules of its own beyond F-Droid's, so read the current version before asking.

- Open an **App Inclusion Request** (use the issue template) at <https://codeberg.org/IzzyOnDroid/repodata/issues>
- Point them at the `truenas-companion-fdroid.apk` asset, not the full GitHub APK.
- Fastlane metadata must already be in this repo.

Do not submit the `full` APK to either store: it contains `com.google.android.gms:play-services-wearable`.

## Reproducibility (checked on this branch)

Two `assembleFdroidRelease` builds from a clean `app/build`, without a signing keystore, `--no-build-cache` and `--no-configuration-cache` on the second strict run, produced **byte-identical** unsigned APKs (`app-fdroid-release-unsigned.apk`). The build embeds the git commit, so check it from a real clone of the tag, not a worktree or a source archive; its SHA-256 changes with every commit.

Signed APKs will differ from the unsigned ones by the signing block only. `dependenciesInfo { includeInApk = false }` is set, so that block must not contain Google's `0x504B4453` dependency metadata. If F-Droid's signature copy fails, try signing the official release with `apksigner sign --alignment-preserved`.

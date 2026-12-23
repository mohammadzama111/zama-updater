# Zama updater - one update mechanism for every Zama Android app

Drop this into an app, publish a `version.json` next to the APK on the app's site, and the app
offers the new build on launch. Android always asks for one Install tap; nothing here claims more.

Written so an agent can integrate it without asking anyone anything. Read the four steps, then
the two rules, then the verification recipe.

---

## What is in this repo

```
Updater.java            the whole mechanism, one class, no dependencies
make_version_json.py    generates version.json FROM a published APK
```

`Updater.java` targets the plain Android SDK (no AndroidX, no Gradle plugin, no libraries). It
compiles with `javac` against `android.jar` and is packaged by `aapt2` + `d8`, which is how the
Zama Work Hub app is built.

---

## Step 1 - copy the class

Put `Updater.java` at `com/zama/common/Updater.java` inside the app's source tree, so its package
stays `com.zama.common`. Do not rename the package: the manifest below refers to the nested
provider class by its full name.

## Step 2 - two manifest entries

```xml
<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />
```

and inside `<application>`:

```xml
<provider
    android:name="com.zama.common.Updater$UpdateFileProvider"
    android:authorities="${applicationId}.updates"
    android:exported="false"
    android:grantUriPermissions="true" />
```

Replace `${applicationId}` with the real package id (for example `com.zama.studio.updates`).
The provider serves the downloaded file to the system installer; without it the installer
throws `FileUriExposedException` and nothing installs.

## Step 3 - publish the site side

Order matters. Publish the APK first, then generate the JSON from the file the site actually
serves, never from a local build and never typed by hand:

```bash
python3 make_version_json.py /path/to/published.apk "/apk/app-x.y.z.apk" \
        --notes "what changed" -o version.json
```

`apkUrl` may be absolute (`https://host/apk/app.apk`) or root-relative (`/apk/app.apk`).
Upload `version.json` to `<site>/app/version.json`. The generator reads the package id,
versionCode, versionName and minSdk out of the APK with `aapt2` and hashes the bytes, so the
file cannot disagree with the build it describes.

## Step 4 - call it at launch

In the launch activity, after `setContentView(...)`, add a host at the top of your layout and
call `attach`:

```java
LinearLayout host = new LinearLayout(this);
host.setOrientation(LinearLayout.VERTICAL);
root.addView(host, 0);                      // 0 = above everything else

Updater.attach(
    this,
    host,
    "https://zama-studio.vercel.app/app/version.json",  // the site's version.json
    BuildConfig.VERSION_CODE,                            // or the int you compile with
    0xFF8B1E3F,                                          // accent
    0xFFF5ECDE);                                         // text colour on the bar
```

`attach` checks at most once every six hours, keeps the last answer in `SharedPreferences`, and
adds nothing at all when there is no newer build. For an "About" screen use
`Updater.checkManually(..., OnResult cb)` so the user gets an answer even when there is nothing
new ("Sab latest hai").

---

## The two rules, enforced in code

Both live inside `showBarIfNewer`, so no app can get them wrong by forgetting them:

1. **Package id must match the running app.** If `version.json`'s `package` is empty or differs
   from `getPackageName()`, the updater shows nothing. Two package ids install side by side and
   can never update each other, so a mismatch means the site is serving the wrong file.
2. **Compare `versionCode`, never `versionName`.** A version name is free text; only the integer
   decides whether Android installs over the running build.

Consequences worth stating plainly:

- Two apps on one page need **two** version files and **two** updaters. Zama City is
  `com.zamacity.game.next`; Street Empire is `com.zamacity.streetempire.rebuild`. They share a
  page and share nothing else. Never point one updater at the other's JSON.
- A build signed with a different key than the installed app cannot install over it. Before
  publishing, compare signing certificates:

```bash
apksigner verify --print-certs new.apk | grep 'SHA-256 digest'
apksigner verify --print-certs installed-or-live.apk | grep 'SHA-256 digest'
```

  If the two digests differ, stop. Shipping it means the user has to uninstall and lose data.

---

## version.json schema

```json
{
  "package": "com.zama.workhub",
  "versionCode": 3,
  "versionName": "1.1.1",
  "sizeBytes": 148341,
  "sha256": "0a7c681722940b9da0fb993c8fd015ba3f662d90d2e0610bacb37b789b86c0eb",
  "apkUrl": "/apk/zama-work-hub-1.1.1.apk",
  "minSdk": 21,
  "label": "Zama Work Hub",
  "publishedAt": "2026-12-23T05:37:06Z",
  "notes": "Native client: 34 kaam, search, status, offline copy, in-app update."
}
```

| field | used for |
|---|---|
| `package` | rule 1 - must equal the running app's package id |
| `versionCode` | rule 2 - the bar appears only when this is greater than the installed code |
| `versionName` | shown on the bar |
| `sizeBytes` | shown on the bar as MB/KB |
| `sha256` | the downloaded file is hashed and compared before the installer is opened |
| `apkUrl` | absolute or root-relative URL of the APK |
| `minSdk`, `label`, `publishedAt`, `notes` | informational |

The updater verifies `sha256` after download and refuses to install on a mismatch, so a truncated
or swapped download fails loudly instead of installing something else.

---

## Verification recipe - both controls, every app

Run this before calling any app done. It takes one build and one page.

**Negative control (must stay silent)**

1. Publish `version.json` whose `versionCode` equals the installed app's. Launch the app: no bar.
2. On an About screen, `checkManually` reports "Sab latest hai".
3. Temporarily point the app at a `version.json` whose `package` is a different id: still no bar,
   even when its `versionCode` is higher. This is rule 1 doing its job - restore the real URL after.

**Positive control (must offer and install)**

1. Build the same app with `versionCode` one higher, same package, same signing key.
2. Publish that APK, then generate `version.json` from the published file and publish it.
3. Launch the older installed build: the bar appears with the new version name and size.
4. Tap it: it downloads, verifies the sha256, opens Android's installer, and installs after one
   tap. Re-open: the bar is gone because the site is no longer newer.

**What this does not prove.** A virtual device or a build machine proves the app opens and the
loop runs; it does not prove behaviour on the owner's own handset. Say so whenever you report.

---

## Where this is already integrated

- Zama Work Hub `com.zama.workhub` - https://zama-work-hub.vercel.app/app/version.json
- Zama Studio `com.zama.studio` - https://zama-studio.vercel.app/app/version.json

Everything else still needs the class compiled in. The site half (download button carrying
version and size) is separate from this and does not make the app self-updating.

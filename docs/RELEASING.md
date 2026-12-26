# Releasing

For whoever looks after the repository. A tag such as `v1.2.0` makes a release: [release.yml](../.github/workflows/release.yml) builds and tests it, signs it, and puts the APKs with their checksums on GitHub.

## Once: a key

Android accepts an update only if it is signed with the same key as the version before. **Keep the key and its passwords somewhere safe**: whoever loses them can never update an installed Anima again, and whoever finds them can pass off an app of their own as an update.

On Windows, one script does all of it: it makes the key as `anima.jks` in your user folder, asks you for a password and hands both to GitHub.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools\release_key.ps1
```

By hand:

```sh
keytool -genkeypair -v -keystore anima.jks -alias anima -keyalg RSA -keysize 4096 -validity 10000
```

`*.jks` is ignored by git; the key must never be committed. Hand it to GitHub under *Settings → Secrets and variables → Actions*:

| Secret | What |
|---|---|
| `KEYSTORE_BASE64` | the file as text: `base64 -w0 anima.jks`, in PowerShell `[Convert]::ToBase64String([IO.File]::ReadAllBytes("anima.jks"))` |
| `KEYSTORE_PASSWORD` | the password of the file |
| `KEY_ALIAS` | `anima` |
| `KEY_PASSWORD` | the password of the key; leave it out if it is the same |

Without `KEYSTORE_BASE64` the workflow stops: a release signed with a key of the moment could never be updated.

## Every time

1. `main` is green in *Actions*, and somebody has driven with it.
2. Tag and push:

   ```sh
   git tag v1.2.0
   git push origin v1.2.0
   ```

3. Read through the notes of the release, one line for each commit since the last tag, and edit them on GitHub if need be: Anima shows them on the head unit before it updates itself.

`v1.2.0-beta1` makes a pre-release, which installed launchers do not offer as an update. The number that Android compares comes from the tag: `1.2.3` is `10203`, so each part stays below 100.

| File | For |
|---|---|
| `anima-universal.apk` | everybody who is not sure; the name never changes, so a link to the latest release can point to it |
| `anima-1.2.0-armeabi-v7a.apk` | most older and cheaper units |
| `anima-1.2.0-arm64-v8a.apk` | newer ones |
| `anima-1.2.0-x86.apk`, `-x86_64.apk` | units with an Intel processor, emulators |
| `SHA256SUMS.txt` | the checksums of all of them |

## Trying a signed build at home

```sh
KEYSTORE_FILE=$PWD/anima.jks KEYSTORE_PASSWORD=… KEY_ALIAS=anima ./gradlew assembleRelease
```

Without `KEYSTORE_FILE` a release build is signed with the debug key: fine for trying out, not for handing on.

## Countries

Road signs, exits and toll gates are not part of the app. [countries.yml](../.github/workflows/countries.yml) makes them from OpenStreetMap and puts them into the release `countries`, from where the launcher fetches them; see [COUNTRIES](COUNTRIES.md). It runs by itself every month, and by hand for single countries under *Actions → countries → Run workflow*.

## A fork

A fork looks for cars, models and countries in itself, not here: the build takes the name of the repository from GitHub, or `anima.repo` in `gradle.properties` at home.

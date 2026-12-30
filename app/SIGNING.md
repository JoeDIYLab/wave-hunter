# Signing key for public releases

Android only installs signed apps, and only accepts an update signed with the
same key as the version already installed. So you make one key, once, and keep it
for the life of the app.

**If you lose the key or its password, you can't update the app.** Everyone would
have to uninstall it and start over with a new one. If someone else gets it, they
can publish an app that phones accept as yours. Never send the key or its
password to anyone, including Claude.

## 1. Make the key (once)

`keytool` comes with Android Studio. In Windows PowerShell:

```
mkdir $HOME\keys
& "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -v -keystore $HOME\keys\wave-hunter.jks -alias wavehunter -keyalg RSA -keysize 4096 -validity 10000
```

It asks for a password twice, then your name and organization. The name goes
inside the certificate, which anyone can read from the APK, so "Joe's DIY Lab" is
enough. You can leave the rest blank. Type `yes` to confirm.

Keep the key outside the project folder, as above, so it can't be uploaded by
mistake.

## 2. Back it up

Save a copy of `wave-hunter.jks` in two other safe places, such as a USB drive
and an encrypted backup. Put the password in a password manager.

## 3. Tell the project where it is

Make a file called `keystore.properties` in this folder, next to
`settings.gradle.kts`. Use forward slashes in the path:

```
storeFile=C:/Users/YOUR_NAME/keys/wave-hunter.jks
storePassword=YOUR_PASSWORD
keyAlias=wavehunter
keyPassword=YOUR_PASSWORD
```

Both passwords are the same one. If yours contains a backslash, write it twice.

## 4. Build the release

1. In `app/build.gradle.kts`, raise `versionCode` by 1 and set `versionName`.
   Android refuses an update whose `versionCode` is lower than the installed one.
2. In the Terminal tab of Android Studio, run:

   ```
   .\gradlew :app:testDebugUnitTest :app:assembleRelease
   ```

3. The APK is `app\build\outputs\apk\release\app-release.apk`.

If the file is called `app-release-unsigned.apk`, the build didn't find
`keystore.properties`. Go back to step 3.

## 5. Check it before you publish

Use the newest version folder you have under `build-tools`:

```
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\apksigner.bat" verify --print-certs app\build\outputs\apk\release\app-release.apk
```

It should show the name you typed in step 1. If it says `CN=Test build` or
`CN=Android Debug`, don't publish it. Write down the SHA-256 line from your first
release: every later release must show the same one.

## Keep it out of GitHub

`.gitignore` already skips `keystore.properties`, `*.jks` and `*.keystore`.
Before each upload, run `git status` and make sure none of them are listed. If a
key ever does get uploaded, deleting it is not enough, because it stays in the
history. Treat it as stolen.

## Automatic releases on GitHub (optional)

The repo has a workflow, `.github/workflows/release.yml`, that builds a signed
release APK and attaches it to a GitHub Release whenever you push a version tag.
The key and passwords live in GitHub **Secrets**, never in the repo.

### Create these four Secrets

In the repo on GitHub: **Settings → Secrets and variables → Actions → New
repository secret**. Add each of:

| Secret name | What to put in it |
|---|---|
| `KEYSTORE_BASE64` | The key file as base64 text (see below) |
| `KEYSTORE_PASSWORD` | The store password from step 3 |
| `KEY_ALIAS` | `wavehunter` (the alias from step 1) |
| `KEY_PASSWORD` | The key password (the same one, unless you set a different one) |

To get `KEYSTORE_BASE64`, turn the `.jks` into one line of text and copy it. In
Windows PowerShell:

```
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\keys\wave-hunter.jks")) | Set-Clipboard
```

Paste that as the secret's value. (On macOS or Linux: `base64 -w0 wave-hunter.jks`.)

### Cut a release

1. Raise `versionCode` and set `versionName` in `app/build.gradle.kts`, commit, and push.
2. Tag the commit and push the tag, matching the version:

   ```
   git tag v0.1.7
   git push origin v0.1.7
   ```

   A clean tag like `v0.1.7` is published as a full release; a tag with a suffix
   like `v0.1.7-rc1` is published as a pre-release for testing.

The workflow runs the tests, builds and signs the APK, checks it carries your key
(not a debug key), and publishes a GitHub Release with the APK attached. It
deletes the key from the runner at the end. If no Secrets are set, the signing
step fails and nothing is published — the key is never exposed either way.

## Preview builds

`.\gradlew :app:assemblePreview` makes an APK for trying things out, signed with a
throwaway key. A preview and a release can't be installed over each other, so
uninstall one before installing the other.

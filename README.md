# Acuerdario

Android app that makes the federal judiciary's public SISE portal ("Acuerdos
por expediente") easier to use: look up a case, save it, read its acuerdos and
get notified when new ones are published. It also keeps a library of
sentencias from the official Buscador de Sentencias, to search, mark and
quote. It only uses the public portals.

Project rules, the portal protocol and the design live in
[`CLAUDE.md`](CLAUDE.md); the roadmap is in
[`docs/MILESTONES.md`](docs/MILESTONES.md).

## Building

Requirements: JDK 17 or newer and the Android SDK (`ANDROID_HOME`, or
`sdk.dir` in `local.properties`). The build targets Java 17.

```sh
./gradlew :sise-core:test                 # fast parser tests (plain JVM)
./gradlew testDebugUnitTest assembleDebug # what CI runs, plus the line above
```

The debug APK lands in `app/build/outputs/apk/debug/`.

## Modules

- `:sise-core`: Kotlin/JVM library with the models, URL builders and HTML
  parsers. No Android dependencies, so its tests run on the plain JVM against
  the saved portal responses in `sise-core/src/test/resources/fixtures/`.
- `:app`: the Android app (Jetpack Compose, Material 3, minSdk 26).

## CI

The GitHub App that works on this repo can't push workflow files, so the
proposed workflows live in [`docs/workflows/`](docs/workflows/). Copy them to
`.github/workflows/` to enable them.

## Releases

Distribution is private (see `CLAUDE.md`): the release build is signed with
the team's key and attached to a GitHub Release of this private repository.
Never publish it anywhere else.

- **Release build** (`assembleRelease`): the team's app, "Acuerdario"
  (`mx.sisetracker2`),
  shrunk with R8 (about 10 MB, mostly the PDF reader). Its versionCode is the number of commits
  (`git rev-list --count HEAD`), so each release installs over the previous
  one and keeps the saved cases.
- **Debug build** (`assembleDebug`, also CI's artifact): a separate app,
  "Acuerdario (prueba)" (`mx.sisetracker2.debug`), with its own data. It's
  signed with the key of whatever machine built it, so it never replaces the
  real app.

### One-time setup

1. The signing keystore is `sise-tracker-2.jks`, alias `sise2`, certificate
   SHA-256 `A0:1F:91:BE:DD:41:BB:B0:A5:06:81:1F:45:FD:D1:41:72:ED:81:72:E1:FD:E6:9A:8B:C2:80:39:FE:35:DE:DB`.
   Keep it and its password somewhere safe outside the repo (a password
   manager). Losing it means installed copies can't be updated; anyone who
   has it can sign updates. Check an APK with
   `apksigner verify --print-certs acuerdario-v0.7.0.apk`.
2. Add these repository secrets (Settings → Secrets and variables → Actions):

   | Secret | Value |
   |---|---|
   | `SISE_KEYSTORE_BASE64` | `base64 -w0 sise-tracker-2.jks` (on macOS: `base64 -i sise-tracker-2.jks`) |
   | `SISE_KEYSTORE_PASSWORD` | the keystore password |
   | `SISE_KEY_ALIAS` | `sise2` |
   | `SISE_KEY_PASSWORD` | the key password (the same as the keystore's) |

3. Copy `docs/workflows/ci.yml` and `docs/workflows/release.yml` to
   `.github/workflows/`. On GitHub: Add file → Create new file, name it
   `.github/workflows/release.yml`, paste the contents, commit; the same for
   `ci.yml`.

### Making a release

From the browser: Actions → Release → Run workflow, choose the branch, type
the version (`0.7.0`). The workflow runs the tests, builds the signed APK,
creates the tag `v0.7.0` and a release with `acuerdario-v0.7.0.apk`. Team
members download it from the Releases page and allow installs from that
source when Android asks. From a computer, pushing a tag does the same:

```sh
git tag v0.7.0
git push origin v0.7.0
```

Don't rewrite the history of the branch you release from: the versionCode
would go down, and Android refuses to install an older version over a newer
one.

### Moving from the old app

Up to 0.2.0 the app was "SISE Tracker" (`mx.sisetracker`), signed with another
key. Acuerdario ("SISE Tracker 2" until 0.5.0) installs beside it, with its
own empty list, and doesn't touch it. To bring the cases over:

1. In the old app (0.2.0): Ajustes → Mis expedientes → Exportar la lista.
2. In the new one: Ajustes → Importar una lista. Each case loads when it's
   opened, or in the next automatic check. Labels and notes aren't in the list:
   copy them by hand.
3. In the old app, turn off the automatic check and the hearing reminders, so
   the portal isn't asked twice and notices don't come twice.

### Changing phones, or losing one

Android's own backup is off, so the only copy of the saved cases is on the
phone. Ajustes → Respaldo → Crear un respaldo writes everything (cases,
síntesis, notes, dates) to one file encrypted with a password. Keep a copy
off the phone. On the new one: Ajustes → Restaurar un respaldo. It adds what's
missing and never deletes or replaces anything.

Nobody can recover the password, and the file is useless without it.

### Signing locally

The release build reads the same variables. Without them, `assembleRelease`
produces an unsigned APK.

```sh
SISE_KEYSTORE_PATH=/path/to/sise-tracker-2.jks SISE_KEYSTORE_PASSWORD=… \
SISE_KEY_ALIAS=sise2 SISE_KEY_PASSWORD=… ./gradlew assembleRelease
```

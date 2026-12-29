# Acuerdario

Android app that makes the federal judiciary's public SISE portal ("Acuerdos
por expediente", www.dgej.cjf.gob.mx, now administered by the Órgano de
Administración Judicial, OAJ) easier to use, and keeps a library of sentencias
from the official Buscador de Sentencias. It only uses the public portals.

Milestones and acceptance criteria live in `docs/MILESTONES.md`. Work one
milestone per PR.

## What the app does

1. **Search like the portal, natively.** Every dropdown the portal offers is
   available in the app, with the same options in the same order:
   - Circuito
   - Tipo de órgano: Juzgados / Tribunales / Otros filter (or the portal's
     own type list, if it has one)
   - Órgano: the individual juzgado or tribunal, searchable
   - Tipo de asunto
   - Tipo de procedimiento, when the portal shows it
   - Número de expediente

   "Buscar" looks the case up directly, with no captcha (see "Search flow in
   the app").
2. **Track cases.** Save a case, read its acuerdos and full síntesis,
   resoluciones, related cases and case data.
3. **Search what you've saved.** Filter saved cases by expediente number,
   órgano, label or note, sort them, and full-text search across all saved
   acuerdos.
4. **Get notified** when a saved case has new acuerdos, and the day before
   a hearing its case data sets. Checks run at the hours the user picks,
   once or twice a day or every few days, and cases that couldn't be
   updated are reported too.
5. **Keep your own notes and dates.** A short label and a note per case, and
   deadlines, meetings or hearings with their own reminder.
6. **Archive finished cases.** They stay saved and searchable, but aren't
   checked or announced.
7. **Move the list.** Export the saved cases' links to a text file and
   import them on another phone.
8. **Download a case.** One saved case as a PDF (general data, every
   acuerdo with its full síntesis) plus its published sentencias.
9. **Back up everything** to a file only the user's password opens, and
   restore it on another phone.
10. **Research sentencias** (0.7.0). Search the official Buscador inside the
    app, save the ones that help, search their whole text offline, mark
    passages, and copy a quote with its citation. Attach them to cases.
11. **Get the official file.** A saved case's "Exportar captura" (Excel) from
    the Buscador, which also has acuerdos SISE doesn't show.

## Hard rules

1. **Never solve or automate the reCAPTCHA.** No solving services, no models,
   and never call grecaptcha or submit the portal's form with `Accion=1` from
   code. The app doesn't need to: the case page is a public GET, so lookups
   build the `vercaptura.aspx` URL from the user's dropdown choices and fetch
   it directly. This direct lookup was decided for small-team use only (see
   "Distribution").
2. **Tests and CI never touch the live site.** Parsers are tested against the
   saved responses in `sise-core/src/test/resources/fixtures/`. If a fixture you
   need is missing, say so in the issue or PR instead of guessing at markup.
3. **Be polite to the server.** One request at a time, at least 2 s apart.
   - Refreshes are user-triggered, plus one background check per day, or two
     at least 4 hours apart if the user chooses so (asked for by the user in
     December 2026; acuerdos publish at most once per business day).
   - "Descargar expediente completo" gets the síntesis and documents of the
     one saved case the user asked for, through the same queue. Síntesis are
     stored, so they're never asked for twice. No "download all cases".
   - Catalogs come from the bundled snapshot (`Catalogo`, see "Search flow
     in the app"); live lists load on demand only: one circuit's list in the
     background when the user picks it (once per 30 days), or one órgano's
     form when it isn't in the snapshot. They're cached for 30 days, with a
     manual "Actualizar catálogos" action.
   - Lookups happen only for an expediente a user typed, picked from a related
     case, or shared, one per tap. Never generate, guess or iterate expediente
     numbers: no ranges, no "nearby" searches, no batch lookups.
   - Imported links (Ajustes → "Importar una lista", or several shared at
     once) are cases the user already saved elsewhere: importing makes no
     request. Each loads when the user opens it, or one by one in the next
     daily check, like a saved case's refresh. Never load them all at
     import.
   - No crawling or prefetching of cases, ever, and no prefetching of
     catalogs the user didn't open, with **one exception**: the opt-in
     catalog crawl (Ajustes → "Recorrer todos los circuitos", asked for by
     the user in October 2026 because fields vary per órgano). It is
     user-started and stoppable, off by default, catalog pages only (steps
     B–D, never case pages or síntesis), one request at a time at the
     app's 2 s minimum (the user chose 2 s over 10 s, and any connection,
     including mobile data), and never fetches a page it already saved
     (see `CatalogCrawl`). Don't go below 2 s or extend it to cases.
   - Buscador de Sentencias: the user searches, opens and exports by tapping
     the official page's own buttons, which runs its own code in a WebView.
     The app never calls its API, taps for the user, or uses the sign-in
     credential the site ships encrypted in its files (it was issued to
     their site). Its script reads only the answers named under "Buscador
     de Sentencias" below, never headers, tokens or the sign-in's answer.
     The app itself makes one request there: the document of the sentencia
     the user chose to save.
   - The portal host has **no robots.txt** (`/robots.txt` is a 404, checked
     October 2026; an earlier version of this file wrongly said it
     disallowed crawling). The limits above are about server load and
     courtesy.
4. **Don't edit `.github/workflows/`.** The GitHub App can't push workflow
   changes. If one is needed, put the proposed YAML in the PR description.
5. **Keep `:sise-core` free of Android dependencies** so its tests run on the
   plain JVM.
6. **Case text stays on the device.** Redaction on the portal is inconsistent:
   some síntesis publish parties' full names, in sensitive matters (e.g.
   amparos against incommunicado detention). So:
   - No analytics or crash reporting that could include case text.
   - Exclude the database from Android backup and device transfer
     (`android:allowBackup="false"`, or data extraction rules excluding it).
   - Notifications show only expediente, órgano and a count (hearing
     reminders and the user's dates: the kind, day and time instead of the
     count, never the date's description), with `VISIBILITY_PRIVATE`, never
     síntesis text.
   - Case text leaves the app only when the user downloads one case (asked for
     by the user in December 2026). A dialog says first that the files stay
     in Downloads, outside the app's lock, and may include names. The user's
     label, note and dates are never in them.
   - The official Excel file is the same case, saved to the same folder with
     the same warning first. A saved sentencia's document leaves only when
     the user opens it in another app or copies a quote.
   - And in an encrypted backup the user makes (asked for by the user in
     December 2026), the only way notes, labels and dates leave the phone.
     Always encrypted with a password the user types: never write one
     unencrypted, store or log the password, make one automatically, or
     upload it anywhere.
   - The exported list holds only the portal links ("Copiar enlace del
     portal" for every case): no acuerdos, síntesis or the user's notes.
   - The recent-apps screen doesn't show the app's content (Android 13+,
     `setRecentsScreenshotEnabled(false)`, which keeps screenshots working),
     and Ajustes → "Bloquear la app" asks for the device's unlock.
   - Mask personal names (same-length `*`) in any new fixture before
     committing it.

## Distribution

Private: CI builds the APK, and a small team installs it from the private
repo. The direct lookup in hard rule 1 depends on this. Don't add Play Store
publishing or any public distribution. If that's ever considered, revisit hard
rule 1 first, and restore the portal-form flow (user solves the captcha) as the
default. The portal itself points users who want to skip the captcha to the
official Portal de Servicios en Línea (www.serviciosenlinea.pjf.gob.mx,
"Consulta de Expediente", with a login or firma electrónica). That's the
sanctioned no-captcha route for anything beyond a small team.

Builds (README "Releases"):
- The release build (`mx.sisetracker2`, "Acuerdario", R8, signed with the
  team key) is the
  only one the team installs. Never hand out a debug APK as an update: it's
  signed with whatever machine built it, so Android won't install it over
  the real app, and uninstalling deletes the saved cases (backup is off,
  hard rule 6). Debug builds install beside it as "Acuerdario (prueba)"
  (`mx.sisetracker2.debug`).
- The versionCode is the commit count, so never rewrite the released
  branch's history. CI checks out the full history for it.
- R8 keeps names (`-dontobfuscate`: no crash reporting, so traces must read
  as they are), but it still moves methods between classes: read bundled
  files by absolute path (`BundledFiles`), never relative to a class. A
  relative `getResourceAsStream` resolved against `kotlin/text/` in the
  first minified build.
- The app is called **Acuerdario** since 0.6.0 (asked for by the user in
  December 2026; "SISE Tracker 2" from 0.3.0 to 0.5.0). Only what people see
  changed: the applicationId, key, Kotlin names, User-Agent, file names
  (`sise-respaldo-…`, `sise-expedientes-…`) and repository keep the old one.
- 0.3.0 started a new app with a new key, asked for by the user in December
  2026, so the old one (`mx.sisetracker`, up to 0.2.0, its own key) stays
  installed beside it with its cases. Never generate another key: an APK
  signed with it wouldn't install over the team's copies. The README has the
  key's fingerprint; check it before handing out an APK.
- An APK for the team from a cloud session: only if the environment has
  `SISE_KEYSTORE_BASE64`, `SISE_KEYSTORE_PASSWORD`, `SISE_KEY_ALIAS` and
  `SISE_KEY_PASSWORD` (the same values as the GitHub secrets). Decode the
  first to a file outside the repo, point `SISE_KEYSTORE_PATH` at it, run
  `assembleRelease`, and check the signer with `apksigner verify
  --print-certs`. Without them, say so and offer a debug APK only as
  "Acuerdario (prueba)".

## Visual design

Mexican institutional guinda (burgundy) and dorado (gold), as the user asked,
on warm ivory neutrals: the look of the federal government's and judiciary's
own documents. Error keeps the OAJ stylesheet's red `#B31217`.

- Keep every color in `ui/theme/Color.kt` so values can be swapped in later.
- Material 3 with `dynamicColor = false`, so Material You never replaces the
  brand colors.
- Light and dark schemes, both checked for WCAG AA (4.5:1 for body text) by
  `ThemeContrastTest`.
- **Calm chrome** (overhaul of 0.4.0, December 2026): bars and page share one
  ivory, status bar icons are dark in the light theme, and guinda and gold
  are accents. The one large guinda surface is `FeatureCard` (gradient from
  `#691C32` to `#4E1426`, `#5A1A2C` to `#3D121F` in dark), only for what
  matters most on a screen: a date within a week, or the case just found.
  Text on it is white, `#F1DDE2` or the light gold `#E3C487`
  (`LocalBrandColors`, `BrandColors`).
- Titles, expediente numbers and síntesis use **Literata** (bundled, SIL OFL,
  `assets/licenses/Literata-OFL.txt`; three static weights subset to Latin,
  60 KB each). Body and labels stay the system sans-serif. Síntesis read in
  `ReadingStyle` (17/28 sp), scaled by the user's text size.
- "Nuevo" badges on unseen acuerdos use `tertiary` (gold, dark text), and
  their rows and cards are tinted (`newTint`: `#FBF3E2` / `#2E2619`).
- The logo is a courthouse whose building is an acuerdo: gold pediment and
  cornice over an ivory sheet with text, on a guinda gradient
  (`ic_launcher_*`; `ic_notification` and the monochrome layer are the same
  shape in one color). In the app it's `AppLogo` (lock screen, Ajustes).
- Cards (`SiseCard`) are the brightest surface (`card`: `#FFFFFF` /
  `#211A1C`) with a hairline `outlineVariant` border and 16 dp corners;
  grouped cards (search form, settings) use 20 dp. Shapes are `SiseShapes`.
- Shared parts, in `ui/components`: `ScreenTitle` (a main screen's title,
  which scrolls away), `SiseTopAppBar` (pushed screens), `SectionLabel`,
  `SearchField` (every search box), `SiseSheet` and `OptionSheet` (every
  sheet; pickers close by sliding down), `EmptyState`, `DateColumn`,
  `CollapsingHeader`. Use these before writing a new one.
- Icons are Material icons copied as vector drawables into `res/drawable`
  (gavel for juzgados, court building for tribunales…), not the
  `material-icons-extended` library.
- Motion is quick and eased (`SiseMotion`, 280 ms): tabs fade, pushed
  screens move an eighth of the width with a fade, list items animate in
  place, the case tabs swipe, sections expand, the case header scrolls
  away.
- The theme follows the phone, or is fixed in Ajustes → "Apariencia"
  (`ThemeMode`; `MainActivity` matches the system bars).
- The empty "Mis expedientes" draws its illustration in Compose
  (`CasesIllustration`) with theme colors, so it follows the dark theme.
- The user's labels are `secondaryContainer` chips with the "label" icon;
  a date within a week is written in `secondary` (dark gold), bold.
- `ThemeContrastTest` checks text on the page, cards, new tints and the
  feature card, in both themes.
- Every main screen is checked at 200% font size (`LargeTextTest`
  screenshots): text wraps instead of being cut.

### Navigation

- `SiseNavHost` has a bottom bar with five tabs: **Expedientes** (badge with
  the unseen acuerdos), **Agenda**, **Sentencias**, **Buscar** and **Ajustes**. Each keeps
  its state, back from any goes to Expedientes, and the bar slides away on
  pushed screens (case, acuerdo, acuerdo search, portal, and the search
  pre-filled from a related case, `SearchRoute`; the tab is
  `SearchTabRoute`, the same screen).
- **Expedientes**: the next date within a week, one search box for the
  saved cases (with a row to look for the same words in the acuerdos' text),
  then the cases with news, the imported links and the rest. Archived cases
  are folded at the end ("Archivados (n)"), unfolded by typing. Removing an
  imported link can be undone.
- **Agenda** (`AgendaScreen`): every coming date of every active case, by
  month: the hearings in the saved Captura and the user's own, with "+" to
  add one. No requests.
- The bar's labels are 11 sp and stop growing at 108%: "Expedientes" gets
  about 65 dp on a 360 dp phone (`MainBarTest`).
- **Sentencias** (`ui/sentencias`): the library, one search box over the
  citation, tags, notes and whole text (hits show their page and open
  there), tag chips, and "Buscar en el portal" (`BuscadorScreen`). A
  sentencia has "Ficha" (citation, tema, cases, tags, note, passages) and
  "Texto" (page by page; tapping a paragraph copies it with its citation or
  marks it). A case has its own "Sentencias" tab.
- Acuerdos only the official file has are folded at the top of the case's
  "Acuerdos" ("n acuerdos que el SISE no muestra").
- **Case**: the header has the órgano, the next date, the label, the note
  and the actions; NEUN and OCC are on "Datos". "Fechas" has the portal's
  hearings and the user's dates (tap one to edit; past ones at the end).
  "Archivar" is in the menu, and asks first if dates are coming. Acuerdos are rows under
  month headers. Their preview (`SintesisFormat.preview`) leaves out a first
  line that is only place and date, and shows a short title line in bold;
  the acuerdo itself always shows the text whole.
- **Acuerdo**: "Anterior" and "Siguiente" move through the case's acuerdos
  (by orden), and a síntesis is asked for only once its acuerdo is on
  screen: never prefetch the neighbours (hard rule 3). "Tamaño del texto" is
  kept for all of them.

| Token | Light | Dark |
|---|---|---|
| primary (guinda) | `#691C32` | `#F0B5C3` |
| onPrimary | `#FFFFFF` | `#561D2E` |
| primaryContainer | `#F5DCE2` | `#7F2A42` |
| onPrimaryContainer | `#3D0A1A` | `#FFD9E1` |
| secondary (dark gold) | `#7A5C1E` | `#E3C487` |
| onSecondary | `#FFFFFF` | `#3E2E00` |
| secondaryContainer (selected chips) | `#F1E4C3` | `#5A4415` |
| onSecondaryContainer | `#2A1E05` | `#F7E2B5` |
| tertiary (gold) | `#BC955C` | `#D9B77E` |
| onTertiary | `#2A1E05` | `#3A2A08` |
| background / surface | `#F8F4EE` | `#171113` |
| onBackground / onSurface | `#2B2626` | `#EDE0E2` |
| surfaceVariant | `#EFE6E2` | `#3B2F32` |
| onSurfaceVariant | `#534448` | `#D8C2C7` |
| outline | `#85737A` | `#A08C91` |
| outlineVariant | `#E3D7CF` | `#43373A` |
| error (OAJ red) | `#B31217` | `#F2B8B5` |

## Architecture

- `:sise-core`: Kotlin/JVM library. Models, URL builders, HTML parsers (Jsoup),
  date parsing. Pure functions, JUnit 5 tests against fixtures.
- `:app`: Android, Kotlin, Jetpack Compose, Material 3, minSdk 26.
  - OkHttp for fetching. Send the WebView default User-Agent with
    ` SiseTracker/<versionName>` appended.
  - Room for storage, with FTS4 tables over acuerdo résumé and síntesis text,
    and over the sentencias' pages.
  - WorkManager for the daily check, and notifications for new acuerdos.
  - Native search screen with direct lookup, plus a WebView "Abrir en el
    portal" fallback (see "Search flow in the app").
  - Catalog cache in Room (circuits, órganos per circuit, tipos de asunto per
    órgano, tipos de procedimiento per órgano and tipo) with a fetchedAt
    timestamp.
- applicationId `mx.sisetracker2` (final: changing it makes a new app). The
  Kotlin namespace is still `mx.sisetracker`.
- Gradle Kotlin DSL with a version catalog (`gradle/libs.versions.toml`). Use
  current stable versions of AGP, Kotlin, Compose BOM and libraries. JDK 17.

### Data model (suggested)

- `Case`: neun (PK), organismoId, tipoAsuntoId, expediente, tipoProcedimiento,
  organoName, tipoAsuntoName, noControlOcc, caseUrl, addedAt, lastCheckedAt.
- `Acuerdo`: PK (neun, orden). numero (displayed), fechaAuto, fechaPublicacion,
  tipoCuaderno, resumen, sintesis (nullable until fetched), verAcuerdoUrl,
  firstSeenAt.
- `Resolucion`: neun, fechaIngreso, tema, archivoUrl.
- `AsuntoRelacionado`: neun, relatedNeun, expediente, organo, fechaRelacion.
- `CapturaInfo`: ordered list of (section, label, value) for the case, plus
  partyCount.
- Catalog tables: `Circuito`(num, label from the OAJ list, portalName =
  CircuitoName, nullable until circuitos.asp has loaded), `Organo`(id,
  circuito, name, kind),
  `TipoAsunto`(organoId, id, name, position) and
  `TipoProcedimiento`(organoId, tipoAsuntoId, id, name, position). Each table
  also stores fetchedAt.

As built (`data/db` and `data/catalog` in `:app`):
- `sise.db` holds the saved cases (user data: schema changes need migrations;
  schemas are exported to `app/schemas/`). `Acuerdo` adds `seen` (false for
  acuerdos a refresh found, until the case is opened: the "Nuevo" badge).
  `Case` adds partyCount. Version 2 made `acuerdos.fechaPublicacion`
  nullable (unpublished acuerdos): `Migration1To2` rebuilds the table
  keeping rowids, then recreates the FTS triggers and rebuilds the index;
  `SiseDatabaseMigrationTest` checks it against `schemas/…/1.json`.
  Resoluciones, relacionados and captura rows are
  keyed by (neun, position) and replaced on every read; captura rows keep the
  record index as `group_index`. Children cascade-delete with their case.
- `acuerdos_fts` is an FTS4 external-content table over resumen and sintesis
  (unicode61, `remove_diacritics=1`, so searches ignore accents and case).
- `catalog.db` is only a cache (destructive migrations are fine). It holds
  each loaded circuit's `portalName` (its CircuitoName) and órgano list
  (kind stored, derived from the name), tipos de asunto/procedimiento per
  órgano, and each órgano's search form hidden fields (echoed back in step D).
  The circuit list itself is bundled in `:sise-core` (`circuitos.tsv`).
- Every dropdown on the search screen is ready before it's opened: the
  bundled catalog is read on a background thread at app start
  (`SiseApp`, `Catalogo.warmUp`, `BundledOrganos`), the remembered
  circuit's list shows at once, and with no circuit chosen the órgano
  picker lists every bundled órgano. Step C needs the CircuitoName, which
  comes bundled (`circuitos.tsv`); an órgano not in the snapshot uses its
  circuit's cached or bundled name.
- Diagnostics, Ajustes → "Capturar páginas del catálogo" (off by default):
  while on, each catalog page the user's own actions load (órgano lists,
  step C forms, Accion=2 reloads) is saved under its fixture name
  (`circuitos_cir{n}`, `expedienteytipo_form_{organismo}`,
  `expedienteytipo_accion2_{organismo}_tipo{t}`) and can be shared as a zip.
  Unlike Chrome page saves these keep the hidden inputs. Capture itself
  never loads anything and never sees case pages or síntesis (hard
  rule 6). New fixtures from it still need the README entries.
  - "Guardar en Descargas" writes the zip straight to Downloads
    (MediaStore, Android 10+, no permission); on Android 8–9 it opens the
    system "save as" picker instead. "Compartir" still uses the share sheet.
- Catalog crawl, Ajustes → "Recorrer todos los circuitos" (opt-in, see hard
  rule 3): `CatalogCrawl` walks the 32 circuits' órgano lists, every
  distinct órgano's step C form, and the Accion=2 reload of each tipo that
  shows the procedimiento row, saving each page through the capture store
  (it captures even with the capture switch off). The saved pages are its
  progress: a page already saved is parsed from the store, not requested,
  so runs resume where they stopped and never fetch a page twice (deleting
  the captures starts it over). `CatalogCrawlWorker` runs it in 8-minute
  chunks (WorkManager's 10-minute limit), each queueing the next, with any
  network connection and no battery requirement; a failed request ends the chunk and retries with
  exponential backoff, and after 6 failed runs in a row the crawl turns
  itself off and says why. A page that doesn't parse (e.g. a "Nombre
  Indefinido" circuit) is kept and skipped. Estimated at ~1,500 pages:
  about an hour at 2 s, ~30 MB.

- Parse failures say where they broke: `SiseParseException.location`
  (`ParseLocation`: page section, 1-based data row, field), built from
  constants and the row number only, never page text. The lookup, refresh,
  "¿Guardar este expediente?" and síntesis errors append it to "formato
  inesperado" ("Dónde: Acuerdos, fila 16, fecha de publicación"), so a
  screenshot from normal use says what to fix. Prefer this over bulk
  "verification" lookups, which hard rule 3 forbids. New parser checks
  should throw with a location (`parseFailure`, `parsingAt`).
- `sise.db` version 3 adds two tables, by Room auto-migration
  (`SiseDatabaseMigrationTest` checks 1→2→3):
  - `case_notes` (neun, label, note): the user's own words, cascade-deleted
    with the case and kept out of every refresh, so a re-read never touches
    them. The label shows on the card and as a filter chip.
  - `pending_cases` (caseUrl, organismo, tipo, expediente, notFound):
    imported links not loaded yet. "Mis expedientes" names them from the
    link and the bundled catalog until they load (hard rule 3). Saving the
    same case any other way removes its row.
- `sise.db` version 4 adds two tables, by Room auto-migration:
  - `case_dates` (id, neun, type, fecha, hora, description,
    remindDaysBefore, updatedAt): the user's own dates. Like the notes, no
    refresh touches them.
  - `archived_cases` (neun, archivedAt). Archived cases are left out of the
    daily check, the agenda, the reminders, the badge and Home's counts
    (`getActiveCases`, `observeDates`). They stay searchable and exported,
    can be refreshed by hand, and saving the case again reactivates it.
- `sise.db` version 5 adds, by Room auto-migration:
  - `sentencias` (data, note, document type and link), `sentencia_pages` (text
    by page, with an FTS4 table like the acuerdos'), `sentencia_tags`,
    `sentencia_passages` and `sentencia_cases`. Deleting a case keeps its
    sentencias. Documents are files in the app's private storage
    (`SentenciaFiles`).
  - `acuerdos_oficiales` (neun, position): acuerdos only the official file
    has, replaced on every export and hidden once the case page lists them.
- `SentenciaDocument` reads the text on the phone: PDF with
  `pdfbox-android`, .docx with `DocxText`. `SentenciaText` (`:sise-core`)
  joins lines into paragraphs and drops repeated headers and page numbers.
  A scan or a .doc is kept without text ("Sin texto para leer aquí").
- `BuscadorWebView` keeps a stack of WebViews, because the site opens cases
  and documents in new windows. `Buscador.SCRIPT` runs before the page's
  code (`androidx.webkit` document start script) and posts answers to
  `BuscadorSession`, only from the Buscador's origin. Google Analytics is
  blocked there. A date is kept only when it's certain (the search row's, or
  the captura's when the case has one resolución): a citation with another
  sentencia's date would be worse than none.
- `CaseDate` (`data/dates`) is one date from either source; `DateSources`
  merges a case's hearings and own dates. The app never computes a legal
  deadline: the user types the day (días inhábiles and how each notification
  takes effect vary, and a wrong date could cost a case).
- **Encrypted backup** (`data/backup`, Ajustes → "Respaldo"), file
  `sise-respaldo-yyyyMMdd.sisebackup`:
  - `BackupCrypto`: PBKDF2-HMAC-SHA256 (600,000 iterations) and AES-256-GCM
    in 64 KB chunks whose nonce carries the chunk number and a last-chunk
    flag, so a cut, reordered or changed file is refused. Platform crypto
    only. The header has the version and iterations.
  - `CaseBackup`: gzipped JSON lines, one case each (the Room entities,
    `@Serializable`), then a closing line with the count and the imported
    links. Restoring is one transaction that only adds: what the phone has
    is completed, never replaced or deleted. No requests.
  - Old backups must keep opening: `version1.sisebackup` in the test
    resources was made by 0.5.0, never regenerate it. Renaming an entity's
    field or removing an enum value breaks them; a new field needs a
    default. For anything else raise `BackupCrypto.VERSION` and read both.
  - Version 2 (0.7.0) adds the sentencias with their documents. A backup
    without sentencias is still written as version 1, so 0.5.0 and 0.6.0 open
    it (they skip the official file's acuerdos).
  - "Último respaldo" is set once the file is saved or shared, not when
    it's made.
- "Exportar la lista" writes `sise-expedientes-yyyyMMdd.txt` (a header
  line, how to import it, then one `vercaptura.aspx` link per line) to
  Downloads or the share sheet (`CaseListTransfer`). Import reads any text
  for links (`CaseUrl.findAllIn`): a picked file, a shared file, or shared
  text with several links (one link still opens "¿Guardar este
  expediente?").
- Next hearings come from the saved Captura de Información
  (`Audiencias`, see the protocol section): the case header and card show
  the soonest one from today on, gold within a week, and "Mis
  expedientes" can sort by it. `HearingReminders` posts a reminder at 9:00
  the day before each one (Ajustes → "Recordar audiencias", on by
  default), from saved data only: one unique WorkManager job waits for the
  next reminder time and is rescheduled whenever the dates or
  the setting change, after each daily check, and on app start. Each
  date is announced once; one whose time has already passed isn't.
  The user's own dates go through it too, whatever that setting is, each
  with its own reminder (`ReminderTime`: 9:00, the same day or 1, 3 or 7
  days before; an early same-day one an hour before). Changing a date
  announces it again; a reminder time already past when it's typed doesn't.
- The daily check records what it did (`CheckReport`: when, cases read of
  total, how many had news, imported links loaded, the error that stopped
  it), and Ajustes shows it with the next check's earliest time, for "it
  didn't tell me" questions. New-acuerdos notifications are grouped under
  a summary from two cases on.
- The automatic check's schedule is `CheckSchedule` (every n days or twice a
  day, and the hours; 8:00 by default). `DailyCheckScheduler` keeps one
  one-time job queued for the next hour, and each run queues the next one: a
  periodic job drifts. `minGap` still spaces checks if a job runs twice.
- A check reports every case it couldn't update (`FailedUpdatesNotifier`: one
  notification with expediente numbers and the reason, cleared by the next
  clean check): failed or not-found cases, and those it didn't reach when it
  stopped or spent its 8 minutes (WorkManager allows 10). Then the next check
  starts with those (`CheckReport.resumeAfter`).
- `CaseDownloader` runs as one WorkManager job per case. It re-reads the case,
  fetches missing síntesis and each resolución's document, and writes the PDF
  (`CasePdf`: letter size, an index, each acuerdo on its own page) to
  `Descargas/Acuerdario/{expediente} NEUN {neun}`; on Android 8–9 the files
  go to the share sheet. What the portal doesn't give is marked in the PDF,
  and it stops asking after two failures in a row. Robolectric has no
  `PdfDocument`, so tests draw on bitmaps (`PagedDocument`).
- App lock (off by default): the app opens locked, and locks again after
  a minute in the background (a file picker or the share sheet doesn't
  lock it). While locked, the lock screen replaces every screen, so no
  dialog or sheet shows above it; the navigation back stack is kept.
  Unlocking uses Android's BiometricPrompt (fingerprint, face or screen
  lock) on Android 11+, the screen-lock confirmation before, and needs a
  screen lock on the device. No new library: `androidx.biometric` has had
  no stable release since 1.1.0.

## SISE protocol reference

### TLS

- www.dgej.cjf.gob.mx serves a Let's Encrypt "Gen Y" chain: leaf ← YR2 ←
  ISRG Root YR (seen October 2026). Root YR isn't in Android's trust store
  yet, and the server doesn't send the Root YR certificate cross-signed by
  ISRG Root X1, so Android can't verify the portal ("no se pudo conectar")
  even though Chrome can.
- The app bundles Root YR (`res/raw/isrg_root_yr.pem`) and trusts it only
  for `cjf.gob.mx` and its subdomains (`res/xml/network_security_config.xml`).
  Verification stays on. `PortalTrustTest` checks a saved copy of the chain.
- TLS failures surface as their own error (`PortalError.SECURE_CONNECTION`),
  not as "no connection". If the portal changes CA again, update the bundled
  root and the saved chain together.

### Search pages (classic ASP, windows-1252)

The portal's search is a chain of plain form pages. The app reads steps A to D
for its dropdowns. Those pages have no captcha. It never performs step E; it
fetches the case page directly instead.

**A. Circuits.** Fixture: `oaj_circuitos_excerpt.html`.
- The list lives on the OAJ's "Consulta de Datos de Expedientes" page
  (`https://www.oaj.gob.mx/micrositios/dggj/paginas/serviciosTramites.htm?pageName=servicios%2Fexpedientes.htm`).
  It's `select#circuito` with 32 options, values `1` to `32`, plus a `-1`
  "Seleccione un circuito" placeholder.
- Labels combine ordinal and state, e.g. `Primer Circuito Ciudad de México`,
  `Vigésimo Primer Circuito Guerrero`. Show them exactly as given, typos
  included (`Decimosexto Circuito Guanuajuato`).
- The option value is **not** always the portal's `Cir`. The OAJ page's
  script opens the `href` that its map data
  (`…/dggj/data/mapa/datos_expedientes.json`, fixture
  `oaj_datos_expedientes.json`) gives for that value. Only 1–10, 20 and 30
  keep their number; e.g. 11 → `Cir=41`, 16 → `Cir=45`, 32 → `Cir=109`.
  `Cir=16` itself returns an empty page titled "Nombre Indefinido" (seen
  October 2026; that's why only the Primer Circuito worked at first).
- The app keeps the OAJ number as the circuit's identity (cache keys,
  "último circuito") and maps it to the portal's `Cir` only where it builds
  `circuitos.asp` URLs and the step C `Circuito` field
  (`Circuitos.portalCir`). The page's own hidden `Circuito` input holds the
  portal number (e.g. 45).
- **Bundle this list in the app** as a static resource (`circuitos.tsv`:
  number, label, portal `Cir`), with tests that check it against both
  fixtures. Don't fetch the OAJ page, which is ~700 KB,
  mostly map SVG. Circuits change very rarely; when they do, update the
  fixture and the bundled list together.
- `CircuitoName`, the value sent in form bodies, is **not** the OAJ label. It
  is the uppercase name shown on `circuitos.asp` (e.g. `PRIMER CIRCUITO`).
  Read it from the `td` after the `th` containing "Circuito:", trimmed and
  without `&nbsp;`, when loading the órgano list, and store it with the
  circuit.

**B. Órganos.** `GET /internet/expedientes/circuitos.asp?Cir={n}&Exp=1`.
Fixture: `circuitos_cir1.html`.
- One flat `select[name=Organismo]` inside `form[name=Editar]`: no optgroups,
  no type selector and no placeholder option. The Primer Circuito has 184
  options. Option values are the organismo IDs used everywhere else (767,
  18, 500…).
- Options don't have closing `</option>` tags; let Jsoup handle it. Some
  labels end with a period (`…del Primer Circuito.`); keep labels exactly.
- The page shows the circuit name as text ("Circuito: PRIMER CIRCUITO").
- Its form POSTs `Organismo`, `Buscar=Buscar`, `Circuito` and `CircuitoName`
  to step C. Confirmed by device captures (`circuitos_cir1.html`,
  `circuitos_cir21.html`): the hidden `Circuito` holds the portal number
  (51 for OAJ circuit 21) and `CircuitoName` the same uppercase name the
  page shows. The app supplies both from the circuit list and the parsed
  name.
- The list mixes jurisdictional and administrative bodies (Comisión de
  Disciplina, Secretaría General de Acuerdos…) and Plenos Regionales.
- Closed órganos stay listed, with their active period in the name, e.g.
  `… Procesos Penales Federales en la Ciudad de México (13/12/2001 -
  31/08/2024)` (4 in the Primer Circuito: 555, 25, 52, 60). The spaces
  around the dash are optional: closed plenos in the Vigésimo Primer
  Circuito read `(16/01/2023-15/01/2024)`. Keep the label
  as-is. When the end date is in the past, also show a small "Cerrado" chip.
  Their cases stay searchable.
- Tipo de órgano is derived from the name, because the page has no type
  selector. Match only the leading noun, allowing up to two ordinal words
  before it (`^(?:\p{Lu}\p{Ll}+\s){0,2}Juzgado\b` → Juzgados, same with
  `Tribunal` → Tribunales, anything else → Otros).
  - Don't use "contains Tribunal": "Unidad de Instrucción de la Comisión de
    Conflictos Laborales del Tribunal de Disciplina Judicial" is Otros.
  - Primer Circuito: 79 Juzgados, 92 Tribunales, 13 Otros. Otros covers the
    Plenos Regionales and administrative bodies.

**C. Form and tipos de asunto.** `POST /internet/expedientes/ExpedienteyTipo.asp`
with the four fields from B. No captcha is needed to load it. The response
form is `name="Editar"`:
- The chosen órgano's name is the `td` after the `th` containing "Órgano
  Jurisdiccional:".
- `select[name=TipoAsunto]`: options depend on the órgano. Its `onchange`
  calls `CargaTipoProcedimiento()`.
  - The fresh form has no placeholder and nothing selected. The app shows its
    own "Selecciona…" hint and requires an explicit choice.
  - Tipo IDs are global: the same ID has the same label at every órgano seen
    (e.g. 11 = Amparo en revisión at every tribunal colegiado).
  - **The list depends only on the órgano's class** (crawl of all 32
    circuits, October 2026: 949 distinct órganos). Every form listed
    exactly its class's list from `tipos_asunto.tsv`: 481 juzgados the
    same 10, 264 colegiados de circuito the same 14, 39 colegiados de
    apelación 6, 143 tribunales laborales 8, 10 plenos regionales 3, and
    the Comisión de Conflictos Laborales (930) and its Unidad de
    Instrucción (6207) the same 3. No other tipo ID or label appeared.
  - Exceptions, with **no tipos at all**: the six administrative bodies
    (6315–6320) and four juzgados of the Centro Auxiliar de la Segunda
    Región (1275, 1277, 1288, 1293). The Centro Auxiliar de la Primera
    Región's juzgados have the normal list.
  - Some órganos offer **no tipos at all** (Secretaría General de Acuerdos,
    Comisión de Disciplina, Comisión de Investigación). Show "Este órgano no
    tiene expedientes consultables en el portal" and disable Buscar.
  - Labels sometimes end with a period or are abbreviated ("Amp Ind, Proc Fed
    Penales en 2a Instancia…"). Keep them exactly.
- `tr#regTipoProc select[name=TipoProcedimiento]`: the select is always in
  the markup, but the row is shown only when TipoAsunto is 6, 9, 125 or 126
  (see `EjecutaAntes()`). Show it in the app under the same rule.
  - Tipos 125 and 126 appear at the Tribunales Colegiados de Apelación
    (e.g. 4343). 6 and 9 haven't been seen yet.
  - On the fresh form (step C), this select always has the same 9 default
    options (276 Apelación … 4258 Sumario), whatever the órgano, including
    the 1183/2025 page. **Don't use them.** The real list comes from the
    Accion=2 reload for the chosen tipo (step D).
- `input[name=Expediente]`: maxlength 15. It has been `n/yyyy` so far, but
  don't reject other shapes; just warn.
- Hidden fields: `Circuito`, `CircuitoName`, `Organismo`, `OrgName`,
  `TipoOrganismo`, `Accion`. In the 1183/2025 result page `OrgName` and
  `TipoOrganismo` are empty, but the form the app itself loads (device
  capture `expedienteytipo_form_500.html`) has `OrgName` set to the órgano's
  name and `TipoOrganismo` = `0`. Still take the órgano's name from the
  órgano list (B) or the case page header; the hidden fields are echoed
  back as received in step D.
- `div#recaptchaArea`: reCAPTCHA v2 with explicit render.
- The existing fixture `expedienteytipo_result_1183-2025.html` contains this
  same form, so the parser can be built now.
- The app sends the CircuitoName read from the circuit's órgano list (B).
  If that page doesn't show one, it sends it empty; unverified whether the
  portal then still lists the tipos.

**D. Tipos de procedimiento.**
- Changing TipoAsunto submits the form with `Accion=2`. The server re-renders
  it with that tipo's procedimiento options.
- Natively, make the same POST (`Circuito`, `CircuitoName`, `Organismo`,
  `OrgName`, `TipoOrganismo`, `TipoAsunto`, `Expediente`, `Accion=2`), and
  only when the tipo shows the row.
- **Confirmed** by `expedienteytipo_accion2_4343_tipo125.html` (órgano 4343,
  tipo 125). The reloaded form:
  - has tipo 125 `selected`;
  - shows the row: `tr#regTipoProc` has `style=""` instead of
    `display:none`, so the parser can read visibility from the markup;
  - offers 11 procedimientos with IDs that have nothing in common with the
    9 defaults: 22800 Apelación … 22810 Otro;
  - has no procedimiento selected (the app requires an explicit choice).
- **They're per tipo**: all 39 apelación tribunals return the same 11 for
  tipo 125 (22800–22810) and the same 12 for tipo 126 (22450–22461, in the
  portal's own non-numeric order) (crawl, October 2026). The cache stays
  per (órgano, tipo).

- The fresh form already contains an empty, zero-size `iframe#ifr`. It only
  gets a `vercaptura.aspx` src after a search. Treat `iframe#ifr` as a case
  URL only when its src contains `/siseinternet/reportes/vercaptura.aspx`.

**E. Portal lookup (not used by the app, except in the WebView fallback).**
On the portal, Buscar posts `Accion=1` plus `g-recaptcha-response`, and the
page then shows
`<iframe id="ifr" src="https://www.dgej.cjf.gob.mx/siseinternet/reportes/vercaptura.aspx?tipoasunto=…&organismo=…&expediente=…&tipoprocedimiento=…">`.

**Encoding.** These pages declare `charset=windows-1252` (a superset of
ISO-8859-1). Decode responses as windows-1252. Form bodies must be URL-encoded
as windows-1252, because
`CircuitoName` and `OrgName` contain accents. OkHttp must send those bytes as-is.

**Dropdown parsing.**
- Keep every option's value and label exactly, in page order.
- Skip only placeholder options (value `0` or empty).
- Decode labels as windows-1252 and normalize whitespace.

### Search flow in the app

1. **Native search screen**: the choices are rows of one card, each opening
   a sheet, then the expediente number; "Buscar" stays above the keyboard.
   In this order:
   - Circuito (from A), a sheet with a search box, each item as ordinal over
     state ("Primer Circuito" / "Ciudad de México"); the row shows the label.
     It starts with "Todos los circuitos" (no circuit): the órgano picker
     then lists every circuit's órganos, and picking one chooses its
     circuit (with no request: its bundled or cached list shows). A
     remembered circuit is the default.
   - **Bundled snapshot** (`Catalogo` in `:sise-core`, from the October
     2026 crawl): every circuit's órgano list (`organos.tsv`), each
     órgano's tipo list class (or none), the procedimientos of tipos 125
     and 126 (`tipos_procedimiento.tsv`), and each circuit's CircuitoName
     (`circuitos.tsv`). Picking a circuit shows its bundled list at once;
     the live list then loads in the background (once per 30 days) and
     replaces it, and the snapshot stays if that fails. Step C requests
     use the bundled CircuitoName, so they never need the órgano list
     first. Refresh the snapshot by rerunning the crawl and regenerating
     the TSVs from its pages (`CatalogoTest` checks them against the
     committed circuit pages and forms).
   - Órgano picker (from B): the field opens a full-height sheet
     (`OrganoPicker`) with a search field (words of the name, or the
     organismo number), filter chips and the matching órganos in a lazy
     list, so even all 949 scroll smoothly; with every circuit listed,
     they're grouped under a sticky header per circuit. An exact organismo
     number comes first; a number no list has is offered as is
     ("Organismo 9999", for órganos newer than the snapshot). Once chosen,
     the field shows the full name and describes it ("Tribunal Colegiado
     de Circuito · Penal").
   - Filter chips in the picker, each row offering only what the list
     has: Tipo de órgano (Juzgados / Tribunales / Otros) and the class
     within it (`OrganoClase`: Colegiados de Circuito / de Apelación /
     Laborales, Plenos Regionales…), then Materia (`Materia`: Penal, Civil,
     Administrativa, Trabajo, Mercantil, Mixta for juzgados and tribunales
     whose name states none). Class and materia come from the name, like
     the kind (`Tribunal Unitario` counts as Apelación; "Extinción de
     Dominio" as Civil; "Ejecución de Penas" as Penal). Closed órganos are
     hidden unless "Incluir cerrados" is on.
   - Tipo de asunto dropdown, shown **at once**, with no request for any
     órgano in the snapshot (most lookups are amparos directos at
     tribunales colegiados, so Buscar is a single GET of the case page):
     - from the cache if the órgano's list was loaded in the last 30 days;
     - else the órgano's own list from the bundled snapshot (`Catalogo`);
     - else (an órgano created after the snapshot, or a typed organismo
       number it doesn't have) the tipos of its name's class
       (`tipos_asunto.tsv`), or every known tipo if the class has none,
       and one step C request then loads its own list in the background
       ("Consultando los tipos de este órgano…"), dropping a chosen tipo
       it doesn't offer. If that fails the guess stays, and "¿No aparece
       el tipo? Cargar la lista de este órgano del portal" retries.
   - Tipo de procedimiento dropdown, only when the portal would show it
     (from D): cached, else bundled for tipos 125 and 126 (shown at once,
     with no "Cargando…"), else the Accion=2 reload.
   - Número de expediente field, with a numeric keyboard that allows `/`.
   - "Órganos recientes" chips for quick re-selection.
   - Remember the last circuit used.
   - No placeholder text in the fields, and Android autofill and keyboard
     autocorrect are off (`MainActivity`, `KeyboardOptions`).
2. **"Buscar"** builds
   `vercaptura.aspx?tipoasunto={TipoAsunto}&organismo={Organismo}&expediente={n/yyyy}&tipoprocedimiento={p}`
   and fetches it through the request queue.
   - `p` is `0` unless the tipo shows the procedimiento row; then it's the
     chosen procedimiento's value (e.g. 22807 for Sumario under tipo 125).
     That second part is still unverified, since every case URL seen so far
     had `0`. Keep the choice in one function.
   - For those tipos, the not-found message also offers "Abrir en el portal",
     in case the guess is wrong. Don't retry automatically with other
     values.
3. **Result**, in a sheet over the form, which stays as it was when the
   sheet is closed:
   - If `#lblNEUN` has a value, show a preview (órgano, tipo, number of
     acuerdos, latest acuerdo date) with "Guardar".
   - Otherwise show "No se encontró el expediente. Revisa el órgano, el tipo
     de asunto y el número."
   - **Not found, confirmed:** the portal returns the normal page shell with
     every header span empty (`#lblNEUN`, `#lblNombreOrgano`, …), no
     acuerdos, resoluciones or related-cases tables, and no error message of
     its own. Detect it by an empty `#lblNEUN` only, never by missing tables,
     because a real case can have zero acuerdos. A wrong órgano or tipo for a
     real number most likely looks the same, which the message covers.
4. **Fallback "Abrir en el portal":**
   - Opens `circuitos.asp?Cir={n}&Exp=1` in a WebView, where the user searches
     on the portal and solves its captcha by hand.
   - The app watches `shouldInterceptRequest` (observe only, return null) for
     path `/siseinternet/reportes/vercaptura.aspx` and offers "¿Guardar este
     expediente?". Keep the query values exactly as given.
   - This is for when direct lookup fails, e.g. after the portal changes.

**Other ways in:**
- Accept a shared or pasted `vercaptura.aspx` link (Android share intent).
  Several links in one share, or a shared exported list, open "Importar
  expedientes" instead (see "As built").
- From a related case ("Asuntos Relacionados"), "Buscar este expediente"
  pre-fills the search screen with its expediente. If the cached catalogs
  match the órgano name and the tipo de asunto (the part after the last
  `" - "`) exactly, it pre-fills those too, and the user only taps Buscar.

**Ways out:**
- "Copiar enlace del portal" (a saved case's menu, next to "Ver en el
  portal") and "Copiar enlace" (the search result card, before saving)
  copy the case's direct `vercaptura.aspx` URL: the stored `caseUrl`, or
  the lookup's. Only the URL, never case text (hard rule 6). It opens the
  case in any browser with no captcha (a public GET), and pasting or
  sharing it back into the app finds the same case. Copying makes no
  request. Android 13+ confirms every copy itself, so the app shows
  "Enlace copiado" (a toast, visible above sheets) only on Android 12L and lower (`rememberCopyPortalLink`).

### Case page (ASP.NET WebForms, UTF-8): public GET, no cookies needed

`GET https://www.dgej.cjf.gob.mx/siseinternet/reportes/vercaptura.aspx?tipoasunto={t}&organismo={o}&expediente={n/yyyy}&tipoprocedimiento={p}`

The slash in `expediente` may be raw or `%2f`; both work.

**Header spans:**
- `#lblNombreOrgano`: `"{órgano} - {tipo asunto}"`. Split on the last `" - "`.
- `#lblNEUN`: NEUN, the stable unique case ID. Use it as the primary key.
- `#lblNoExpedienteAsignado`: the expediente.
- `#lblNoControlOCC`: control number of the Oficina de Correspondencia Común.
- `#lblNumResultado`: contains "Listado de Resoluciones (N)"; empty when
  the case has none (1068/2025).

**Captura de Información** (`div#pnlVista`):
- One accordion per party. The header is `div.accordionHeader > span`, with
  names redacted as `*****`. It is followed by `div#pBody{digits}`.
- The panels are identical copies of the case data. Parse the first one and
  store partyCount = number of panels.
- Inside a panel, each section is a `table.div_principal`. Its title is in
  `tr.colapsable_vc > td`, and the nested table rows are label/value `td`
  pairs.
- Labels repeat (several "Fecha señalada para audiencia
  constitucional(diferimiento)"), so keep an ordered list, not a map.
- Labels have irregular whitespace ("Fecha  presentación"); normalize it.
- Section titles seen so far (exact text): Datos Generales, Actos Reclamados,
  Resolucion Inicial, Audiencia, Sentencia, Sentencia Recurso Contra Sentencia,
  Suspension Audiencia Incidental, Suspension Suspension Definitiva,
  Suspension Suspension De Plano, Suspension Suspension Provisional.
- `div#panelVacio` exists, and the section may be empty for some cases.
- Within a section, each nested table is one record (e.g. each audiencia
  diferimiento); the parser keeps its index as `CapturaEntry.group`. Records
  after the first start with an empty `tr.fila_agregada` separator row.
- The page ends with a script that hides every cell containing
  "Observaciones" in the panels (jQuery `:contains`, case-sensitive), plus the
  value cell next to such a label. The app drops the same entries, even
  though no fixture has one yet.
- Hearings (1183/2025, section "Audiencia" and "Suspension Audiencia
  Incidental"): each record has "Fecha señalada para audiencia
  {constitucional|incidental}" (`dd/MM/yyyy`) and "Hora señalada para
  audiencia …" (`HH:mm`); each postponement is another record whose labels
  end in "(diferimiento)" (the date label with no space before it, the hour
  label with one); "Fecha celebración audiencia constitucional" (and its
  hora) appear once it was held. `Audiencias` takes each kind's last record
  in page order as its current date, and a celebración on or after it as
  held. Labels are matched without accents, case or spacing. Tribunal
  cases may have none of these.

**Asuntos Relacionados** (`table#grvAsuntosRelacionados`):
- Per-row span IDs end in `_lblContenido` (NEUN), `_lblNúmeroExpediente`
  (non-ASCII `ú` in the ID!), `_lblOrgano` and `_lblFechaPresentacion`
  (header "Fecha relación").
- With no related cases, the grid shows either the message cell (see
  "Empty grids") or one placeholder row: NEUN `0`, empty expediente and
  date, órgano `ASUNTO NO RELACIONADO` (1068/2025 at 721). Skip both.
- This links instances: 1183/2025 (juzgado) ↔ 293/2026 (tribunal colegiado,
  revisión). The app should offer to open or save the related case. A related
  case's tipoasunto/organismo IDs aren't in this table; resolve them from the
  cached catalogs by name (see "Other ways in").

**Resoluciones** (`table#grvReporteSentencias`):
- Spans `_cmdAsuntoNeunid`, `_lblFechaIngreso` (dd/MM/yyyy) and `_lblTema`.
- The document link `a[id$=_SentenciasLinkButton]` has
  `onclick="AbrirVentana('http://sise.cjf.gob.mx/SVP/word1.aspx?arch=…&sec=…&svp=1')"`.
  Take the URL from the onclick and HTML-decode `&amp;`. Ignore the `__doPostBack`
  href.
- The URL is cleartext `http://`, but the same host serves it over HTTPS
  (GlobalSign certificate, checked December 2026). "Ver documento" opens the
  link in the browser; the case download fetches it only through
  `SiseUrls.secureDocument` (HTTPS, that host and path only).
- It returns the document itself, inline: for 1183/2025 a 28-page
  `application/pdf` marked "PJF - Versión Pública", with names masked. Other
  types are told by their first bytes (`DocumentType`); a page that isn't a
  document is a failure.

**Empty grids.** A grid with no rows shows one message cell instead
(verbatim, 293/2026 in October 2026): `<td colspan="5">No existen Sentencias
asociadas para este expediente</td>` in `grvReporteSentencias`, and
`<td>No existen Asuntos relacionados para este expediente</td>` (no header row,
no colspan) in `grvAsuntosRelacionados`. Skip such rows (one cell, no IDs or
links) in every grid; treating them as data made every case without
resoluciones fail with "formato inesperado".

**Acuerdos** (`table#grvAcuerdos`, inside a scroll div; no paging seen at 28
rows). Columns: No., Fecha del Auto, Tipo Cuaderno, Fecha de publicación,
Resumen, Ver síntesis completa.
- `td[0] span[id$=_lblContenido]`: the displayed number.
- `td[1]`: fecha auto, `dd-MM-yyyy`.
- `td[2]`: tipo cuaderno (Principal / Incidental; at tribunals it shows the
  asunto type).
- `td[3]`: fecha publicación, `dd-MM-yyyy`, or `&nbsp;` for an acuerdo
  **not published yet** (1068/2025 at 721, October 2026: its newest acuerdo
  had an auto date only). The DoVerAcuerdo link then passes `""` as the
  publication date, and `VerAcuerdo.aspx` with an empty
  `listaFPublicacion` answers "Error al recibir los parámetros de
  consulta" with every span empty. So `Acuerdo.fechaPublicacion` is
  nullable: the app shows "sin publicar", shows the résumé instead of
  fetching the síntesis, and a later refresh fills the date in (the
  acuerdo keeps its orden, so it's not "new" again). Before this, the
  whole page failed with "formato inesperado".
- `td[4]`: resumen. HTML entities and newlines; truncated with `" ..."` when
  long. The cell text uses `\n` (the markup around it uses CRLF), some cells
  start with a line break and some end with `" \n"`; the parser drops leading
  blank lines and trailing whitespace, which keeps the prefix relation with
  the síntesis.
- `td[5] a[id$=_lnkTicketLink2]`: href
  `javascript:DoVerAcuerdo(org, orden, neun, asuntoId, "dd/MM/yyyy 12:00:00 a.m.", "dd/MM/yyyy 12:00:00 a.m.", "n/yyyy")`
  with `&quot;` entities in the raw HTML.
- `asuntoId` is not the case URL's `tipoasunto`. For the tribunal case
  293/2026 the case page is `tipoasunto=11&organismo=18` (seen in the
  postback deltas' `formAction`), but its DoVerAcuerdo links pass
  `asuntoId` 1. Always build the síntesis URL from the link's own arguments.

Gotchas for this grid:
- **Key acuerdos by `orden` (2nd argument), never by the displayed No.** Orden
  has gaps (1, 2, 4, 5, 6, 8…). Detect new acuerdos by set difference on orden,
  not by max.
- The page also contains the `function DoVerAcuerdo(...)` definition. Only
  parse arguments from `a[href^="javascript:DoVerAcuerdo"]`.

### Acuerdo síntesis page: public GET

`GET https://www.dgej.cjf.gob.mx/siseinternet/Actuaria/VerAcuerdo.aspx?listaAcOrd={orden}&listaCatOrg={org}&listaNeun={neun}&listaAsuId={asuntoId}&listaExped={n/yyyy}&listaFAuto={dd/MM/yyyy}&listaFPublicacion={dd/MM/yyyy}`

- Built from the DoVerAcuerdo arguments, with dates trimmed to the date part.
  Confirmed by the server's own postback responses (see fixtures).
- Small UTF-8 page titled "Ver síntesis completa." It shows the full
  síntesis, not the acuerdo document itself. Spans:
  - `#lblNoExp`: expediente.
  - `#lblFAuto`: fecha del auto, `dd/MM/yyyy`.
  - `#lblFPublica`: fecha de publicación, `dd/MM/yyyy`.
  - `#lblAcuerdo`: the síntesis text. Plain text with `\n` line breaks that
    separate headings and paragraphs, sometimes with blank lines between
    paragraphs. Keep internal blank lines; trim trailing ones. It can start
    mid-sentence in lowercase (e.g. `téngase por recibida…`); don't
    capitalize it.
- Observed in 3 of 3 samples (juzgado and tribunal): the grid's `Resumen` is
  exactly the first 255 characters of this síntesis, cut mid-word if needed,
  followed by `" ..."` (259 characters in total).
- Assumed, not yet verified: when the résumé doesn't end in `" ..."`, it is
  already the whole síntesis, so the app skips fetching this page. Keep that
  check in one function so it's easy to change if a counterexample shows up.
- Length varies enormously: from one line to 21,500+ characters (effectively
  the whole auto, with quoted tesis, numbered lists inside quotes, and ALL-CAPS
  section headings such as `SUSPENSIÓN DE PLANO` or `HABILITACIÓN.`). The
  detail view must scroll long text smoothly and keep it selectable. Styling
  short ALL-CAPS lines as headings is a nice touch.
- Redaction is inconsistent. Some síntesis mask names with `*****`, others
  publish them in full.
- The portal's anonymizer can mask more than names, e.g.
  `293********************` where a toca number appeared. Show the text
  as-is; never try to "fix" masked text.

### Buscador de Sentencias (December 2026)

`https://ejusticia.cjf.gob.mx/BuscadorSISE/#/BusqExpediente`: an Angular app
over ~11.6 million sentencias, public, no login or captcha to search (its only
captcha is on the suggestions form); `robots.txt` is a 404. It signs in to its
API by itself, see hard rule 3. Known from the user's HAR recordings; the API
host (`apisise.cjf.gob.mx`) resets connections from the cloud environment, so
only an offline replay was tested.
- Routes: `BusqExpediente`, `ResultBusq` and `Detalle/{NEUN}` (one case, with
  the buttons "Sentencia" and "Exportar captura"). Results open a case with
  `window.open` after a server answer, so the WebView needs
  `javaScriptCanOpenWindowsAutomatically`.
- Answers the script reads (fixtures `buscador_*`): `por-sentencia/buscar`
  (rows with NEUN, órgano, tipo, materia, date `dd-MM-yyyy`, tema, síntesis,
  SintesisOrden), `por-numero-expediente/registro-info` (header and
  captura), `por-numero-expediente/lista-resoluciones`, the document's
  `wsSentenceFinder/api/Sentencia`, and the exported file.
- A document's answer has `sURLVesionPublica`, the public
  `https://sise.cjf.gob.mx/SVP/word1.aspx` link the app already accepts, or
  the file in base64. The link's `sec` can hold a person's name.
- **"Exportar captura"** (`detalle-asunto/exportar`, `IdFormato` 3): a real
  .xlsx with the sheets `registro_informacion` (every party's captura),
  `sintesis_acuerdos` (newest first, each síntesis **whole**; no orden),
  `listado_resoluciones` and `asuntos_relacionados`. Text cells are inline
  strings. `ExpedienteOficial` reads the acuerdos and matches them to the
  case page's by auto date and résumé, only when one fits.
- **SISE's case page doesn't list every acuerdo.** For 1183/2025 it has 28 and
  the official file 34: the other 6, all "Citatorio" to a defender (December
  2025 to March 2026), never appear there. So the daily check can't
  announce acuerdos like those; exporting the official file shows them.
- Sentencias of Tribunales Laborales have cleartext `http` links on another
  host: they can't be saved, and open in the browser.

### When the portal is overloaded

Seen 27 December 2026, 02:36–02:50 Mexico City time; by 15:49 the same pages
answered in under 1 s.
- Only pages that query a real case were affected: the `.asp` search pages,
  síntesis pages and a nonexistent expediente still answered in about 1 s.
- **Failures look like valid answers.** 1183/2025 (28 acuerdos, 1
  resolución) came back HTTP 200 as **not found** after 30.6 s, and, after
  60.8 s, with its header but "No existen Acuerdos asociados para este
  expediente", "Listado de Resoluciones (0)" and no
  `grvReporteSentencias` table. The times fit a 30 s query timeout whose
  error the page hides (inferred). Other tries didn't answer within 60 s;
  293/2026 loaded whole after 18 s.
- So the app (`PortalError.BUSY`, "El portal está saturado"):
  - rejects any `.aspx` answer whose headers took 25 s or more
    (`OkHttpSiseClient.BUSY_AFTER_MILLIS`), and treats timeouts as the
    portal's, not the connection's. The 40 s read timeout is deliberate:
    waiting longer mostly gets the false answers;
  - treats a refresh with no acuerdos, for a case that had some, as a
    failure, and never erases stored lists because the page shows them empty;
  - skips one busy case in the daily check, and stops it after two in a row.
- "Not found" is only real when it's fast.
- The catalog had one change since October 2026: órgano 6207 is now "Unidad
  de Instrucción de Conflictos Laborales del Tribunal de Disciplina
  Judicial" (live lists replace the bundled name).

### Postback (reference only: don't use)

Clicking "Ver síntesis" does an UpdatePanel async postback:
- Request fields: `ScriptManager1=updPanel|AcuerdoLinkButton`, the hidden
  fields, `__ASYNCPOST=true`, header `X-MicrosoftAjax: Delta=true`.
- The response is MS AJAX delta format: repeated `length|type|id|content|`.
  `length` counts characters (UTF-16 units), not bytes, and content may
  contain `|`, so parse by length.
- The only useful block is `scriptStartupBlock`, which calls
  `AbrirVentanaTotal('../Actuaria/VerAcuerdo.aspx?…')`. We build that URL
  directly instead.

### Formats

- `.asp` pages are windows-1252; `.aspx` pages are UTF-8. Fixtures are saved as
  UTF-8; see the fixtures README for how each one was captured.
- Dates: grid `dd-MM-yyyy`; spans `dd/MM/yyyy`; DoVerAcuerdo args
  `dd/MM/yyyy 12:00:00 a.m.`.
- Line breaks carry meaning in résumés and síntesis. With Jsoup, read them
  with `wholeText()` (then decode/trim), not `text()`, which collapses
  newlines.

## Fixtures

See `sise-core/src/test/resources/fixtures/README.md` for the file list,
expected values to assert, and what's still missing.

## Commands

- `./gradlew :sise-core:test`: fast parser tests.
- `./gradlew testDebugUnitTest assembleDebug assembleRelease`: what CI runs
  (the release build is unsigned without the `SISE_*` variables, but R8 runs).
- `SISE_SCREENSHOTS_DIR=/some/dir ./gradlew testDebugUnitTest`: the
  Robolectric UI tests also save PNGs of the screens there.
- Robolectric is pinned to SDK 34 (`app/src/test/resources/robolectric.properties`):
  its SDK 35+ runtimes need Java 21, and the build uses JDK 17.

## Conventions

- Kotlin official style, coroutines, no `!!`.
- Every parser change ships with fixture tests.
- Keep test names ASCII (no accents in backticked names): they become class
  file names, which fail to compile on JVMs with a non-UTF-8 file encoding.
- `:sise-core` also runs on Android (API 26+), and lint's NewApi check doesn't
  cover plain JVM modules. Use the charset-name overloads of
  `URLEncoder`/`URLDecoder` (the `Charset` ones need API 33), and avoid other
  JDK APIs newer than API 26. The app enables core library desugaring (with
  NIO), which Jsoup needs.
- Text fields go in screens or a `SiseSheet`, not an `AlertDialog`, where
  Robolectric never goes idle.
- Keep user-facing strings in Spanish (`strings.xml`), with code and comments in
  English.
- When you learn something new about the portal, update the protocol section
  of this file in the same PR.

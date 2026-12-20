# Private Release Setup (linuzzx/twine)

Dieser Branch (`private-release`) existiert nur für private APK-Releases mit dem Balanced Home Feed. Er ist der Standardbranch des Forks, damit der geplante Workflow läuft. Für Code-Arbeit an der App gelten die Regeln aus `AGENTS.md`, gearbeitet wird aber auf `balanced-home-feed`, nicht hier.

## Branches

- `main`: Spiegel von `msasikanth/twine` (Upstream). Nichts Eigenes darauf committen.
- `balanced-home-feed`: das eigene Feature, Quelle für PRs an Upstream. Niemals Workflow-Dateien, diese `CLAUDE.md` oder andere Release-Infrastruktur dorthin bringen.
- `private-release`: hier zählen nur `.github/workflows/balanced_release.yml` und diese Datei; der restliche Code wird nicht gebaut. „Sync fork“ auf diesem Branch ist nicht nötig, weil der Workflow Upstream selbst holt (schadet aber nicht). Niemals in `main` oder `balanced-home-feed` mergen.
- `archive-fallback`: zweites eigenes Feature, basiert auf `main`. Lädt im Reader eine Archivkopie (archive.today, dann Wayback Machine), wenn die Seite eine Cookie-Wall, Paywall oder kaum Artikeltext liefert. Nur für den Reader aktiv (`allowArchiveFallback = true` in `ReaderPageViewModel`), nicht beim Sync. Getrennt von `balanced-home-feed` halten.
- `balanced-home-feed-apk`: alter Test-Branch (Staging-APK), nicht Teil dieses Setups.

## Workflow `Balanced Feed Release`

Datei: `.github/workflows/balanced_release.yml`. Läuft täglich um 03:37 UTC und per „Run workflow“ (Option `force` baut auch ohne Änderungen).

Ablauf:
1. Checkt `balanced-home-feed` aus und mergt `msasikanth/twine@main` und danach alle Branches aus `EXTRA_BRANCHES` (derzeit `archive-fallback`) hinein (nur im Runner, es wird nichts gepusht).
2. Tag `balanced-<upstream-sha7>-<feature-sha7>-<extra-sha7…>`; existiert ein Release mit diesem Tag schon, wird übersprungen.
3. Führt `:core:network:jvmTest` aus, baut `androidApp:assembleFossRelease -Ptwine.isFoss=true`, prüft die Signatur mit `apksigner`.
4. Veröffentlicht einen GitHub-Release (Latest) mit `twine-<version>-foss-arm64-v8a.apk`. Upstream baut seit den TTS-Splits eine APK pro ABI; der Workflow baut per `-Pandroid.injected.build.abi` nur die ABI aus `ANDROID_ABI` (derzeit `arm64-v8a`). Ziel-Commit ist der Kopf von `balanced-home-feed`; die Upstream-Commit-ID steht in den Release-Notes.

Version: `versionName = <letzter Upstream-Release-Tag>-balanced.<YYYYMMDDHHMM>` (Fallback `1.0.0`), `versionCode = yyMMddHH` (UTC). Das Desktop-Modul verlangt einen rein numerischen Teil vor dem ersten `-`, deshalb dieses Format beibehalten.

Weitere eigene Feature-Branches in `EXTRA_BRANCHES` (leerzeichengetrennt) eintragen.

Bei Merge-Konflikt schlägt der Lauf fehl. Lösung: Upstream-`main` von Hand in den betroffenen Branch mergen, Konflikte lösen, pushen, Workflow erneut starten.

Kollidiert eine eigene SQLDelight-Migration (`core/data/src/commonMain/sqldelight/migrations/<n>.sqm`, add/add-Konflikt) mit einer neuen Upstream-Migration, die eigene auf die nächste freie Nummer umbenennen. Die installierte private APK kann danach nicht sauber aktualisiert werden (ihre Datenbank hat die alte Nummer schon ausgeführt): App neu installieren. So geschehen im Dezember 2026, `websiteHost` ist seitdem Migration 79.

## Signierung

- Repository-Secrets: `TWINE_KEYSTORE_BASE64` (PKCS12-Keystore, base64) und `TWINE_KEYSTORE_PASSWORD` (Store- und Key-Passwort identisch). Key-Alias: `reader_alias`.
- Der Workflow schreibt den Keystore nach `release/reader.jks`, wo die bestehende `signingConfigs.release` in `androidApp/build.gradle.kts` ihn erwartet. Am Gradle-Code muss nichts geändert werden.
- Ohne die Secrets bricht der Lauf ab. Den Schlüssel niemals ersetzen, sonst lassen sich Updates nicht über die installierte App installieren. Werte niemals ins Repo committen oder ausgeben.
- Die APK hat dieselbe Paket-ID wie die offizielle App (`dev.sasikanth.rss.reader`), aber eine andere Signatur: Play-Store- oder IzzyOnDroid-Version muss vorher deinstalliert werden.

## Hinweise für Claude-Sitzungen

- Die Upstream-Release-Workflows (`android_foss_github_release.yml` usw.) wurden von diesem Branch entfernt; sie brauchen die verschlüsselten Schlüssel des Originalautors und funktionieren im Fork nicht.
- Releases, die der Workflow mit `GITHUB_TOKEN` erstellt, lösen keine anderen Workflows aus.
- In Claude-Cloud-Sitzungen sind GitHub-Einstellungen (z. B. Standardbranch), Secrets und der Download von Actions-Artefakten über den Proxy gesperrt; diese Schritte muss der Nutzer im Browser erledigen. Workflow-Läufe, Job-Logs und Releases lassen sich mit `gh api` lesen; Pushes auf `private-release` funktionieren.

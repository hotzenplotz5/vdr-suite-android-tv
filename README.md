# VDR-Suite Android TV

Eigenständiger nativer **Android TV / Google TV**-Client für **VDR-Suite** auf Basis der öffentlichen **Public API v1** (orientiert an [`hotzenplotz5/vdr-suite-samsung`](https://github.com/hotzenplotz5/vdr-suite-samsung) und [`hotzenplotz5/vdr-suite-vidaa`](https://github.com/hotzenplotz5/vdr-suite-vidaa)).

## Funktionsumfang (v1.0.0)

- **Android-TV-Oberfläche (Jetpack Compose for TV):** Einklappbare linke Navigationsleiste (`Home | Live-TV | EPG | Aufnahmen | Timer | Einstellungen`), OLED-dunkles 10-Foot-Design, animierte Startsequenz und vollständige D-Pad-Bedienung.
- **Discovery, Device-Pairing & Hardware-Vault:** Konfigurierbare Server-Basisadresse (inkl. Reverse-Proxy-Prefix), anonyme Discovery (`GET /api/v1`, `/api/v1/capabilities`), vollständiger Device-Pairing-Workflow mit Vault-Preflight und einmaliger Credential-Ausgabe, verschlüsselte Speicherung über Android Keystore + Google Tink (`AES256-GCM`) + DataStore (`allowBackup="false"`).
- **Home-Screen:** Dynamische Detail-Kopfzeile mit aktuellem EPG bzw. Aufnahmedetails & Artwork, kombinierte *Zuletzt genutzt*-Reihe (zuletzt gesehene Sender + Weiterschauen), Live-TV- und Aufnahmen-Rails.
- **Live-TV & EPG-Raster:** Senderliste mit Senderlogos, Kanalgruppen-Wechsel, Now/Next- & 12-Stunden-EPG-Vorschau, Multi-Channel-EPG-Raster sowie direkter Anlage von Timern und Suchtimern aus dem EPG.
- **Aufnahmen-Mediathek:** VDR-Ordnernavigation (`view=folders`), Sortierung (`Neueste`, `Älteste`, `A–Z`), Poster-/Fanart-Vorschau, Fortsetzen (*Continue Watching*) sowie Umbenennen, Verschieben und Löschen über das Kontextmenü (Langdruck OK / Menü-Taste).
- **Timer & Suchtimer:** Übersicht, Aktivieren/Deaktivieren, Bearbeiten, Neuanlage und Löschen nativer VDR-Timer sowie Suchtimer (`If-Match` / ETag + `Idempotency-Key`).
- **Media3-Wiedergabe (ExoPlayer):** Live-TV-Wiedergabe (`live-progressive-fmp4`) mit CH+/CH--Zapping, Gruppenwechsel, Mini-EPG-OSD, Schnell-Senderliste (`Menü`-Taste) und Qualitäts-Badges; Aufnahme-Wiedergabe (`hls-ts` / `hls-fmp4` / progressive) mit progressivem Spulen, VDR-Schnittmarken-Sprüngen, Trickplay-Vorschau, WebVTT-Untertiteln und automatischer Fortschritts-Speicherung.

## Architektur & Sicherheitsgrenzen

- **Multi-Module-Aufbau:** `app`, `core:domain`, `core:security`, `core:network`, `core:player`, `core:ui`, `feature:home`, `feature:live`, `feature:recordings`, `feature:timers`, `feature:settings`.
- **Ausschließlich Public API v1:** Keine Browser-privaten `/api/v1/browser/*`-Routen, kein Legacy `/api/...`, kein SVDRP, keine direkten VDR-Dateipfade. Ein CI-Guard (`./gradlew verifyContractGuards`) prüft diese Invarianten automatisch.
- **Strenge Auth-Trennung:**
  - Control-Plane nutzt ausschließlich `Authorization: VDR-Suite-Device <credentialId>.<credentialSecret>` (kein `Bearer`).
  - Media-Streaming nutzt ausschließlich das flüchtige, nur im RAM gehaltene Session-Cookie (`vdr_suite_media`), niemals Control-Plane-Credentials.
  - Pairing-Tokens leben nur im RAM; Credentials werden weder geloggt noch ins Android-Backup (`allowBackup="false"`) aufgenommen.
- **Keine automatischen Rechte:** Pairing erteilt null Backend-Grants. Freigaben (`channels.view`, `epg.view`, `recordings.view`, `media.live.play`, `media.recording.play`, `timers.view`, …) erfolgen getrennt im VDR-Suite-Admin.
- **TLS & Flavor-Isolation:** Zertifikatsprüfung wird niemals deaktiviert. System-CAs und nutzerinstallierte Homelab-Root-CAs werden unterstützt (`network_security_config.xml`).
  - `prod` (`de.vdrsuite.tv`): strikt **HTTPS**.
  - `dev` (`de.vdrsuite.tv.dev`): erlaubt zusätzlich lokales LAN-HTTP (RFC1918, Loopback, `.local`/`.lan`/`.home.arpa`/`.fritz.box`).

## Voraussetzungen

- **JDK 21**
- **Android SDK (API 35)** (`ANDROID_HOME` gesetzt oder `sdk.dir` in lokaler `local.properties`)
- Laufende **VDR-Suite**-Instanz mit aktivierter **Public API v1**

## Build, Tests & Installation

```bash
# Contract-Guard + JVM-Unit- & MockWebServer-Contract-Tests (ohne Live-Server / TV)
./gradlew verifyContractGuards test testDevDebugUnitTest testProdDebugUnitTest

# Android Lint prüfen
./gradlew lintDevDebug

# Dev-APK für lokales LAN-Testing (eigenes Package: de.vdrsuite.tv.dev)
./gradlew assembleDevDebug

# Prod-APK (strikt HTTPS, R8-optimiert)
./gradlew assembleProdRelease

# Datenbewahrendes Update auf angeschlossenem Android TV (Keystore-Vault bleibt erhalten)
adb install -r app/build/outputs/apk/dev/debug/vdr-suite-android-tv-1.0.0-dev-debug.apk
```

### Optionales Release-Signing

Für signierte Release-APKs kann entweder eine (per `.gitignore` ausgeschlossene) `keystore.properties` im Projektverzeichnis angelegt werden:

```properties
storeFile=path/to/release.keystore
storePassword=...
keyAlias=...
keyPassword=...
```

oder die entsprechenden Umgebungsvariablen gesetzt werden:
`VDR_SUITE_KEYSTORE_PATH`, `VDR_SUITE_KEYSTORE_PASSWORD`, `VDR_SUITE_KEY_ALIAS`, `VDR_SUITE_KEY_PASSWORD`.

Ohne Keystore-Konfiguration baut `./gradlew assembleProdRelease` eine unsignierte Release-APK.

## Dokumentation & Hardware-Abnahme

- Hardware-Abnahmematrix: [docs/hardware-acceptance.md](docs/hardware-acceptance.md)
- Lokaler Public-API-v1-Referenz-Snapshot: `vdr-suite-api-docs/` (`README.md`, `device-pairing.md`, `openapi.json`)

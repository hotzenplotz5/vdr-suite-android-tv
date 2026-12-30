# Android-TV-Entwicklungsroadmap

Stand: 30.12.2026 · Basis: `82b8a804` (Werner und Fork main).
Diese Roadmap ergänzt die vorhandenen A0–A6 in [Hardware-Abnahme](docs/hardware-acceptance.md); sie ersetzt keine seiner Nachweise.

| Phase | Aufgabe | Status |
| --- | --- | --- |
| ATV.0 | Statische Bestandsaufnahme und Abgleich Public API v1 (Server 9229bd29, 128 Pfade) | DONE (Source) |
| ATV.1 | Timer-/Suchtimer-Ergebnisse, keine blinden Mutations-Fallbacks, Recording Validate/ETag/Execute | SOURCE IMPLEMENTED – CI/HW OPEN |
| ATV.2 | Device-SSE und Operation-Events mit initialem Readback / Reconnect | OPEN |
| ATV.3 | Playback-Lifecycle, Session-/Tunerfreigabe bei Back/Standby/Netzfehler | OPEN |
| ATV.4 | Reale Recording-Abnahme: Resume, Seeking, Untertitel, Schnittmarken, Trickplay | OPEN |
| ATV.5 | Performance, Artwork, EPG, Cache, Fokus-Erhalt | OPEN |
| ATV.6 | Gemeinsame EPG-/Recording-Suche über Public v1 | OPEN |
| ATV.7 | Genres, Filme, Serien, Filmsammlungen | OPEN |
| ATV.8 | Clientübergreifende kanonische Historie / Continue Watching | OPEN |
| ATV.9 | IPTV über vorhandene Suite-Serververträge | OPEN |
| ATV.10 | Videothek / importierte Medien (Public-API-Abgleich zuerst) | OPEN |
| ATV.11 | Musikbibliothek (Public-API-/Capability-Abgleich zuerst) | OPEN |
| ATV.12 | Bildergalerie (Public-API-Abgleich zuerst) | OPEN |
| ATV.13 | Android-TV-spezifische Funktionen, z. B. Sprachsuche und Mediensteuerung | OPEN |
| ATV.14 | APK-Veröffentlichung / datenbewahrende Updates | OPEN |
| ATV.15 | Gesamtabnahme auf echter Hardware | OPEN |

## ATV.1 – Vertragskorrekturen

- EPG-Timer: ausschließlich EPG-Intent für den gewählten Event; nie auf einen zweiten mutierenden Auftrag nach Fehler oder unklarem Resultat ausweichen. Native manuelle Timeranlage bleibt unverändert verfügbar.
- HTTP 202: Admission von bestätigter Ausführung unterscheiden; native HTTP 200: `success` auswerten. Unbekannte Ergebnisse sind keine Erfolge.
- Recording-Aktionen: vorhandenes Validate, identischen Auftrag mit starkem ETag ausführen, serverbestätigten Readback beachten; keine blinden Wiederholungen.
- MockWebServer-Regressionen für Erfolgs- und Fehlerfälle. Hardware-Abnahme bleibt separat.

## Arbeitsweise

Bestehende native Kotlin-/Compose-/Media3-Architektur beibehalten, Public API v1 als einzige Server-Schnittstelle nutzen. Keine zusätzlichen Berechtigungen oder privaten Serverrouten. SSE vor Polling; kein zweiter Status-Owner. Keine Neuinstallation oder Server-Build ohne Bedarf. Source, CI und Hardware-Evidenz getrennt erfassen. Änderungen zunächst auf `work/atv-development`, zur Übernahme mit Werner abstimmen.

Verträge: [VDR-Suite Public API v1](https://github.com/hotzenplotz5/vdr-suite/tree/9229bd294ca77e200b9cd4b8817e3618998e5a9b/api).

ATV.1: nullable/unknown outcomes remain unconfirmed; one canonical operation read (no polling). Further updates via ATV.2. Focused MockWebServer tests added; hosted CI on the development branch is the first execution evidence.

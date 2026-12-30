# VDR-Suite Android TV — Hardware-Abnahmematrix

> **Regel (analog `vdr-suite-samsung`):** Grüne Unit-/Contract-Tests (`Source/CI PASS`) beweisen ausdrücklich **keinen** `Hardware PASS`. Jedes Gate wird erst nach verifiziertem Test auf realer Android-TV- / Google-TV-Hardware auf `PASS` gesetzt.

| Gate | Bereich | Prüfbedingungen auf realer Hardware | Status |
| --- | --- | --- | --- |
| **A0** | Build & Guard | `verifyContractGuards`, Unit-/Contract-Tests grün, APK installiert sauber unter `de.vdrsuite.tv.dev`. | `PASS (Homatics Box R 4K Plus)` |
| **A1** | TV-Shell & UI | App startet offline im Leanback-Launcher; Compose-Startsequenz läuft und lässt sich per Taste abbrechen; D-Pad-Fokus auf Navigation-Rail, Home-Rails und Detailansichten. | `PASS (Homatics Box R 4K Plus)` |
| **A2.1** | Discovery & TLS | Konfigurierbare Server-URL; `GET /api/v1` und `/api/v1/capabilities` melden `apiVersion: "v1"`. | `PASS (Homatics Box R 4K Plus)` |
| **A2.2** | Pairing & Vault | Vault-Preflight, Pairing-Code, Admin-Freigabe, einmaliges Credential im Android Keystore, Verifikation via `VDR-Suite-Device`. | `PASS (Homatics Box R 4K Plus)` |
| **A2.3** | Persistenz & Update | App-Neustart & `adb install -r` behalten gespeicherte Device-Identität ohne Neu-Pairing + Auto-Verify beim Start. | `PASS (Homatics Box R 4K Plus)` |
| **A3** | Backends, Sender & EPG | `GET /api/v1/backends`, `channels` (`channelNumber`-Order + Keyset), `epg/now-next`, `epg/window`, EPG-Raster, lokaler Sender-Cache. | `PASS (Homatics Box R 4K Plus)` |
| **A4** | Aufnahmen & Ordner | `view=folders` (`fld1_`), Flat `rc1_`-Pagination, Aufnahme-Details, Artwork, Continue Watching, Aktionen (Umbenennen/Verschieben/Löschen). | `PASS (Homatics Box R 4K Plus)` |
| **A5** | Media3 Playback | Live-TV (`live-progressive-fmp4`, Zapping, Mini-EPG) **PASS**; Recording (HLS/fMP4/TS, Untertitel, Schnittmarken, Trickplay, Resume) in Abnahme. | `PARTIAL (Live PASS)` |
| **A6** | Timer & Suchtimer | Native Timer & Suchtimer (`If-Match` + `Idempotency-Key`, EPG-Timer-Intents) implementiert; abschließende Hardware-Abnahme offen. | `IMPLEMENTED (HW-Test offen)` |

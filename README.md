# MyUntis

Eine moderne, inoffizielle Android-App für **WebUntis**, entwickelt mit **Kotlin**, **Jetpack Compose** und **Material Design 3**.

[![Download APK](https://img.shields.io/badge/Download-APK-green?style=for-the-badge&logo=android)](https://github.com/azidiu/MyUntis/releases/download/latest/MyUntis.apk)

---

## Überblick & Features

### Stundenplan & Startseite
- **Personalisierte Startseite (Dashboard):** Begrüßung und Schnellzugriff auf alle Schulbereiche; in der Tablet-Ansicht zusätzlich direkte Übersichten für anstehende Aufgaben und Klassen-Termine.
- **Tag-, Wochen- und Monatsansicht:** Flüssige Navigation zwischen Tagen/Wochen, Pull-to-Refresh, lokaler Offline-Cache sowie Unterstützung für eigene Schul-Zeitraster.
- **Stunden-Details:** Detaillierte Informationen zu Vertretungen, Entfällen, Raumwechseln, Lehrpersonen, Hausaufgaben und Hinweisen pro Unterrichtsstunde.
- **Individuelle Fachfarben:** Frei wählbare Farben pro Fach, getrennt nach Account und Schuljahr.

### Nachrichten & Anhänge
- **Schulnachrichten:** Übersicht über Mitteilungen der Schule, Direktion und Lehrpersonen mit Volltextsuche und Filtern (*Alle*, *Ungelesen*, *Mit Anhang*).
- **Vollständige Detailansicht:** Lesbare Formatierung mit anklickbaren Links sowie Antworten-Historie.
- **Anhänge & PDF-Vorschau:** Direktes Öffnen und Herunterladen von WebUntis-Dateianhängen (inklusive verschlüsselter `storageAttachments` über signierte Storage-URLs) sowie In-App-Vorschau für PDFs und Bilder.

### Schule & Organisation
- **Noten & Schuljahre:** Notenübersicht nach Schuljahren, Fachdurchschnitte und Detailansicht einzelner Leistungsfeststellungen.
- **Fehlstunden-Auswertung:** Berechnung real versäumter Stunden anhand des tatsächlichen Stundenplans und Zeitrasters (ohne leere Einträge ohne Fachbezug).
- **Aufgaben:** Übersicht mit Statusfiltern (*Alle* als Standard), Such-/Sortierfunktionen, Pull-to-Refresh und lokalem Abhaken.
- **Prüfungen & Klassenbuch:** Kompakte Darstellung vergangener und bevorstehender Prüfungen sowie Klassenbuch-Einträge.
- **Schwarzes Brett:** Gemeinsamer Klassenbereich zum Teilen von Aufgaben, Prüfungen und Dateien inklusive Abstimmungen, Markierung abgelaufener Prüfungen und Dateivorschau.
- **Mensa & Schulinformationen:** Speiseplan mit Gerichte-Fotos inklusive Zoom-Ansicht sowie zweistufige Kachel- und Suchansicht für wichtige Schulinformationen und Links (verfügbar für unterstützte Schulen, u. a. BBZ „Chr. J. Tschuggmall“ Brixen).

### Benachrichtigungen, Updates & Komfort
- **Hintergrund-Benachrichtigungen:** Konfigurierbare Mitteilungen für Stundenplanänderungen/Vertretungen, Aufgaben (mit einstellbarer Erinnerungszeit), Noten, Prüfungen, Schwarzes Brett und Nachrichten – inklusive frei wählbarem Prüfintervall (Standard: 30 Minuten).
- **Automatische GitHub-Update-Prüfung:** Prüft beim App-Start automatisch über GitHub Releases und `version.json`, ob eine neuere App-Version oder ein neuer CI-Build vorliegt. Zeigt einmalig pro App-Start einen Hinweis-Dialog, markiert den Einstellungs-Tab bei verfügbaren Updates mit einem orange-roten Punkt und bietet oben in den Einstellungen eine direkte Schaltfläche zum Herunterladen der neuen Version.
- **Multi-Account & Adaptives UI:** Wechsel zwischen mehreren Konten (Schüler- und Elternkonten), Dark Mode, Pull-to-Refresh in allen Hauptansichten sowie responsives **Tablet-Layout** mit seitlicher `NavigationRail` und mehrspaltiger Darstellung.

---

## Technischer Stack

- **Sprache:** Kotlin
- **UI:** Jetpack Compose, Material Design 3 (Edge-to-Edge, adaptive Layouts für Smartphone & Tablet)
- **Architektur:** MVVM mit Repository-Pattern und `StateFlow`
- **Dependency Injection:** Hilt
- **Netzwerk & Bilder:** Retrofit 2, OkHttp 4, Gson, Coil
- **Persistenz & Hintergrundaufgaben:** Jetpack DataStore, WorkManager, Kotlin Coroutines & Flow

---

## Projekt lokal bauen & testen

### Voraussetzungen
- **JDK 21** (bzw. kompatibles JDK 17+)
- **Android SDK** (`compileSdk = 36`, `minSdk = 26`, `targetSdk = 36`)

### Build & Unit-Tests
```bash
# Debug-APK bauen
./gradlew assembleDebug

# Lokale Unit-Tests ausführen
./gradlew :app:testDebugUnitTest
```

Die gebaute Debug-APK liegt anschließend unter:
```text
app/build/outputs/apk/debug/app-debug.apk
```

---

## Automatischer Build & Updates über GitHub Actions

Bei jedem Push auf `main` oder `master` baut der Workflow [`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml) automatisch die aktuelle Debug-APK und veröffentlicht sie unter dem Release-Tag `latest`:

- `MyUntis.apk` – direkt installierbare Android-APK (konsistent signiert über `debug.keystore.base64` bzw. optionales Secret `DEBUG_KEYSTORE_BASE64`, sodass Updates direkt über *Aktualisieren* installiert werden können)
- `version.json` – Build-Metadaten (`versionName`, `versionCode`, `commit`, `builtAt`, `apkUrl`), die die App für den Update-Check verwendet

---

## Hinweise zu Datenschutz & API-Nutzung

- Zugangsdaten und Sitzungs-Cookies werden ausschließlich lokal auf dem Gerät über Android DataStore gespeichert und direkt an den jeweiligen WebUntis-Schulserver übertragen.
- Dieses Projekt steht in keiner offiziellen Verbindung zu Untis / WebUntis.
# MyUntis

Eine moderne, inoffizielle Android-App für **WebUntis**, entwickelt mit **Kotlin**, **Jetpack Compose** und **Material Design 3**.

[![Download APK](https://img.shields.io/badge/Download-APK-green?style=for-the-badge&logo=android)](https://github.com/azidiu/MyUntis/releases/download/latest/MyUntis.apk)

---

## Überblick & Features (v1.1.0)

### Startseite & Stundenplan
- **Modernes Dashboard:** Personalisierte Begrüßung mit Live-Stundenanzeige (*aktuell / nächste Stunde*), Ferien-Countdown, Schnellaktions-Chips (*Nachricht*, *Abwesenheit*, *Notiz*, *Klassendienst*), Live-Status-Badges sowie der gewohnten 10-Kacheln-Übersicht (inklusive Aufgaben-, Prüfungs- und Schwarzes-Brett-Vorschau im Tablet-Layout).
- **2FA-Anmeldung & Passwort vergessen:** Automatischer Formular-Login-Fallback mit 6-stelligem Authenticator-Code bei Konten mit aktiver Zwei-Faktor-Authentifizierung sowie direkter Passwort-Zurücksetzen-Dialog im Login.
- **Eigener & fremde Stundenpläne:** Wechsel zwischen *Mein Plan*, *Klasse*, *Lehrer* und *Raum*, Tag-, Wochen- und Monatsansicht, Ferienbanner im Stundenplan, detaillierte Stundeninfos (Vertretungen, Entfälle, Raumwechsel, Hausaufgaben) und eigene Fachfarben pro Account.

### Nachrichten-Center
- **Ordner & Suche:** Vollständige Unterstützung für *Eingang*, *Gesendet* und *Entwürfe* inklusive Volltextsuche und Filterung (*Alle*, *Ungelesen*, *Mit Anhang*).
- **Schreiben, Entwürfe & Antworten:** In-App-Nachrichten-Composer mit durchsuchbarer Empfängerauswahl, Mehrfach-Dateianhängen, Entwürfe speichern/weiterbearbeiten, direktes Antworten (*Re:*) sowie Zurückziehen und Löschen von Nachrichten.
- **Lesebestätigungen & Anhänge:** Automatisches Als-gelesen-Markieren, Senden von Lesebestätigungen, Statusübersicht bei gesendeten Nachrichten sowie direkte In-App-Vorschau und Download aller Anhangsformate (inklusive `storageAttachments`).

### Noten, Abwesenheiten & Organisation
- **Abwesenheits-Verwaltung:** Paginierte Fehlzeiten-Übersicht, Selbstmeldung zukünftiger Abwesenheiten (`showCreateAbsence`), Bearbeiten (`canEdit`) und Löschen unentschuldigter Zukunftseinträge, digitale Entschuldigung per Nachricht direkt an die Klassenlehrperson sowie Download/Vorschau von Entschuldigungs-PDFs.
- **Noten & Analyse:** Schuljahreswechsel, Fachdurchschnitte, Einzelnoten und alphabetische oder nach Notenwert sortierbare Fach-Übersicht.
- **Aufgaben & eigene Notizen:** Hausaufgaben-Übersicht mit Abhaken sowie eigener, lokal und pro Account getrennter Notizen-Tab mit Datum, Uhrzeit und pünktlicher Erinnerung.
- **Klassenbuch & Klassendienste:** Klassenbucheinträge und eigener *Klassendienste*-Tab mit Hervorhebung der eigenen Dienste.
- **Prüfungen, Schwarzes Brett, Mensa & Schulinformationen:** Prüfungskalender, Klassen-Board mit Abstimmungen und Dateiuploads, Mensaplan mit Gerichte-Fotos und automatischem Sprung zum heutigen Tag sowie Schulinformationen.

### Konto, Sicherheit & Updates
- **WebUntis-Konto & Sicherheit:** In den Einstellungen integrierte Verwaltung für E-Mail-Adresse, WebUntis-Sprache, Weiterleitungen, direkte Passwortänderung (inkl. Synchronisierung der gespeicherten Zugangsdaten) sowie Einrichten oder Deaktivieren der 2FA-Authenticator-App.
- **Benachrichtigungen & GitHub-Updates:** Konfigurierbare Hintergrundbenachrichtigungen über WorkManager, einmaliger Update-Hinweis pro App-Start, orange-roter Update-Punkt am Einstellungs-Tab und direkter APK-Download in den Einstellungen.

---

## Technischer Stack

- **Sprache:** Kotlin
- **UI:** Jetpack Compose, Material Design 3 (Edge-to-Edge, adaptive Smartphone- & Tablet-Layouts mit `NavigationRail`)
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
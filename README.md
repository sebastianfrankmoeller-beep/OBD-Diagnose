# OBD-Diagnose

Werbefreie Android-App zur Fahrzeugdiagnose über ELM327-Adapter, komplett auf Deutsch.

**Neueste Version herunterladen:** [OBD-Diagnose.apk](https://github.com/sebastianfrankmoeller-beep/OBD-Diagnose/releases/latest/download/OBD-Diagnose.apk)

## Funktionen (Version 1)

- Verbindung über Bluetooth LE (z. B. Veepeak OBDCheck BLE+), Bluetooth Classic (gekoppelt) und WLAN
- Demo-Modus zum Ausprobieren ohne Fahrzeug
- Fehlercodes lesen (gespeichert, ausstehend, permanent) und löschen
- Deutsche Erklärung, mögliche Ursachen und Dringlichkeit zu jedem Code
- „Claude fragen“: öffnet Claude mit einer fertigen Frage zu Code und Fahrzeug
- Fehlerbericht teilen, Verlauf je Fahrzeug
- Readiness-Status (Abgas-Überwachungen) inkl. Motorkontrollleuchte
- Live-Daten mit Rundinstrumenten und Diagrammen, frei wählbar
- Fahrgestellnummer (FIN) automatisch auslesen und im Profil speichern
- Fahrzeugprofile (Vorlage Renault Trafic 2016)
- Fahrt an Claude senden: zeichnet die Live-Werte alle 2 s auf und lädt sie als Blöcke in ein privates GitHub-Repository (Auswertung mit `tools/fahrt_auswerten.py`)

## Aufbau

```
transport/   Verbindungen (BLE, Bluetooth Classic, WLAN, Demo)
elm/         ELM327-Befehle und Antwort-Parser (inkl. ISO-TP-Mehrfachrahmen)
obd/         OBD-II-Funktionen (SAE J1979), PID-Definitionen
dtc/         Deutsche Fehlercode-Datenbank (assets/dtc_de.txt + generierte Familien)
vehicle/     Fahrzeugprofile, FIN-Auswertung
modules/     Schnittstellen für Marken-Module (BYD, VW ID, Hyundai/Kia, Renault E-Tech)
             und Codier-Module (Renault Trafic / DDT4All, mit Backup/Restore)
session/     Verbindungs- und Datenverwaltung
ui/          Jetpack-Compose-Oberfläche
```

## Build

Gebaut wird ausschließlich über GitHub Actions (`.github/workflows/build.yml`). Jeder Push auf `main`
erzeugt ein Release mit der APK. Signiert wird mit dem fest eingecheckten `app/debug.keystore`,
damit Updates ohne Deinstallation drüberinstalliert werden können.

## Eingebauter Trafic-Datensatz

Die Messwerte unter `app/src/main/assets/builtin/` stammen aus [OBDb](https://github.com/OBDb) (Renault-Trafic und Renault),
Lizenz [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). Sie wurden ins Deutsche übersetzt und mit
`tools/obdb_convert.py` umgewandelt. Diese abgeleiteten Daten stehen ebenfalls unter CC BY-SA 4.0.

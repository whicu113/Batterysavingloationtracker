# Batterysavingloationtracker

Batteriesparende Android-App, die den Snapchat-Standort (Snap Map) in einem frei wählbaren Intervall aktualisiert – ohne dauerhaft laufenden Vordergrunddienst und ohne dauerhaft eingeschaltetes GPS.

## Wie es funktioniert (Recherche-Ergebnis)

- Snapchat aktualisiert den Standort auf Snap Map **nur, solange die App geöffnet bzw. benutzt wird** (Berechtigung „Beim Verwenden der App“). Im Hintergrund oder bei geschlossener App gibt es keine neue Standortmeldung; Freunde sehen den letzten Stand (er verfällt nach einiger Zeit, laut Snapchat nach 24 Stunden bei „Only while using“).
- Snap Map ist laut Snapchat-Support am zuverlässigsten erreichbar, wenn man die Karte öffnet (aktuell über die Registerkarte **Map/Karte** unten links; ältere Versionen: vom Kamera-Bildschirm zweimal nach rechts wischen).
- Deshalb ist die Abfolge der App:

1. Alarm zur geplanten Zeit (ein einmaliger `AlarmManager`-Alarm, kein dauerhafter Dienst). Damit der Zeitplan nicht verloren geht, plant die App sich selbst neu: beim Öffnen der App, beim Verbinden der Bedienungshilfe, bei jedem Entsperren sowie nach Neustart/App-Update. Zusätzlich läuft ein unabhängiger, stündlicher Weckruf-Alarm (Watchdog), der den nächsten Termin neu setzt oder ein überfälliges Update sofort startet. Der Watchdog verkürzt das gewählte Intervall nicht; er sorgt nur dafür, dass der nächste geplante Termin wirklich stattfindet (Standard: 1 Stunde).
2. Ist das Handy gesperrt oder der Bildschirm aus, wartet die App (kleine, lautlose Benachrichtigung) und startet erst nach dem Entsperren. Zusätzlich prüft ein sparsamer Alarm alle 15 Minuten, falls die Bedienungshilfe nicht aktiv ist.
3. Kurze Vorwarnung als Heads-up-Benachrichtigung mit Aktion **„5 Min. später“** (8 Sekunden Countdown). Tippt man darauf, wird das Update um 5 Minuten verschoben.
4. Standort wird nur kurz eingeschaltet (nur falls er vorher aus war) – über `WRITE_SECURE_SETTINGS`, wie bei FMD.
5. Snapchat wird geöffnet und die Karte aufgerufen (Bedienungshilfe: Karte-Registerkarte antippen; ist kein Tab-Balken sichtbar, z. B. weil ein Chat offen ist, wird zuerst „Zurück“ gedrückt; Fallbacks: Registerkarte unten links, 2× nach rechts wischen). Danach bleibt Snap Map ca. 15 Sekunden offen, damit Snapchat einen frischen GPS-/Netz-Fix holt und sendet.
6. Snapchat wird geschlossen (Home + Hintergrundprozess beenden) und der Standort wieder ausgeschaltet. War der Standort vorher schon an, bleibt er an. Schlägt das Ausschalten fehl, erscheint eine Benachrichtigung mit Aktion **„Standort ausschalten“**.
7. Nächstes Update wird geplant (Intervall: 30 Min. bis 24 Std., Standard 1 Std.).

## Akku

- Keine dauerhafte Ortung, kein Hintergrund-GPS, kein Netzwerkzugriff der App.
- Kein Vordergrunddienst, keine Wake-Locks. Zwischen den Terminen schläft der Prozess; geweckt wird er durch einen Alarm pro Intervall und einen zusätzlichen ungenauen Sicherheitsalarm pro Stunde (Watchdog).
- Die Bedienungshilfe ist dauerhaft gebunden (notwendig, um Snapchat aus dem Hintergrund zu öffnen und die Karte anzutippen), verarbeitet aber keine UI-Ereignisse.
- Standort ist nur während des kurzen Update-Fensters an.

## Einrichtung

1. Projekt in Android Studio öffnen und aufs Handy installieren (oder `./gradlew :app:assembleDebug`, APK unter `app/build/outputs/apk/debug/`).
2. **Standort-Recht per ADB** einmalig erteilen (USB-Debugging oder Wireless Debugging):
   ```
   adb shell pm grant com.example.batterysavingloationtracker android.permission.WRITE_SECURE_SETTINGS
   ```
3. In der App auf **Bedienungshilfe → Aktivieren** tippen und „Snapchat Standort-Update“ einschalten. Falls der Schalter ausgegraut ist (APK manuell installiert, Android 13+): App-Info → ⋮ → „Eingeschränkte Einstellungen zulassen“.
4. Benachrichtigungen erlauben (wird beim Einschalten der Automatik abgefragt).
5. Snapchat: Standortberechtigung auf **„Beim Verwenden der App“** setzen, Snap Map einmal öffnen, Ghost Mode nach Wunsch (aus, wenn Freunde den Standort sehen sollen).
6. Empfohlen: Akku-Optimierung für die App ausschalten. Optional: „Exakte Alarme“ erlauben (ohne diese Option können Updates im Doze-Modus einige Minuten später starten).
7. Automatik einschalten, Intervall wählen – fertig. Mit **„Jetzt aktualisieren“** lässt sich der Ablauf sofort testen; das Protokoll in der App hilft beim Debuggen.

## APK für Freunde weitergeben

1. Release-APK bauen (R8 optimiert die ganze App, ca. 1,2 MB) und signieren. Signiert wird mit dem lokalen Debug-Schlüssel (`~/.android/debug.keystore`, Alias `androiddebugkey`, Passwort `android`). Das genügt für privates Weitergeben, ist aber nicht für den Play Store gedacht:
   ```
   ./gradlew :app:assembleRelease
   $ANDROID_HOME/build-tools/36.0.0/apksigner sign --ks ~/.android/debug.keystore \
     --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android \
     --out app/build/outputs/apk/release/BatterySavingLocationTracker-1.0.apk \
     app/build/outputs/apk/release/app-release-unsigned.apk
   ```
2. Die fertige Datei ist `app/build/outputs/apk/release/BatterySavingLocationTracker-1.0.apk` (Kopie fürs Teilen: `dist/BatterySavingLocationTracker-1.0.apk`). Nicht die `app-release-unsigned.apk` weitergeben, sie lässt sich nicht installieren.
3. Wichtig für die R8-Konfiguration: Im `release`-Block kein `packageScope` setzen. Mit dem experimentellen Teil-Scope von AGP 9.5 stürzt der Release-Build beim Start ab (`IllegalAccessError` in `kotlin.collections`).
4. Auf dem Zielgerät: APK installieren und „Unbekannte Apps installieren“ erlauben. Außerdem gilt für jeden Nutzer die Einrichtung oben (Punkt 2–6): Standort-Recht einmalig per ADB, „Eingeschränkte Einstellungen zulassen“ für die Bedienungshilfe (Android 13+), Benachrichtigungen und Snapchat-Standort.
5. Updates für dasselbe Gerät müssen mit demselben Schlüssel signiert sein, sonst bleiben die App-Daten nicht erhalten. Der Debug-Schlüssel liegt nur auf diesem Rechner.

## Debuggen

Das Protokoll in der App zeigt jeden Schritt mit Uhrzeit (Vorwarnung, Standort an/aus, gefundene Fenster, Karte geöffnet, sichtbare Texte falls die Karte nicht erkannt wurde). Bei Problemen zuerst dort nachsehen; die „sichtbaren Texte“ zeigen, welche Beschriftungen Snapchat gerade verwendet.

## Bekannte Grenzen

- Snapchat-UI und -Beschriftungen können sich mit Updates ändern; die Kartenerkennung nutzt deutsche und englische Begriffe und Koordinaten-Fallbacks. Deshalb das Protokoll.
- Das automatische Ausschalten des Standorts ist „best effort“ (System kann es verzögern); die App prüft es und erinnert per Benachrichtigung.
- Hersteller-Oberflächen (Samsung, Xiaomi, …) können Hintergrundstarts stärker einschränken; Akku-Optimierung ausschalten und ggf. „Autostart“ erlauben.
- Die Automatisierung von Snapchat erfolgt auf eigenem Gerät und in eigener Verantwortung; sie kann gegen Snapchats Nutzungsbedingungen verstoßen.
- Nach „Stoppen erzwingen“ in der App-Info löscht Android alle Alarme; die App kann dann nicht von selbst starten. Beim nächsten Öffnen plant sie den Zeitplan automatisch neu.

## Getestet auf echtem Gerät

- Nothing Phone (A142), Android 17, Snapchat 14.37.0.56, Gerät auf Deutsch, per ADB installiert.
- Geprüft: Vorwarnung als Heads-up mit „5 Min. später“, Update mit Standort an/aus (auch bei vorher ausgeschaltetem Standort), Öffnen von Snapchat und Snap Map (Registerkarte „Karte“), 15 s Aufenthalt, Schließen von Snapchat, Standort wieder aus, Automatik ein/aus, Intervallwechsel, exakte Alarme, Abbrechen während der Vorwarnung, Verschieben um 5 Minuten (Alarm feuert nach 5 Minuten), Warten auf Entsperrung (während der Vorwarnung und beim Alarm) und Start direkt nach dem Entsperren.
- Hinweis: Auf Android 17 muss für per ADB installierte Apps „Eingeschränkte Einstellungen zulassen“ erlaubt sein, sonst entfernt das System die aktivierte Bedienungshilfe wieder. Nach „Stoppen erzwingen“ in der App-Info muss die Bedienungshilfe erneut aktiviert werden.
- Der Ablauf wurde nur auf diesem Gerät getestet. Andere Snapchat-Versionen oder Hersteller-Oberflächen können abweichen.
- Noch nicht auf dem Gerät getestet (nur gebaut): der stündliche Watchdog, das Selbsterneuern des Zeitplans nach einem erzwungenen Stopp und das überarbeitete Design.

## Technik

- Kotlin, Jetpack Compose (Material 3), minSdk 24, targetSdk 37.
- Keine zusätzlichen Bibliotheken außer Kotlin-Coroutinen.
- Komponenten: `UpdateEngine` (Ablauf, Selbsterneuern des Zeitplans), `UpdateScheduler` (Alarme inkl. stündlichem Watchdog), `LocationController` (Standort-Schalter), `Notifications`, `SnapAccessibilityService` (Snapchat-Automatisierung + Entsperr-Signale), `SetupChecker`, `TrackerRepository` (SharedPreferences + StateFlow), `MainActivity` (Compose-UI mit eigenem Grün-Farbschema, Intervall-Chips und Animationen), `WatchdogReceiver` (stündlicher Weckruf).

# TSI Trends (Android)

Einfache Android-App, die für eine Watchlist von Aktien den **True Strength Index (TSI, Blau 1991; 25/13, Signal 7)** berechnet und die Trends grafisch mit vollständigen Unternehmensnamen anzeigt.

## APK herunterladen
Jeder Push baut die APK über GitHub Actions. Download: Reiter **Releases → „TSI Trends – neueste APK“ → `TSI-Trends.apk`** (alternativ Actions → letzter Lauf → Artifact).
Auf dem Handy: Datei öffnen → „Installation aus unbekannten Quellen“ erlauben.

## Funktionen
- Liste sortiert nach TSI, Trendampel (4 Zustände), Mini-Verlauf, Tageskurs/Änderung
- Trendübersicht (Marktbreite) als Balken
- Detail: Kurs- und TSI-Chart (±25-Zonen, Signallinie), Zeitraum 3M/6M/1J/Max, Antippen/Wischen für Tageswerte
- Suche nach Name/Kürzel, Aktien per Langdruck entfernen
- Daten: inoffizielle Yahoo-Finance-Endpunkte (kein API-Key), Tagesschlusskurse, 2 Jahre

## Methodik
`TSI = 100 · EMA13(EMA25(ΔP)) / EMA13(EMA25(|ΔP|))`, Signal = EMA7(TSI). Die ersten 76 Werte werden als Einschwingphase verworfen.

Keine Anlageberatung.

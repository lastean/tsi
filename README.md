# TSI Trends (Android)

Android-App, die für eine Watchlist einen **Empfehlungs-Score (−100 … +100)** aus wissenschaftlich belegten Faktoren berechnet, ihn als Pfeil/Tacho darstellt und per **Backtest** prüft, ob er für die eigene Liste in der Vergangenheit funktioniert hätte.

## APK herunterladen
Releases → „TSI Trends – neueste APK“ → `TSI-Trends.apk` (wird bei jedem Push automatisch gebaut).

## Aufbau
| Reiter | Inhalt |
|---|---|
| Übersicht | Watchlist mit Score-Pfeil, Empfehlungsstufe, Kurs, 6-Monats-Verlauf, TSI-Zustand; Sortierung nach Score/TSI/Tag/Name |
| Top Potential (ab 1.6) | Nebenwerte (MDAX/SDAX bzw. S&P SmallCap 600) nach kurz- oder langfristigem Profil, Entdecken über aktuelle Berichte |
| Markt | DAX, S&P 500 (+ verwendete Indizes) mit 200-Tage-Linie, VIX, US-Zinsstruktur, Status des Marktfilters |
| Backtest | Informationskoeffizient (Rang-IC) mit t-Wert, Trefferquote, Top-minus-Flop-Drittel, Vergleich mit TSI allein |
| Stellschrauben | Faktor-Gewichte, Marktfilter (Dämpfung, VIX-Schwelle), TSI-Parameter, Horizont, Historie, Vergleichsindex, Datenquellen |

## Faktoren
| Faktor | Rohwert | Quelle | Standardgewicht |
|---|---|---|---|
| Momentum 12-1 | P(t−21)/P(t−252) − 1 | Jegadeesh & Titman 1993 | 1 |
| Nähe 52-Wochen-Hoch | P/Max₂₅₂ | George & Hwang 2004 | 1 |
| Trend 200-Tage-Linie | P/SMA₂₀₀ − 1 | Faber 2007 | 1 |
| Niedrige Volatilität | σ der log-Renditen (63 T., p. a.) | Ang et al. 2006; Frazzini & Pedersen 2014 | 0,5 |
| Relative Stärke 6 M | r₁₂₆(Aktie) − r₁₂₆(Index) | Momentum-Literatur | 1 |
| TSI | Blau 1991 (25/13) | – | 0,5 |
| Qualität | Bruttogewinn TTM / Bilanzsumme (Yahoo, ersatzweise SEC) | Novy-Marx 2013 | 1 |
| Bewertung | EPS/Kurs minus 1/Branchen-Richtwert-KGV (optional Ø-EPS bis 4 J.) | Basu 1977; Fama & French 1992 | 0,5 |

Abbildung je Faktor: `s = tanh(richtung · (roh − zentrum) / skala)`; Score = `100 · Σ wᵢ mᵢ sᵢ / Σ wᵢ`.
Marktfilter: Index unter SMA₂₀₀ oder VIX > Schwelle → Trendfaktoren × Dämpfung (Daniel & Moskowitz 2016; Barroso & Santa-Clara 2015).

## KI-Einschätzung (ab 1.5, vorher KI-News-Radar)
Claude bekommt Schlagzeilen **und** alle Kennzahlen der App (Kurs, Trend, Score mit Faktoren, Bewertung, Fundamentaldaten, Dividende, Termine, Marktumfeld, Backtest-Ergebnis) und gibt eine begründete Einschätzung für 3–6 Monate ab: **Neueinstieg** (kaufen / abwarten / nicht kaufen) und **im Depot** (aufstocken / halten / reduzieren / verkaufen), mit 3–6 belegten Begründungen, Gegenargumenten und einem Hinweis, worauf zu achten ist. Der Prompt verlangt Zurückhaltung bei gemischten Signalen. Ergebnis im Reiter Analyse und als Kurzzeile in der Übersicht; „Alle einschätzen“ mit Kostenschätzung und Rückfrage.

### Grundlagen (KI-News-Radar, ab 1.3)
Im Reiter **News** einer Aktie bewertet Claude (Anthropic) auf Knopfdruck bis zu 25 Schlagzeilen: Nachrichtenlage (−2 … +2), Risiko (niedrig/mittel/hoch), erkannte Ereignisse mit Verweis auf die Schlagzeile, Zusammenfassung und Sicherheit der Einschätzung.

- Eigener Anthropic-API-Schlüssel nötig (Stellschrauben → KI-News-Radar); er wird mit einem Schlüssel aus dem Android-Keystore AES-GCM-verschlüsselt gespeichert.
- Modell: Claude Opus 5.5 (Standard, mit serverseitigem Ersatzmodell bei Ablehnung) oder Claude Haiku 5.5; strukturierte Ausgabe per JSON-Schema.
- Gesendet werden nur Schlagzeilen, Quelle, Alter und Firmenname. Ergebnisse werden 7 Tage gespeichert.
- Fließt **nicht** in den Score ein, außer das Gewicht „Nachrichtenlage“ wird über 0 gestellt (dann nur Bewertungen < 24 h). Begründung: Schlagzeilen haben bei Großwerten kaum Vorhersagekraft (Tetlock et al. 2008; Lopez-Lira & Tang 2023), und ohne Nachrichtenarchiv ist kein Backtest möglich.
- CI: Live-Test und Emulator-Test prüfen den Abruf mit einem absichtlich ungültigen Schlüssel (HTTP 401, kostenlos). Mit dem Repository-Secret `ANTHROPIC_API_KEY` läuft zusätzlich eine echte Auswertung.

### API-Schlüssel per QR-Code (ab 1.4)
- **QR-Code scannen:** Scanner der Google Play-Dienste (die App braucht keine Kamera-Berechtigung). Erkannt wird ein Schlüssel der Form `sk-ant-…`; vor dem Speichern wird nachgefragt.
- **Als QR-Code anzeigen:** für ein weiteres Gerät, nur nach Entsperren (Fingerabdruck/PIN), offline erzeugt (ZXing), Bildschirmfotos gesperrt, schließt nach 60 s.
- QR-Code am PC nur offline erzeugen, z. B. `qrencode -t ansiutf8 'sk-ant-…'`; keine Online-Generatoren.

## Top Potential (ab 1.6)
Ziel: Aktien abseits der großen Indexwerte finden, die man nicht ohnehin auf dem Schirm hat.

| Baustein | Umsetzung |
|---|---|
| Universum | eingebettet: MDAX + SDAX (120 Werte, Wikipedia-Stand 21.09.2026), S&P SmallCap 600 (595 Werte, abgerufen 28.11.2026; 8 nicht mehr gehandelte Titel entfernt). Yahoo-Kürzel per Suche zugeordnet und per Kursabruf geprüft. Keine DAX-/S&P-500-Werte. |
| Kurse | Yahoo „Spark“: 20 Symbole je Anfrage, 2 Jahre täglich (DE 7, US 30 Anfragen; lokal gemessen 1,5 s bzw. 3,4 s). Zwischenspeicher 12 h. |
| Kurzfristig (1–3 M) | 52-W-Hoch 1,0 · Rel. Stärke 1,0 · Trend 0,75 · TSI 0,5 · Momentum 0,5 · geringe Schwankung 0,25 |
| Langfristig (6–12 M) | Qualität 1,5 · Momentum 1,0 · Bewertung 1,0 · geringe Schwankung 0,75 · Trend 0,5 · Rel. Stärke 0,25 · 52-W-Hoch 0,25; Fundamentaldaten nur für die 30 besten nach Kursfaktoren |
| Vergleichsindex | eigener Index (^MDAXI, ^SDAXI, ^SP600) – gilt jetzt auch in der Watchlist für diese Werte (Einstellung „Automatisch“) |
| Ausgeblendet | Schwankung < 10 % p. a.: bei Nebenwerten fast immer ein laufendes Übernahmeangebot (11/2026: MarineMax, Safety Insurance, DoubleVerify, Organon, Payoneer, Delivery Hero …; 5-%-Quantil der übrigen 16–18 %) |
| Berichte | Google News (14 Tage), 7 deutsche bzw. 6 englische breite Suchen; Namensabgleich mit „längster Treffer gewinnt“, strenge Zuordnung für mehrdeutige Namen (Puma, Fuchs, Rational, Box, Q2 …), Analysehaus als Satzsubjekt wird ignoriert, Fülltexte („So viel Gewinn hätte …“, 13F-Meldungen) aussortiert. Richtung von Analystenstimmen grob per Schlüsselwort. Lokal 11/2026: DE 569 Schlagzeilen → 70 Werte, US 455 → 17 Werte. |
| Rückblick | an Stichtagen (alle 21 Handelstage) Rang-IC des Profils (nur Kursfaktoren) mit der Überrendite ggü. dem eigenen Index über 21 bzw. 63 Tage; t-Wert nach Newey-West. Lokal 11/2026: DE kurz IC +0,02 (t 0,3), lang −0,05 (t −0,9); US kurz −0,00, lang −0,01 → kein belastbarer Zusammenhang. |

Grenzen: Survivorship-Bias (heutige Indexmitglieder), nur ~1 Jahr Rückblick, keine Liquiditäts-/Spread-Daten, Namensabgleich kann irren.

## ISIN/WKN und Trade Republic (ab 1.7)
Detailansicht und aufgeklappte Top-Potential-Karten zeigen ISIN und WKN (onvista-Suche, Zuordnung über Kürzel + Namen,
ISIN-Prüfziffer geprüft, 180 Tage zwischengespeichert; antippen = kopieren). „Trade Republic ↗“ kopiert die ISIN und gibt die
Web-App-Adresse `app.traderepublic.com/instrument/<ISIN>` gezielt an die Trade-Republic-App; kennt die App die Adresse nicht,
wird sie normal gestartet (ISIN in der Suche einfügen), ohne App öffnet die Web-App im Browser. Trade Republic veröffentlicht
keine Deeplinks für einzelne Aktien – ob die App direkt die Aktie zeigt, ist ungeprüft.

## Datenquellen
| Daten | Primär | Ersatz | CI-Diagnose 27.11.2026 |
|---|---|---|---|
| Kurse, Suche | Yahoo Finance (App-Kennung) | weitere Yahoo-Abrufwege | ✅ |
| Fundamentaldaten | Yahoo-Zeitreihen (alle Märkte) | SEC EDGAR (nur US, Kontakt-E-Mail nötig) | ✅ Yahoo · SEC ohne E-Mail 403 |
| VIX | CBOE (VIX_History.csv) | FRED, Yahoo ^VIX | ✅ CBOE |
| Zinsstruktur | US-Finanzministerium (10J−2J) | FRED, Yahoo (10J−3M) | ✅ Treasury · FRED Zeitüberschreitung |

Stooq wurde entfernt (verlangt JavaScript-Browserprüfung).

Ab 1.2 zusätzlich: Branche (Yahoo-Suche ✅), Schlagzeilen (Google News RSS ✅, Yahoo ✅), Dividenden und Eckdaten (Yahoo ✅),
Termine (Yahoo calendarEvents: in der CI ❌ HTTP 401/429 → geschätztes Zeitfenster aus dem Quartalsrhythmus).

## Tests
`app/src/test/.../core/CoreTest.kt` prüft Indikatoren, Score, Parser und den Backtest an synthetischen Daten; `DiscoveryTest.kt` das Top-Potential-Universum, den Spark-Parser, die Zuordnung von Schlagzeilen, den Rückblick (synthetischer Drift) und Newey-West. Der Live-Test (`live/LiveSmokeTest.kt`) läuft nur in der CI (`LIVE_TESTS=1`) und protokolliert Abrufe gegen die echten Quellen.

## Grenzen
Survivorship-Bias der eigenen Liste, kleine Stichproben, keine Kosten/Steuern/Dividenden, Fundamentaldaten nicht im Backtest. Keine Anlageberatung.

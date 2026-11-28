"""Smoke-Test im Android-Emulator: App starten, durch alle Bereiche tippen, Abstürze protokollieren."""
import base64
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "de.tsi.app"
APK = sys.argv[1] if len(sys.argv) > 1 else "app/build/outputs/apk/release/app-release.apk"


def adb(*args, timeout=120):
    try:
        r = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout)
        return (r.stdout or "") + (r.stderr or "")
    except Exception as e:  # noqa: BLE001
        return f"[adb-Fehler: {e}]"


def alive():
    return adb("shell", "pidof", PKG).strip().isdigit() or bool(re.match(r"^\d+", adb("shell", "pidof", PKG).strip()))


def dump():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    x = adb("shell", "cat", "/sdcard/ui.xml")
    i = x.find("<?xml")
    if i < 0:
        return []
    try:
        root = ET.fromstring(x[i:])
    except Exception as e:  # noqa: BLE001
        print("   XML-Fehler:", e)
        return []
    out = []
    for n in root.iter("node"):
        t = (n.get("text") or n.get("content-desc") or "").strip()
        b = n.get("bounds")
        if t and b:
            out.append((t, b))
    return out


def show(label, limit=45):
    nodes = dump()
    print(f"\n----- {label}: {len(nodes)} Textelemente · App aktiv: {alive()}")
    for t, _ in nodes[:limit]:
        print("     ", t.replace("\n", " ")[:100])
    return nodes


def tap(nodes, pattern):
    for t, b in nodes:
        if re.search(pattern, t):
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", b))
            adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
            print(f"   -> tippe auf „{t[:50]}“")
            return True
    print(f"   !! nicht gefunden: {pattern}")
    return False


def screen():
    m = re.search(r"(\d+)x(\d+)", adb("shell", "wm", "size"))
    return (int(m.group(1)), int(m.group(2))) if m else (320, 640)


def swipe_up():
    w, h = screen()
    adb("shell", "input", "swipe", str(w // 2), str(int(h * 0.75)), str(w // 2), str(int(h * 0.30)), "300")
    time.sleep(1.2)


def ime_shown():
    return "mInputShown=true" in adb("shell", "dumpsys", "input_method")


def hide_ime():
    """Tastatur schließen, ohne versehentlich eine Seite zurückzugehen."""
    if ime_shown():
        adb("shell", "input", "keyevent", "4"); time.sleep(1)


def scroll_find(pattern, swipes=10):
    """Wischt nach oben, bis ein Element mit passendem Text sichtbar ist."""
    for _ in range(swipes):
        nodes = dump()
        if any(re.search(pattern, t) for t, _ in nodes):
            return nodes
        swipe_up()
    return dump()


SUMMARY = []
SHOTS = []


def note(label, items):
    """Merkt Prüfpunkte für die Zusammenfassung am Ende des Protokolls."""
    line = f"{label}: {items}"
    print("   " + line)
    SUMMARY.append(line)


def shot(name):
    """Bildschirmfoto merken; am Ende verkleinert (JPEG) als Base64 ins Protokoll (Layout-Prüfung ohne Artefakte)."""
    try:
        data = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout
        SHOTS.append((name, data))
    except Exception as e:  # noqa: BLE001
        print("   Screenshot-Fehler:", e)


CONVERT = r"""
import sys
from io import BytesIO
from PIL import Image
im = Image.open(BytesIO(sys.stdin.buffer.read())).convert("RGB")
if im.width > 360:
    im = im.resize((360, int(im.height * 360 / im.width)))
buf = BytesIO(); im.save(buf, "JPEG", quality=55)
sys.stdout.buffer.write(buf.getvalue())
"""


def dump_shots():
    # Ubuntu 24 verbietet pip im System-Python ohne --break-system-packages; Umwandlung in eigenem Prozess (Benutzerpfad)
    r = subprocess.run([sys.executable, "-m", "pip", "install", "-q", "--user", "--break-system-packages", "pillow"],
                       capture_output=True, text=True, timeout=240)
    if r.returncode != 0:
        print("pip:", (r.stderr or "")[-300:])
    for name, data in SHOTS:
        out, kind = data, "png"
        try:
            c = subprocess.run([sys.executable, "-c", CONVERT], input=data, capture_output=True, timeout=60)
            if c.returncode == 0 and c.stdout:
                out, kind = c.stdout, "jpg"
            else:
                print("Umwandlung fehlgeschlagen:", c.stderr.decode(errors="replace")[-200:])
        except Exception as e:  # noqa: BLE001
            print("Umwandlung fehlgeschlagen:", e)
        b64 = base64.b64encode(out).decode()
        print(f"=====SHOT {name} {kind} {len(out)} Bytes")
        for i in range(0, len(b64), 4000):
            print(f"SHOT|{name}|{i // 4000:03d}|{b64[i:i + 4000]}")


def crashes():
    print("\n===== ABSTURZ-PUFFER (logcat -b crash) =====")
    print(adb("logcat", "-d", "-b", "crash")[-8000:] or "(leer)")
    print("\n===== AndroidRuntime / TSI im Hauptlog =====")
    lines = [l for l in adb("logcat", "-d").splitlines() if re.search(r"AndroidRuntime|FATAL|TSI|de\.tsi\.app", l)]
    print("\n".join(lines[-120:]) or "(nichts)")


print("Installiere:", adb("install", "-r", APK, timeout=300).strip()[-200:])
adb("logcat", "-c")
print(adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"))
time.sleep(8)
n = show("Start nach 8 s")
time.sleep(35)
n = show("Übersicht nach 43 s", limit=70)

if alive():
    n = scroll_find(r"^SAP SE$")
    if tap(n, r"^SAP SE$"):
        time.sleep(4)
        n = show("Detail · Analyse")
        tap(n, r"^Eckdaten$"); time.sleep(6); n = show("Detail · Eckdaten", limit=60)
        tap(n, r"^News$"); time.sleep(12); n = show("Detail · News", limit=30)
        adb("shell", "input", "keyevent", "4"); time.sleep(3)
    n = show("Zurück in der Übersicht", limit=10)
    tap(n, r"^Markt$"); time.sleep(4); n = show("Markt", limit=40)
    tap(n, r"^Backtest$"); time.sleep(5); n = show("Backtest", limit=40)

    # Top Potential: Nebenwerte laden (Deutschland, dann USA), Filter umschalten, Karte aufklappen
    tap(n, r"^Top Potential$"); time.sleep(25)
    n = show("Top Potential · Deutschland · kurzfristig", limit=60)
    note("TP-STATUS", [t[:160] for t, _ in n if re.search(r"bewertet|Rückblick|Rang-IC|Berichte:|⚠|Lade Kurse|unter der|über der", t)][:8])
    note("TP-LISTE", [t[:60] for t, _ in n][:40])
    shot("tp_de_kurz")
    n = scroll_find(r"^1$", swipes=3)
    note("TP-ERSTE-KARTE", [t[:60] for t, _ in n][:30])
    shot("tp_de_liste")
    tap(n, r"^1$"); time.sleep(2)
    n = scroll_find(r"Zur Watchlist hinzufügen|Analyse öffnen", swipes=3)
    note("TP-KARTE", [t[:80] for t, _ in n if re.search(r"Faktoren|Watchlist|Berichte \(|Vergleichsindex", t)][:6])
    shot("tp_de_karte")
    for _ in range(6):  # zurück nach oben
        w, h = screen(); adb("shell", "input", "swipe", str(w // 2), str(int(h * 0.3)), str(w // 2), str(int(h * 0.8)), "250"); time.sleep(0.6)
    n = dump()
    tap(n, r"^Langfristig"); time.sleep(20)
    n = show("Top Potential · langfristig", limit=40)
    note("TP-LANG", [t[:100] for t, _ in n if re.search(r"Vorauswahl|Fundamentaldaten|KGV|nur Kursdaten|Rang-IC", t)][:8])
    tap(n, r"^Berichte( \(|$)"); time.sleep(3)
    n = show("Top Potential · nach Berichten", limit=40)
    note("TP-BERICHTE", [t[:70] for t, _ in n if re.search(r"Bericht|Analyst", t)][:8])
    tap(n, r"^Score$"); time.sleep(1)
    tap(dump(), r"^USA$"); time.sleep(40)
    n = show("Top Potential · USA", limit=40)
    note("TP-USA", [t[:160] for t, _ in n if re.search(r"bewertet|Rückblick|Rang-IC|Berichte:|⚠|Lade Kurse", t)][:6])
    shot("tp_usa")
    tap(n, r"^Kurzfristig"); time.sleep(1)
    tap(dump(), r"^Deutschland$"); time.sleep(2)
    n = dump()

    # KI-News-Radar mit absichtlich ungültigem Schlüssel: prüft SDK + R8 auf Android, Anthropic antwortet 401 (kostenlos)
    tap(n, r"^Stellschrauben$"); time.sleep(3)
    n = scroll_find(r"Anthropic-API-Schlüssel", swipes=25)
    if tap(n, r"Anthropic-API-Schlüssel"):
        time.sleep(1.5)
        if not ime_shown():  # Fokus nicht erhalten: noch einmal tippen
            tap(dump(), r"Anthropic-API-Schlüssel"); time.sleep(1.5)
        adb("shell", "input", "text", "sk-ant-ungueltig-smoketest")
        time.sleep(1)
        hide_ime()
        n = scroll_find(r"^Schlüssel speichern$", swipes=3)
        tap(n, r"^Schlüssel speichern$"); time.sleep(2)
        show("Stellschrauben · Schlüssel", limit=0)
        print("   Schlüssel-Status:", [t for t, _ in dump() if "Schlüssel gespeichert" in t or "Kein API" in t])
        # QR-Anzeige: Emulator hat keine Bildschirmsperre -> erwartet Hinweis statt QR-Code
        n = scroll_find(r"Als QR-Code für ein weiteres Gerät anzeigen", swipes=3)
        if tap(n, r"Als QR-Code für ein weiteres Gerät anzeigen"):
            time.sleep(3)
            qr = [t for t, _ in dump() if "Bildschirmsperre" in t or "Mit dem neuen Gerät" in t or "entsperren" in t]
            print("   QR-ANZEIGE:", qr or "(nichts)")
            if any("Bildschirmsperre" not in t for t in qr):  # nur ein offener Dialog wird mit „Zurück“ geschlossen
                adb("shell", "input", "keyevent", "4"); time.sleep(1)
        n = dump()
        if tap(n, r"Anleitung: QR-Code sicher auf dem iPhone"):
            time.sleep(1)
            print("   IPHONE-ANLEITUNG:", [t[:60] for t, _ in dump() if "Kurzbefehl" in t][:2] or "(nicht sichtbar)")
        n = dump()
        if tap(n, r"^QR-Code scannen$"):
            time.sleep(10)
            texts = [t for t, _ in dump()]
            print("   SCANNER:", texts[:10], "· App aktiv:", alive())
            print("   SCANNER-Meldung:", [t for t in texts if "Scanner" in t or "gültig" in t] or "(keine)")
            if not any(re.search(r"^Stellschrauben$", t) for t in texts):
                adb("shell", "input", "keyevent", "4"); time.sleep(2)  # Scanner-Ansicht schließen
    n = dump()
    tap(n, r"^Übersicht$"); time.sleep(2)
    n = show("Übersicht · KI-Karte", limit=14)
    print("   KI-KARTE:", [t for t, _ in n if "KI-Einschätzung" in t or "einschätzen" in t or "eingeschätzt" in t] or "(nicht sichtbar)")
    n = scroll_find(r"^SAP SE$")
    if tap(n, r"^SAP SE$"):
        time.sleep(4)
        n = scroll_find(r"^Mit KI einschätzen$", swipes=4)
        if tap(n, r"^Mit KI einschätzen$"):
            time.sleep(25)
            n = scroll_find(r"⚠|Neueinstieg", swipes=2)
            print("   KI-ERGEBNIS:", [t for t, _ in n if "401" in t or "⚠" in t or "Neueinstieg" in t] or "(keine Meldung gefunden)")
        adb("shell", "input", "keyevent", "4"); time.sleep(2)

    n = dump()
    tap(n, r"^Übersicht$"); time.sleep(2)
    tap(dump(), r"Aktie hinzufügen"); time.sleep(2)
    adb("shell", "input", "text", "BASF"); time.sleep(6)
    n = show("Suche „BASF“", limit=20)
    adb("shell", "input", "keyevent", "4"); time.sleep(1)

ok = alive()
crashes()
dump_shots()
print("\n===== ZUSAMMENFASSUNG =====")
print("Bildschirm:", adb("shell", "wm", "size").strip(), "·", adb("shell", "wm", "density").strip())
for line in SUMMARY:
    print(line)
print("===== ERGEBNIS: App am Ende aktiv:", ok, "=====")

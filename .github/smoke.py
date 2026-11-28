"""Smoke-Test im Android-Emulator: App starten, durch alle Bereiche tippen, Abstürze protokollieren."""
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
    if tap(n, r"^SAP SE$") or tap(n, r"Apple Inc\.") :
        time.sleep(4)
        n = show("Detail · Analyse")
        tap(n, r"^Eckdaten$"); time.sleep(6); n = show("Detail · Eckdaten", limit=60)
        tap(n, r"^News$"); time.sleep(12); n = show("Detail · News", limit=30)
        adb("shell", "input", "keyevent", "4"); time.sleep(3)
    n = show("Zurück in der Übersicht", limit=10)
    tap(n, r"^Markt$"); time.sleep(4); n = show("Markt", limit=40)
    tap(n, r"^Backtest$"); time.sleep(5); n = show("Backtest", limit=40)
    tap(n, r"^Stellschrauben$"); time.sleep(3); n = show("Stellschrauben", limit=30)
    tap(n, r"^Übersicht$"); time.sleep(2); n = show("Übersicht erneut", limit=5)
    tap(n, r"Aktie hinzufügen"); time.sleep(2)
    adb("shell", "input", "text", "BASF"); time.sleep(6)
    n = show("Suche „BASF“", limit=20)
    adb("shell", "input", "keyevent", "4"); time.sleep(1)

print("\n===== ERGEBNIS: App am Ende aktiv:", alive(), "=====")
crashes()
adb("exec-out", "screencap", "-p")

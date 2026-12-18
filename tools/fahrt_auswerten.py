#!/usr/bin/env python3
"""Wertet eine in OBD-Daten hochgeladene Fahrt aus (drives/<Fahrt>/*.jsonl).

Aufruf: fahrt_auswerten.py <Datenrepo-Ordner> [Fahrt-ID] [--minuten N]
Ohne Fahrt-ID wird die neueste Fahrt genommen. Mit --minuten nur die letzten N Minuten.
Zeigt je Messwert: letzter Wert, Min, Max, Mittel, Schwankung, Auffälligkeiten (starr, Sprünge, ungültig).
"""
import json, sys, statistics, time
from pathlib import Path

def lade(repo: Path, fahrt=None):
    drives = repo / "drives"
    ids = sorted(p.name for p in drives.iterdir() if p.is_dir() and not p.name.startswith("_"))
    if not ids:
        sys.exit("Keine Fahrten gefunden.")
    fid = fahrt or ids[-1]
    zeilen, meta, start = [], {}, {}
    for f in sorted((drives / fid).glob("*.jsonl")):
        for l in f.read_text(encoding="utf-8").splitlines():
            if not l.strip():
                continue
            o = json.loads(l)
            if "start" in o:
                start = o
            elif "meta" in o or "v" in o:
                meta.update(o.get("meta", {}))
                if "v" in o:
                    zeilen.append(o)
    return fid, start, meta, zeilen

def main():
    args = [a for a in sys.argv[1:]]
    minuten = None
    if "--minuten" in args:
        i = args.index("--minuten"); minuten = float(args[i + 1]); del args[i:i + 2]
    repo = Path(args[0]); fahrt = args[1] if len(args) > 1 else None
    fid, start, meta, z = lade(repo, fahrt)
    if not z:
        sys.exit("Fahrt enthält noch keine Messwerte.")
    if minuten:
        grenze = z[-1]["t"] - minuten * 60_000
        z = [r for r in z if r["t"] >= grenze]
    dauer = (z[-1]["t"] - z[0]["t"]) / 60_000
    luecken = [(b["t"] - a["t"]) / 1000 for a, b in zip(z, z[1:]) if b["t"] - a["t"] > 6000]
    print(f"Fahrt {fid}: {len(z)} Messpunkte über {dauer:.1f} min, Fahrzeug: {start.get('vehicle','?')}, FIN: {start.get('vin','?')}")
    if start.get("dtcs"):
        print("Fehlercodes beim Start:", ", ".join(start["dtcs"]))
    if luecken:
        print(f"Lücken >6 s: {len(luecken)}, größte {max(luecken):.0f} s")
    keys = sorted({k for r in z for k in r["v"]})
    print(f"\n{'Messwert':42} {'letzt':>9} {'min':>9} {'max':>9} {'mittel':>9}  Hinweis")
    for k in keys:
        werte = [r["v"][k] for r in z if k in r["v"]]
        m = meta.get(k, {})
        name = (m.get("name") or k.split("\x1f")[-1])[:41]
        einheit = m.get("unit", "")
        hinweis = []
        if len(werte) > 10 and len(set(werte)) == 1:
            hinweis.append("STARR (ändert sich nie)")
        if len(werte) > 10:
            sprung = max(abs(b - a) for a, b in zip(werte, werte[1:]))
            spanne = (max(werte) - min(werte)) or 1
            if spanne and sprung / spanne > 0.8 and len(set(werte)) > 2:
                hinweis.append("Sprünge")
        print(f"{name:42} {werte[-1]:9.2f} {min(werte):9.2f} {max(werte):9.2f} {statistics.fmean(werte):9.2f}  {einheit} {'; '.join(hinweis)}")

if __name__ == "__main__":
    main()

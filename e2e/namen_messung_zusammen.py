#!/usr/bin/env python3
"""The measured truth of names (homes Namen-Entwurf PR 0) from the namen-messung artifacts:
every e2e-out/namen-messung-api<N>-<locale>.json given, made comparable (raw contact ids, data
ids and contact ids are the run's own: replaced by the raw contact's index), and written as one
file: per shape what Android stores, once when every API level and locale stored the same, else
per measurement. `zeile` is the name row as it was made (vorname, weitere, nachname, zusatz:
GIVEN, MIDDLE, FAMILY, SUFFIX, "" for none) — the phone rows the name vectors read.

    python3 e2e/namen_messung_zusammen.py out.json namen-messung-api31-en-US.json …
"""
import json
import re
import sys


def wert(v):
    """A measured value: an NFD one keeps its own text (the JSON holds it decomposed)."""
    return v["text"] if isinstance(v, dict) and "text" in v else v


def vergleichbar(form):
    """The shape's states with the run's own ids replaced by raw contact indexes."""
    if "fehler" in form:
        return {"fehler": form["fehler"]}
    staende = []
    ids = {}
    for st in form["staende"]:
        for r in st["roh"]:
            ids.setdefault(r["raw_id"], r["index"])
    for st in form["staende"]:
        o = {"nach": st["nach"]}
        if "geschrieben" in st:
            o["geschrieben"] = {k: wert(v) for k, v in st["geschrieben"].items()}
        roh = []
        for r in st["roh"]:
            z = r.get("name_zeile")
            roh.append({
                "konto_typ": r.get("konto_typ"),
                "nur_lesen": r.get("nur_lesen"),
                "source_id": r.get("source_id"),
                "name": None if not z else {k: wert(v) for k, v in z.items() if k != "data_id"},
                "name_nfd": None if not z else sorted(k for k, v in z.items() if isinstance(v, dict) and v.get("nfd")),
            })
        o["roh"] = roh
        k = st.get("kontakt")
        if k:
            nrc = k.get("name_raw_contact_id")
            lookup = k.get("lookup")
            for rid, i in ids.items():
                lookup = re.sub(r"r%d-" % rid, "r{roh%d}-" % i, lookup or "")
            o["kontakt"] = {
                "anzeige": wert(k.get("display_name")),
                "anzeige_alternativ": wert(k.get("display_name_alt")),
                "anzeige_quelle": k.get("display_name_source"),
                "name_roh": ids.get(int(nrc)) if nrc not in (None, "") else None,
                "lautschrift": wert(k.get("phonetic_name")),
                "lookup": lookup,
            }
        if "alter_schluessel_findet" in st:
            alt = st["alter_schluessel_findet"]
            o["alter_schluessel_findet_ihn"] = alt is not None and k is not None and int(alt) == int(k["id"])
        karte = st.get("karte")
        if karte:
            o["karte"] = {"N": wert(karte.get("N")), "FN": wert(karte.get("FN")), "uid_ist_lookup": karte.get("UID") == (k or {}).get("lookup")}
        staende.append(o)
    return {"staende": staende}


def zeile(v, n=0):
    """The name row as made (or after write n): the first raw contact's GIVEN, MIDDLE, FAMILY, SUFFIX ("" none)."""
    st0 = (v.get("staende") or [{}])[n]
    z = ((st0.get("roh") or [{}])[0] or {}).get("name")
    if z is None:
        return None
    return {"vorname": z.get("vorname") or "", "weitere": z.get("weitere") or "", "nachname": z.get("nachname") or "", "zusatz": z.get("suffix") or ""}


def main():
    out, dateien = sys.argv[1], sys.argv[2:]
    messungen = [json.load(open(p, encoding="utf-8")) for p in dateien]
    messungen.sort(key=lambda m: (m["api"], m["locale"]))
    formen = {}
    for m in messungen:
        tag = "api%d-%s" % (m["api"], m["locale"])
        for f in m["formen"]:
            e = formen.setdefault(f["id"], {"was": f["was"], "eingabe": f.get("eingabe"), "je": {}})
            e["je"][tag] = vergleichbar(f)
    ergebnis = {}
    for fid, e in formen.items():
        varianten = list(e["je"].values())
        o = {"was": e["was"], "eingabe": e["eingabe"]}
        if all(json.dumps(v, sort_keys=True) == json.dumps(varianten[0], sort_keys=True) for v in varianten):
            o["ueberall_gleich"] = True
            o.update(varianten[0])
        else:
            o["ueberall_gleich"] = False
            o["je_messung"] = e["je"]
            o.update(varianten[0])
        zeilen = [zeile(v) for v in varianten]
        if zeilen[0] is not None:
            o["zeile"] = zeilen[0]
            o["zeile_ueberall_gleich"] = all(z == zeilen[0] for z in zeilen)
        # the row after each write too: a vector names one as "<form>@<n>"
        if len(o.get("staende", [])) > 1:
            nach = [[zeile(v, n) for v in varianten] for n in range(len(o["staende"]))]
            o["zeilen"] = [{"nach": o["staende"][n]["nach"], "zeile": z[0], "ueberall_gleich": all(x == z[0] for x in z)} for n, z in enumerate(nach)]
        ergebnis[fid] = o
    doc = {
        "_": "What Android's contacts provider stores for a name, measured (homes-android LiveE2ENamenMessung, live-e2e job namen-messung; "
             "homes Namen-Entwurf PR 0, owner 2026-11-30). Not edited by hand: e2e/namen_messung_zusammen.py from the job's artifacts. "
             "Per shape: what was put in (eingabe), the states after it and after each write (staende: each raw contact's StructuredName row, "
             "the contact's display names, whose name row it shows (name_roh: a raw contact's index), its lookup key with the run's ids as {rohN}, "
             "whether the key from before still finds it, the card „Kontakte übertragen“ exports), and zeile, the name row as made, "
             "which the name vectors (namen.json) read. ueberall_gleich: every API level and locale stored the same; else je_messung has each. "
             "The copy: mdopp/homes internal/kontaktantwort/testdata/android-split.json and homes-android app/src/test/resources/android-split.json.",
        "gemessen": [{"api": m["api"], "release": m["release"], "locale": m["locale"], "fingerprint": m["fingerprint"]} for m in messungen],
        "formen": ergebnis,
    }
    with open(out, "w", encoding="utf-8") as f:
        json.dump(doc, f, ensure_ascii=False, indent=1)
        f.write("\n")


if __name__ == "__main__":
    main()

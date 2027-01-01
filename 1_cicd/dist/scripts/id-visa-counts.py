# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/id-visa-counts.py ───
#!/usr/bin/env python3
"""#2515 the tourist visa counts of the two universal ID cards: from the Passport Index open dataset into `visas` of libs:vcard's
vcards.json. No count is typed by hand; id-visa-counts.yml runs this on a schedule.

    id-visa-counts.py <passport-index-tidy-iso2.csv> <as-of YYYY-MM-DD> <vcards.json>
    id-visa-counts.py --selftest
"""
import csv
import json
import re
import sys

KINDS = {"visa free": "visaFree", "visa on arrival": "onArrival", "e-visa": "eVisa", "eta": "eta"}
NOT_COUNTED = {"visa required", "no admission", "covid ban", "-1"}
MIN_DESTINATIONS = 150


def count(rows, passport, minimum=MIN_DESTINATIONS):
    out = dict.fromkeys(KINDS.values(), 0)
    seen = 0
    for row in rows:
        if row["Passport"] != passport or row["Destination"] == passport:
            continue
        need = row["Requirement"].strip().lower()
        seen += 1
        if need.isdigit():  # a number of days is a visa-free stay
            out["visaFree"] += 1
        elif need in KINDS:
            out[KINDS[need]] += 1
        elif need not in NOT_COUNTED:
            raise SystemExit("unknown requirement %r for %s -> %s: the dataset changed" % (need, passport, row["Destination"]))
    if seen < minimum:
        raise SystemExit("only %d destinations for %s (want %d): the dataset is not whole" % (seen, passport, minimum))
    return out


def write(rows, as_of, path, minimum=MIN_DESTINATIONS):
    if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", as_of):
        raise SystemExit("as-of is not a date: %r" % as_of)
    with open(path, encoding="utf-8") as f:
        doc = json.load(f)
    doc["visas"]["counts"] = {c["passport"]: count(rows, c["passport"], minimum) for c in doc["ids"]}
    doc["visas"]["asOf"] = as_of
    with open(path, "w", encoding="utf-8") as f:
        f.write(json.dumps(doc, indent=1, ensure_ascii=False) + "\n")
    return doc["visas"]["counts"]


def selftest():
    rows = [{"Passport": "ES", "Destination": d, "Requirement": r} for d, r in
            (("AA", "90"), ("BB", "visa free"), ("CC", "visa on arrival"), ("DD", "e-visa"), ("EE", "eta"), ("FF", "visa required"), ("ES", "-1"))]
    assert count(rows, "ES", 1) == {"visaFree": 2, "onArrival": 1, "eVisa": 1, "eta": 1}
    for bad, minimum in ((rows + [{"Passport": "ES", "Destination": "GG", "Requirement": "maybe"}], 1), (rows, MIN_DESTINATIONS)):
        try:
            count(bad, "ES", minimum)
        except SystemExit:
            continue
        raise AssertionError("a changed or partial dataset was accepted")
    print("selftest ok")


if __name__ == "__main__":
    if sys.argv[1:] == ["--selftest"]:
        selftest()
    else:
        with open(sys.argv[1], encoding="utf-8", newline="") as f:
            print(write(list(csv.DictReader(f)), sys.argv[2], sys.argv[3]))

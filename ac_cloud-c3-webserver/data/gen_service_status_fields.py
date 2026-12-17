#!/usr/bin/env python3
"""#2156 the field list of every Home table, read from StatusPage.kt (the labels of its DRow / DNote / DAct / DActMsg / SwitchRow / DLink / DCols / DenseCard calls).

  gen FILE        print {table: [label, ...]} for the tables in FILE (the StatusPage.kt of a tree)
  freeze FILE     write data/service-status-fields.json from FILE (run ONCE, on the tree before the Summary was simplified)

data/service-status-fields.json is the FROZEN list of what the Summary page held per service before #2156 moved each table to its service's
own page; test/test-c3-webserver-service-pages-2156.sh proves every label is still drawn by the table that now sits on that page.
"""
import json, os, re, sys

TABLES = {"Summary": "SummaryTable", "Pages": "PagesTable", "API": "ApiTable", "SSHD": "SshdTable", "ADB Shell": "AdbTable", "Server": "ServerTable", "VPN": "VpnTable"}
CALL = re.compile(r'\b(DRow|DNote|DAct|DActMsg|SwitchRow|DLink|DCols|DenseCard|ServiceStatusRows)\(\s*("(?:[^"\\]|\\.)*")')

def body(src, fn):
    m = re.search(r'^fun %s\(' % fn, src, re.M)
    if not m:
        return None
    end = src.find("\n}\n", m.start())
    return src[m.start():end if end > 0 else len(src)]

def labels(text):
    out = []
    for kind, lit in CALL.findall(text):
        s = json.loads(lit)
        s = re.sub(r'\$\{[^}]*\}|\$\w+', '', s).strip()
        if s and s not in out:
            out.append(s)
    return out

def gen(path):
    src = open(path, encoding="utf-8").read()
    return {name: labels(body(src, fn) or "") for name, fn in TABLES.items()}

if __name__ == "__main__":
    cmd, path = sys.argv[1], sys.argv[2]
    d = gen(path)
    if cmd == "gen":
        print(json.dumps(d, indent=1, ensure_ascii=False))
    elif cmd == "freeze":
        out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "service-status-fields.json")
        json.dump({"_doc": "#2156 FROZEN from StatusPage.kt before the Summary was simplified (gen_service_status_fields.py freeze): the labels each Home table drew. Every one must still be drawn by the table that now lives on that service's own Status page.", "tables": d}, open(out, "w", encoding="utf-8"), indent=1, ensure_ascii=False)
        print("wrote", out, {k: len(v) for k, v in d.items()})

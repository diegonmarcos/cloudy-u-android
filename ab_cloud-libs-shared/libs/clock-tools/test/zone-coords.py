#!/usr/bin/env python3
# #2034 generates src/main/assets/clocktools/zone-coords.tsv (the World clock map's zone pins for a host without a city
# catalogue) from the IANA tz database's zone.tab (public domain). Usage: python3 -I zone-coords.py /usr/share/zoneinfo/zone.tab OUT
import re, sys

def conv(s):
    sign = -1 if s[0] == '-' else 1; s = s[1:]
    if len(s) in (4, 5): d, m, sec = s[:-2], s[-2:], '0'
    else: d, m, sec = s[:-4], s[-4:-2], s[-2:]
    return sign * (int(d) + int(m) / 60 + int(sec) / 3600)

rows = []
for line in open(sys.argv[1], encoding='utf-8'):
    if line.startswith('#') or not line.strip(): continue
    cc, co, tz = line.split('\t')[:3]
    m = re.match(r'([+-]\d+)([+-]\d+)$', co)
    rows.append((tz.strip(), conv(m.group(1)), conv(m.group(2))))
rows.sort()
with open(sys.argv[2], 'w') as h:
    h.write("# #2034 where each time zone's own city is (latitude, longitude in degrees): the World clock map's pins and tap targets\n")
    h.write("# when the host has no city catalogue (Cloud Tasks). Generated from the IANA tz database's zone.tab (public domain)\n")
    h.write("# by test/zone-coords.py; regenerate, never edit. Columns: zone<TAB>lat<TAB>lon\n")
    for tz, lat, lon in rows: h.write("%s\t%.2f\t%.2f\n" % (tz, lat, lon))

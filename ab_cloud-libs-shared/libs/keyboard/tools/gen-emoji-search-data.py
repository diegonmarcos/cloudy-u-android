#!/usr/bin/env python3
"""Builds src/main/assets/emoji-search/search_en.tsv (emoji, CLDR name, CLDR keywords) from the CLDR English annotations.
Usage: gen-emoji-search-data.py annotations.json  (cldr-json/cldr-annotations-full/annotations/en/annotations.json)"""
import json, sys
src = json.load(open(sys.argv[1], encoding="utf-8"))["annotations"]["annotations"]
rows = []
for emoji, v in src.items():
    if not any(ord(c) > 0xFF for c in emoji): continue  # plain ASCII keys are punctuation, not emoji
    if emoji in "🏻🏼🏽🏾🏿": continue
    name = (v.get("tts") or [""])[0]
    kws = [k for k in v.get("default", []) if k != name]
    rows.append(f"{emoji}\t{name}\t{'|'.join(kws)}")
open("src/main/assets/emoji-search/search_en.tsv", "w", encoding="utf-8").write("\n".join(rows) + "\n")
print(len(rows))

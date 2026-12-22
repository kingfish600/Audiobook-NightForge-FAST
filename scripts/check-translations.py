#!/usr/bin/env python3
"""Validate translated Android string resources against the English source.

Checks per language: well-formed XML, key coverage, identical %-format specs,
and preserved leading/trailing spaces.
Usage: python3 /tmp/check_translations.py [project_root]
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(sys.argv[1] if len(sys.argv) > 1 else ".")
res = root / "app/src/main/res"
en = {}
for n in ET.parse(res / "values/strings.xml").getroot():
    if n.tag == "string":
        en[n.get("name")] = n.text or ""

SPEC = re.compile(r"%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z%]")
ok = True
for lang in ("hi", "fr", "es"):
    p = res / f"values-{lang}/strings.xml"
    if not p.is_file():
        print(f"{lang}: MISSING {p}")
        ok = False
        continue
    try:
        doc = ET.parse(p).getroot()
    except ET.ParseError as e:
        print(f"{lang}: XML ERROR {e}")
        ok = False
        continue
    tr = {n.get("name"): (n.text or "") for n in doc if n.tag == "string"}
    expected = set(en) - {"app_name"}
    missing = expected - set(tr)
    extra = set(tr) - expected
    if missing:
        print(f"{lang}: missing {len(missing)} keys: {sorted(missing)[:8]}...")
        ok = False
    if extra:
        print(f"{lang}: unexpected keys: {sorted(extra)}")
        ok = False
    bad_spec, bad_space = [], []
    for k in sorted(expected & set(tr)):
        a, b = SPEC.findall(en[k]), SPEC.findall(tr[k])
        if sorted(a) != sorted(b):
            bad_spec.append((k, a, b))
        en_lead = len(en[k]) - len(en[k].lstrip())
        tr_lead = len(tr[k]) - len(tr[k].lstrip())
        en_trail = len(en[k]) - len(en[k].rstrip())
        tr_trail = len(tr[k]) - len(tr[k].rstrip())
        if (en_lead, en_trail) != (tr_lead, tr_trail):
            bad_space.append((k, (en_lead, en_trail), (tr_lead, tr_trail)))
    if bad_spec:
        print(f"{lang}: format mismatches: {bad_spec[:5]}")
        ok = False
    if bad_space:
        print(f"{lang}: whitespace mismatches: {bad_space[:5]}")
        ok = False
    print(f"{lang}: {len(tr)} keys, {'OK' if not missing and not extra and not bad_spec and not bad_space else 'PROBLEMS'}")

sys.exit(0 if ok else 1)

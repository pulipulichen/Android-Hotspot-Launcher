#!/usr/bin/env python3
import re
import sys
import xml.etree.ElementTree as ET
from collections import Counter
from pathlib import Path

RESOURCES = Path("app/src/main/res")
PLACEHOLDER = re.compile(r"%(\d+)\$([a-zA-Z])")


def translations(folder):
    result = {}
    for entry in ET.parse(RESOURCES / folder / "strings.xml").getroot():
        name = entry.attrib["name"]
        if name in result:
            raise ValueError(f"{folder}: duplicate {name}")
        result[name] = Counter(PLACEHOLDER.findall(entry.text or ""))
    return result


english = translations("values")
for locale in ("values-zh-rTW", "values-zh-rCN", "values-ja"):
    localized = translations(locale)
    missing = english.keys() - localized.keys()
    extra = localized.keys() - english.keys()
    mismatched = {key for key in english.keys() & localized.keys() if english[key] != localized[key]}
    if missing or extra or mismatched:
        sys.exit(f"{locale}: missing={sorted(missing)}, extra={sorted(extra)}, placeholders={sorted(mismatched)}")
print(f"Verified {len(english)} string keys and format arguments across four locales.")

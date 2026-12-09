#!/usr/bin/env python3
"""Check that translated Android resources agree with the default format arguments."""

from collections import Counter
from pathlib import Path
import re
import xml.etree.ElementTree as ET

RES = Path(__file__).resolve().parents[1] / "gradle-app/app/src/main/res"
LOCALES = ("values", "values-zh", "values-zh-rTW", "values-zh-rHK", "values-b+zh+Hant")
FORMAT = re.compile(
    r"%(?:(\d+)\$)?([-#+ 0,(<]*)\d*(?:\.\d+)?([tT][A-Za-z]|[bBhHsScCdoxXeEfgGaA%n])"
)


def arguments(element, formatted):
    if not formatted:
        return Counter()
    ordinary = 0
    last = None
    result = Counter()
    for match in FORMAT.finditer("".join(element.itertext())):
        position, flags, conversion = match.groups()
        if conversion in ("%", "n"):
            continue
        if "<" in flags:
            if last is None:
                raise ValueError("relative format argument has no preceding argument")
        elif position is not None:
            last = int(position)
        else:
            ordinary += 1
            last = ordinary
        value_type = "t" + conversion[1:] if len(conversion) == 2 else conversion.lower()
        result[last, value_type] += 1
    return result


def read_strings(locale):
    path = RES / locale / "strings.xml"
    result = {}
    for element in ET.parse(path).getroot():
        key = element.tag, element.attrib["name"]
        if key in result:
            raise ValueError(f"{path}: duplicate resource {key}")
        formatted = element.get("formatted") != "false"
        if element.tag in ("plurals", "string-array", "array"):
            children = list(element)
            if element.tag == "plurals":
                children.sort(key=lambda item: item.attrib["quantity"])
            signature = tuple((item.get("quantity"), arguments(item, formatted)) for item in children)
        else:
            signature = arguments(element, formatted)
        result[key] = formatted, signature
    return result


def main():
    baseline = read_strings(LOCALES[0])
    problems = []
    for locale in LOCALES[1:]:
        actual = read_strings(locale)
        problems.extend(f"{locale}: missing {name}" for _, name in sorted(baseline.keys() - actual.keys()))
        problems.extend(f"{locale}: extra {name}" for _, name in sorted(actual.keys() - baseline.keys()))
        problems.extend(
            f"{locale}: format differs for {key[1]}"
            for key in sorted(actual.keys() & baseline.keys())
            if actual[key] != baseline[key]
        )
    if problems:
        print("\n".join(problems))
        return 1
    print(f"Checked {len(baseline)} resources across {len(LOCALES)} locales.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

#!/usr/bin/env python3
"""Find a node in a uiautomator dump by content description or text and print its centre as "x y"."""
import re
import sys
from xml.etree import ElementTree


def main() -> int:
    dump, pattern = sys.argv[1], re.compile(sys.argv[2])
    region = sys.argv[3] if len(sys.argv) > 3 else None
    root = ElementTree.parse(dump).getroot()
    for node in root.iter("node"):
        label = node.get("content-desc") or node.get("text") or ""
        if not pattern.search(label):
            continue
        left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds", "")))
        x, y = (left + right) // 2, (top + bottom) // 2
        if region == "bottom" and y < 1200:
            continue
        print(x, y)
        return 0
    return 1


if __name__ == "__main__":
    sys.exit(main())

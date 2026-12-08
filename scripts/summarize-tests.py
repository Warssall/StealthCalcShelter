#!/usr/bin/env python3
"""Imprime un resumen de pruebas fallidas de los XML de JUnit (para CI)."""
import glob
import sys
import xml.etree.ElementTree as ET

pattern = sys.argv[1] if len(sys.argv) > 1 else "app/build/test-results/*/*.xml"
found = False
for f in sorted(glob.glob(pattern)):
    try:
        root = ET.parse(f).getroot()
    except Exception:
        continue
    for tc in root.iter("testcase"):
        for fail in list(tc.iter("failure")) + list(tc.iter("error")):
            found = True
            msg = (fail.get("message") or "").replace("\n", " ")[:220]
            print(f"TEST FALLA: {tc.get('classname')}#{tc.get('name')}: {msg}")
            body = (fail.text or "")[:700]
            for line in body.splitlines():
                print(line)
if not found:
    print("sin fallos en", pattern)

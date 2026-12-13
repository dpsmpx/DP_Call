#!/usr/bin/env python3
"""Verify Android string resource inventories, translations and exact split parity."""
import argparse
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

def inventory(directory):
    result={}
    for path in sorted(directory.glob("strings*.xml")):
        root=ET.parse(path).getroot()
        if root.tag!="resources":
            raise ValueError(f"{path}: expected resources")
        for node in root:
            if node.tag!="string":
                raise ValueError(f"{path}: unexpected {node.tag}")
            name=node.get("name")
            if not name or name in result:
                raise ValueError(f"{path}: missing/duplicate string name {name}")
            # Ignore only resource-element indentation between siblings.
            node.tail=None
            result[name]=ET.tostring(node,encoding="unicode")
    if not result:
        raise ValueError(f"{directory}: no string resources")
    return result

def validate(root,baseline=None):
    en=inventory(root/"values")
    ru=inventory(root/"values-ru")
    localized={name for name,node in en.items() if ET.fromstring(node).get("translatable")!="false"}
    if localized!=set(ru):
        raise ValueError(f"RU/EN mismatch: missing={sorted(localized-set(ru))}; extra={sorted(set(ru)-localized)}")
    if baseline is not None:
        for directory,current in (("values",en),("values-ru",ru)):
            if inventory(baseline/directory)!=current:
                raise ValueError(f"{directory}: split changed resource entries")
    return len(en),len(ru)

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--res",type=Path,required=True)
    parser.add_argument("--baseline",type=Path)
    args=parser.parse_args()
    try:
        en,ru=validate(args.res,args.baseline)
        print(f"Resource inventory: EN={en}, RU={ru}; parity verified")
        return 0
    except (OSError,ValueError,ET.ParseError) as error:
        print(f"Resource inventory failed: {error}",file=sys.stderr)
        return 1

if __name__=="__main__":
    sys.exit(main())

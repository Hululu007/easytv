"""Verify that every failure test-gate reports is attributed to an ADR.

This script deliberately does NOT feed test-gate.sh. test-gate stays red; this is
the evidence that the red is fully accounted for, in a form a human or CI can
re-run.

It checks three things:

  1. the set of failures outside known_failures has exactly the class
     distribution that unregistered-attribution.json claims;
  2. each of those failures really has the claimed root cause (InflateException,
     and the deepest Caused-by is the layout_width one);
  3. every entry in known_failures carries a category, so the in-baseline half of
     the red also has a stated reason.

Exit 0 means "the gate is red, and every red is explained". Exit 1 means some
failure is unexplained -- which is the state that should block a merge.

    bash scripts/arch/verify-attribution.sh
"""

import glob
import json
import os
import re
import sys
import xml.etree.ElementTree as ET

BASELINE = "docs/refactoring/baseline"
RESULTS = "app/build/test-results/testArm64_v8aDebugUnitTest"
ATTRIBUTION = os.path.join(BASELINE, "unregistered-attribution.json")

failures = []
for path in sorted(glob.glob(os.path.join(RESULTS, "TEST-*.xml"))):
    root = ET.parse(path).getroot()
    for case in root.iter("testcase"):
        node = case.find("failure")
        if node is None:
            node = case.find("error")
        if node is None:
            continue
        failures.append({
            "class": root.get("name", "").rsplit(".", 1)[-1],
            "test": case.get("name", ""),
            "blob": (node.get("message") or "") + (node.text or ""),
        })

if not failures:
    print("ERROR: no failures found under %s -- run the suite first" % RESULTS, file=sys.stderr)
    sys.exit(2)

with open(os.path.join(BASELINE, "debt-baseline.pinned.json"), encoding="utf-8") as handle:
    pinned = json.load(handle)
known = {(row["class"], row["test"]): row for row in pinned["tests"]["known_failures"]}

with open(ATTRIBUTION, encoding="utf-8") as handle:
    claimed = json.load(handle)

expected = {}
for group in claimed["attributions"]:
    for entry in group["classes"]:
        expected[entry["class"]] = entry["cases"]

outside = [f for f in failures if (f["class"], f["test"]) not in known]
observed = {}
for f in outside:
    observed[f["class"]] = observed.get(f["class"], 0) + 1

problems = []

if observed != expected:
    problems.append("class distribution mismatch\n    claimed: %s\n    observed: %s"
                    % (sorted(expected.items()), sorted(observed.items())))

declared_total = sum(expected.values())
if len(outside) != declared_total:
    problems.append("outside-known count %d != declared %d" % (len(outside), declared_total))

INFLATE = re.compile(r"InflateException")
LAYOUT_WIDTH = re.compile(r"You must supply a layout_width attribute")

for f in outside:
    if not INFLATE.search(f["blob"]):
        problems.append("%s::%s has no InflateException" % (f["class"], f["test"]))
        continue
    last = re.findall(r"Caused by: [^\n]+", f["blob"])
    if not last or not LAYOUT_WIDTH.search(last[-1]):
        problems.append("%s::%s deepest cause is not the layout_width one: %s"
                        % (f["class"], f["test"], last[-1][:80] if last else "<none>"))

missing_category = [k for k, v in known.items() if not v.get("category")]
in_baseline = [f for f in failures if (f["class"], f["test"]) in known]
if missing_category:
    problems.append("%d known_failures entries have no category" % len(missing_category))

print("suite failures            : %d" % len(failures))
print("inside known_failures     : %d (all with a category: %s)"
      % (len(in_baseline), "yes" if not missing_category else "NO"))
print("outside known_failures    : %d" % len(outside))
for cls, count in sorted(observed.items(), key=lambda kv: -kv[1]):
    print("    %-42s %2d  attributed to %s"
          % (cls, count, claimed["attributions"][0]["adr"]))
print()

if problems:
    print("ATTRIBUTION INCOMPLETE: %d problem(s)" % len(problems), file=sys.stderr)
    for line in problems:
        print("  " + line, file=sys.stderr)
    sys.exit(1)

print("ATTRIBUTION COMPLETE: every failure outside known_failures is the %s Inflate family,"
      % claimed["attributions"][0]["adr"])
print("and every failure inside it carries a category. test-gate stays red by design:")
print("§2-1b forbids registering inflate failures as known_failures.")

#!/usr/bin/env python3
"""Save or compare clean MythicAssets builds, or summarize existing CI reports."""
import argparse
from collections import Counter
from fnmatch import fnmatchcase
import json
from pathlib import Path
import subprocess
import sys
from xml.etree import ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
JARS = {"core": "mythicassets-core-*.jar", "paper": "MythicAssets-*.jar"}
OPTIONAL = "dev.mythicassets.paper.LocalClasspathTest::localTargetJarIsLoadableWhenPresent()"


def junit(directory):
    passed, skipped = [], []
    for path in sorted(directory.glob("TEST-*.xml")):
        suite = ET.parse(path).getroot()
        if any(int(suite.get(key, 0)) for key in ("failures", "errors")):
            raise SystemExit(f"Failed tests in {path}")
        for case in suite.findall("testcase"):
            name = case.attrib["classname"] + "::" + case.attrib["name"]
            skip = case.find("skipped")
            if skip is None:
                passed.append(name)
            elif name == OPTIONAL and "target.jar not present" in skip.get("message", ""):
                skipped.append(name)
            else:
                raise SystemExit(f"Unexpected skipped test: {name}")
    if not passed:
        raise SystemExit(f"Missing JUnit results in {directory}")
    return sorted(passed), skipped


def measure(module):
    build = ROOT / module / "build"
    tests, skipped = junit(build / "test-results/test")
    quick, _ = junit(build / "test-results/quickCheck")
    if Counter(quick) - Counter(tests):
        raise SystemExit(f"{module}: quickCheck must be a subset of test")

    coverage = ET.parse(build / "reports/jacoco/test/jacocoTestReport.xml").getroot()
    scores = {}
    for key in ("LINE", "BRANCH"):
        counter = coverage.find(f"counter[@type='{key}']")
        if counter is None:
            raise SystemExit(f"{module}: missing JaCoCo {key}")
        hit = int(counter.attrib["covered"])
        scores[key] = hit / (hit + int(counter.attrib["missed"]))

    mutations = ET.parse(build / "reports/pit/mutations.xml").getroot().findall("mutation")
    statuses = Counter(m.attrib["status"] for m in mutations)
    if not statuses or set(statuses) - {"KILLED", "SURVIVED", "NO_COVERAGE"}:
        raise SystemExit(f"{module}: incomplete PIT run {statuses}")
    scores["PIT"] = statuses["KILLED"] / len(mutations)
    # Case-sensitive matching also keeps mythicassets-api out of the Windows glob.
    jar, = (p for p in (build / "libs").iterdir() if fnmatchcase(p.name, JARS[module]))
    sources = (ROOT / module / "src/main/java").rglob("*.java")
    return {
        "tests": tests, "quick": quick, "skipped": skipped, "scores": scores,
        "targets": sorted({m.findtext("mutatedClass") for m in mutations}),
        "mutations": dict(statuses), "jar_bytes": jar.stat().st_size,
        "java_lines": sum(len(p.read_text(encoding="utf-8").splitlines()) for p in sources),
    }


def report(data):
    print("### MythicAssets verification\n")
    print("| Module | Quick | Passed | Optional skips | Lines | Branches | PIT killed |")
    print("|---|---:|---:|---:|---:|---:|---:|")
    for module, stats in data.items():
        scores = stats["scores"]
        mutations = stats["mutations"]
        print(f"| {module} | {len(stats['quick'])} | {len(stats['tests'])} | {len(stats['skipped'])} "
              f"| {scores['LINE']:.2%} | {scores['BRANCH']:.2%} "
              f"| {mutations.get('KILLED', 0)}/{sum(mutations.values())} ({scores['PIT']:.2%}) |")
    print("\nQuick tests are included in Passed. PIT covers selected classes only.")
    if data["paper"]["skipped"]:
        print("The optional local ItemsAdder API test requires local-libs/target.jar.")


def compare(before, after):
    failed = False
    for module in JARS:
        old, new = before[module], after[module]
        for key in ("tests", "quick", "skipped"):
            # The optional JAR may be installed locally after saving a baseline.
            current = new[key] if key != "skipped" else new["skipped"] + new["tests"]
            for name in Counter(old[key]) - Counter(current):
                print(f"{module} missing or renamed {key}: {name}")
                failed = True
        if old["targets"] != new["targets"]:
            print(f"{module} PIT class selection changed: {old['targets']} -> {new['targets']}")
            failed = True
        for key, baseline in old["scores"].items():
            actual = new["scores"][key]
            print(f"{module} {key}: {baseline:.3%} -> {actual:.3%}")
            failed |= actual < baseline
        for key in ("java_lines", "jar_bytes"):
            print(f"{module} {key}: {old[key]} -> {new[key]} ({new[key]-old[key]:+})")
    return int(failed)


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("action", choices=["save", "compare", "report"])
    cli.add_argument("file", nargs="?", type=Path)
    args = cli.parse_args()
    if args.action == "report":
        if args.file:
            cli.error("report reads the existing Gradle reports and takes no baseline")
        report({module: measure(module) for module in JARS})
        return 0

    path = (args.file or ROOT / ".gradle/refactor-baseline.json").resolve()
    if any(path.is_relative_to(folder / "build") for folder in (ROOT, ROOT / "core", ROOT / "paper")):
        cli.error("Keep the baseline outside build directories removed by clean.")
    if args.action == "save" and path.exists():
        cli.error("Baseline already exists. Choose a different path.")
    if args.action == "compare":
        if not path.is_file():
            cli.error("Missing baseline. Run save on the reference version first.")
        before = json.loads(path.read_text(encoding="utf-8"))

    wrapper = ["gradlew.bat"] if sys.platform == "win32" else ["sh", "./gradlew"]
    subprocess.run([*wrapper, "clean", "quickCheck", "check", "jacocoTestReport", "mutationTest"],
                   cwd=ROOT, check=True)
    current = {module: measure(module) for module in JARS}
    report(current)
    if args.action == "compare":
        return compare(before, current)
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("x", encoding="utf-8") as out:
        json.dump(current, out, indent=2, ensure_ascii=False)
    print(f"Saved baseline to {path}")
    return 0


if __name__ == "__main__":
    sys.exit(main())

#!/usr/bin/env python3
"""Hot-reload cleanup checks for the realOS Xposed module.

A module generation is only collectable when nothing on the host side still
references it. The four checks below look for the ways that reference survives
a reload.

  R1  host registration without a matching unregister (same file)
  R2  a file that hands objects to the host but never registers a teardown
  R3  a cleanup function nobody calls
  R4  a cleanup function that is not reachable from the hot-reload entry points

Usage:
    python scripts/check_hot_reload_cleanup.py [--root <dir>] [--verbose]

Exit code 1 when at least one HIGH finding is reported.
"""

from __future__ import annotations

import argparse
import os
import re
import sys
from dataclasses import dataclass, field

# ── source model ─────────────────────────────────────────────────────────────

COMMENT_OR_STRING = re.compile(
    r'"""(?:.|\n)*?"""'      # raw string
    r'|"(?:\\.|[^"\\\n])*"'  # string
    r"|'(?:\\.|[^'\\\n])*'"  # char
    r"|//[^\n]*"             # line comment
    r"|/\*(?:.|\n)*?\*/",    # block comment
)


def strip_noise(source: str) -> str:
    """Blanks comments and string bodies, keeping offsets stable."""

    def blank(match: re.Match[str]) -> str:
        text = match.group(0)
        return "".join("\n" if ch == "\n" else " " for ch in text)

    return COMMENT_OR_STRING.sub(blank, source)


OBJECT_DECL = re.compile(r"^(?:internal |private |public )?object (\w+)", re.M)
FUN_DECL = re.compile(
    r"^[ \t]*(?:(?:override|private|internal|public|protected|suspend|inline)\s+)*"
    r"fun\s+(?:<[^>]*>\s*)?(\w+)\s*\(",
    re.M,
)

CLEANUP_NAMES = {"reset", "cleanup", "release", "invalidate"}

# A function that releases a host resource, as opposed to one that only drops
# module-side state or an object the module itself created.
HOST_RELEASE = re.compile(
    r"\bshutdownNow\b|\bshutdown\b|\bunregisterContentObserver\b|\bunregisterReceiver\b"
    r"|\bremoveOn\w+Listener\b|\bremoveCallbacks\b"
)

# Registration sites that hand an object to the host process.
HOST_REGISTRATIONS = {
    r"registerContentObserver": "unregisterContentObserver",
    r"registerReceiver": "unregisterReceiver",
    r"addOnAttachStateChangeListener": "removeOnAttachStateChangeListener",
    r"addOnLayoutChangeListener": "removeOnLayoutChangeListener",
    r"addOnScrollChangedListener": "removeOnScrollChangedListener",
    r"addOnGlobalLayoutListener": "removeOnGlobalLayoutListener",
}

# Long-lived worker pools: the pool keeps its ThreadFactory (module code) reachable
# while the thread is alive. A bare `Thread(...)` is a one-shot task and is not listed.
EXECUTOR_PATTERNS = (r"Executors\.new\w+",)

# Files that hand objects to a module-owned view, that release the registration
# themselves, or whose release runs on a path this scan cannot follow. Keep this
# list short and always give a reason.
ALLOWLIST: dict[str, str] = {
    "LauncherSpec.kt": "spec-owned install executor, shut down in onHotReloadCleanup",
    "CouiSelectPopup.kt": "listener is attached to a module-created popup view",
    "InjectPage.kt": "layout listener is one-shot and removes itself",
    "NavigationBarCapsuleOverlayView.kt": "parent layout listener is removed in onDetachedFromWindow",
    "OplusAutofillStripManager.kt": "scroll listener is paired with a removeOnScrollChangedListener",
    "SettingsNavHostHook.kt": "layout listener is one-shot and removes itself",
}


@dataclass
class Function:
    file: str
    obj: str
    name: str
    body: str


@dataclass
class SourceFile:
    path: str
    raw: str
    code: str
    objects: list[str] = field(default_factory=list)
    functions: list[Function] = field(default_factory=list)

    @property
    def short(self) -> str:
        return os.path.basename(self.path)


def match_brace(text: str, open_at: int) -> int:
    """Returns the index just past the block that starts at `open_at`."""
    depth = 0
    for i in range(open_at, len(text)):
        ch = text[i]
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
            if depth == 0:
                return i + 1
    return len(text)


def parse(path: str) -> SourceFile:
    with open(path, "r", encoding="utf-8-sig") as handle:
        raw = handle.read()
    code = strip_noise(raw)
    file = SourceFile(path=path, raw=raw, code=code)
    file.objects = OBJECT_DECL.findall(code)
    owner = file.objects[0] if file.objects else ""

    for match in FUN_DECL.finditer(code):
        name = match.group(1)
        brace = code.find("{", match.end())
        if brace == -1:
            continue
        body = code[brace:match_brace(code, brace)]
        file.functions.append(Function(file=path, obj=owner, name=name, body=body))
    return file


def load(root: str) -> list[SourceFile]:
    files: list[SourceFile] = []
    for dirpath, _, names in os.walk(root):
        for name in sorted(names):
            if name.endswith(".kt"):
                files.append(parse(os.path.join(dirpath, name)))
    return files


# ── call graph ───────────────────────────────────────────────────────────────

CALL = re.compile(r"\b(\w+)\.(\w+)\s*\(")
BARE_CALL = re.compile(r"(?<![\w.])(\w+)\s*\(")


def build_graph(files: list[SourceFile]):
    by_object: dict[str, str] = {}
    for file in files:
        for obj in file.objects:
            by_object.setdefault(obj, file.path)

    functions: dict[tuple[str, str], Function] = {}
    for file in files:
        for fn in file.functions:
            functions.setdefault((file.path, fn.name), fn)

    edges: dict[tuple[str, str], set[tuple[str, str]]] = {}
    for file in files:
        for fn in file.functions:
            targets: set[tuple[str, str]] = set()
            for holder, name in CALL.findall(fn.body):
                owner_file = by_object.get(holder)
                if owner_file and (owner_file, name) in functions:
                    targets.add((owner_file, name))
            for name in BARE_CALL.findall(fn.body):
                if (file.path, name) in functions and name != fn.name:
                    targets.add((file.path, name))
            edges[(file.path, fn.name)] = targets
    return functions, edges, by_object


def reachable_from(functions, edges, seeds) -> set[tuple[str, str]]:
    seen: set[tuple[str, str]] = set()
    queue = [seed for seed in seeds if seed in functions]
    while queue:
        node = queue.pop()
        if node in seen:
            continue
        seen.add(node)
        queue.extend(edges.get(node, ()))
    return seen


# ── checks ───────────────────────────────────────────────────────────────────

@dataclass
class Finding:
    level: str
    rule: str
    where: str
    message: str


def check_registration_pairs(files: list[SourceFile]) -> list[Finding]:
    findings = []
    for file in files:
        reason = ALLOWLIST.get(file.short)
        for register, unregister in HOST_REGISTRATIONS.items():
            adds = len(re.findall(rf"\b{register}\b", file.code))
            if adds == 0:
                continue
            removes = len(re.findall(rf"\b{unregister}\b", file.code))
            if reason:
                continue
            if removes == 0:
                findings.append(Finding(
                    "HIGH", "R1", file.short,
                    f"{register} x{adds} but no {unregister}",
                ))
            elif removes < adds:
                findings.append(Finding(
                    "INFO", "R1", file.short,
                    f"{register} x{adds}, {unregister} x{removes}",
                ))
    return findings


def check_teardown_registration(files: list[SourceFile]) -> list[Finding]:
    findings = []
    for file in files:
        if "ModuleTeardown.register" in file.code:
            continue
        if file.short in ALLOWLIST:
            continue
        has_pool = any(re.search(p, file.code) for p in EXECUTOR_PATTERNS)
        unmatched = [
            register
            for register, unregister in HOST_REGISTRATIONS.items()
            if re.search(rf"\b{register}\b", file.code)
            and not re.search(rf"\b{unregister}\b", file.code)
        ]
        if has_pool:
            findings.append(Finding(
                "HIGH", "R2", file.short,
                "creates a worker pool but never calls ModuleTeardown.register",
            ))
        elif unmatched:
            findings.append(Finding(
                "HIGH", "R2", file.short,
                f"registers {', '.join(unmatched)} with no release registration",
            ))
    return findings


def check_cleanup_definitions(files, functions, edges) -> list[Finding]:
    findings = []
    seeds = [key for key in functions if key[1] == "onHotReloadCleanup"]
    for file in files:
        for fn in file.functions:
            if fn.name in CLEANUP_NAMES and re.search(
                rf"ModuleTeardown\.register\([^)]*\)\s*\{{\s*{fn.name}\(", file.code
            ):
                seeds.append((file.path, fn.name))
    reached = reachable_from(functions, edges, seeds)

    callers: dict[tuple[str, str], int] = {}
    for file in files:
        for fn in file.functions:
            for holder, name in CALL.findall(fn.body):
                callers[(holder, name)] = callers.get((holder, name), 0) + 1

    for file in files:
        if os.sep + "hooks" + os.sep not in file.path:
            continue
        for fn in file.functions:
            if fn.name not in CLEANUP_NAMES or not fn.obj:
                continue
            if not re.search(rf"fun\s+{fn.name}\s*\(\s*\)", file.code):
                continue  # overloads with parameters are normal helpers
            key = (file.path, fn.name)
            external = callers.get((fn.obj, fn.name), 0)
            if external == 0:
                findings.append(Finding(
                    "HIGH", "R3", file.short,
                    f"{fn.obj}.{fn.name}() is never called",
                ))
            elif key not in reached and HOST_RELEASE.search(fn.body):
                findings.append(Finding(
                    "INFO", "R4", file.short,
                    f"{fn.obj}.{fn.name}() releases a host resource but is not reachable "
                    "from a hot-reload entry point",
                ))
    return findings


# ── entry point ──────────────────────────────────────────────────────────────

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--root",
        default=os.path.join("app", "src", "main", "java"),
        help="source root to scan",
    )
    parser.add_argument("--verbose", action="store_true", help="show INFO findings")
    args = parser.parse_args()

    if not os.path.isdir(args.root):
        print(f"source root not found: {args.root}", file=sys.stderr)
        return 2

    files = load(args.root)
    functions, edges, _ = build_graph(files)

    findings: list[Finding] = []
    findings += check_registration_pairs(files)
    findings += check_teardown_registration(files)
    findings += check_cleanup_definitions(files, functions, edges)

    order = {"HIGH": 0, "INFO": 1}
    findings.sort(key=lambda f: (order[f.level], f.rule, f.where))

    shown = [f for f in findings if f.level == "HIGH" or args.verbose]
    for level in ("HIGH", "INFO"):
        group = [f for f in shown if f.level == level]
        if not group:
            continue
        print(f"\n{level} ({len(group)})")
        for item in group:
            print(f"  [{item.rule}] {item.where}: {item.message}")

    high = sum(1 for f in findings if f.level == "HIGH")
    info = sum(1 for f in findings if f.level == "INFO")
    print(f"\nscanned {len(files)} files · {high} high · {info} info")
    return 1 if high else 0


if __name__ == "__main__":
    raise SystemExit(main())

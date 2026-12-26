#!/usr/bin/env python3
"""Collects the app's jars in one folder and leaves out what no computer here needs.
Usage: prune.py classpath.txt out-folder linux-x64|windows-x64|windows-arm64"""
import os, re, sys, zipfile
paths, out, system = open(sys.argv[1]).read().split(os.pathsep), sys.argv[2], sys.argv[3]
os.makedirs(out)
ICON = re.compile(rb"androidx/compose/material/icons/((?:automirrored/)?(?:rounded|filled|outlined|sharp|twotone)/\w+Kt)")
want = set()
for p in paths:
    if os.path.isdir(p):
        for d, _, fs in os.walk(p):
            for f in fs:
                if f.endswith(".class"): want |= {m.decode() for m in ICON.findall(open(os.path.join(d, f), "rb").read())}
def app(z):
    seen = set()
    for p in paths:
        if os.path.isdir(p):
            for d, _, fs in os.walk(p):
                for f in fs:
                    full = os.path.join(d, f); name = os.path.relpath(full, p).replace(os.sep, "/")
                    if name not in seen: seen.add(name); z.write(full, name)
with zipfile.ZipFile(os.path.join(out, "bbm-play.jar"), "w", zipfile.ZIP_DEFLATED) as z: app(z)
for at, p in enumerate(paths):
    if not p.endswith(".jar") or not os.path.exists(p): continue
    name = os.path.basename(p)
    def keep(n):
        if name.startswith("material-icons-extended"):
            m = re.match(r"androidx/compose/material/icons/((?:automirrored/)?(?:rounded|filled|outlined|sharp|twotone)/\w+Kt)", n)
            return not m or m.group(1) in want
        if name.startswith("skiko-awt-runtime"): return not re.search(r"(linux|windows|macos)-(x64|arm64)", n) or system in n or (system.startswith("windows") and "icudtl" in n)
        if name.startswith("jna-") and "platform" not in name:
            m = re.match(r"com/sun/jna/([a-z0-9]+-[a-z0-9_-]+)/", n); return not m or m.group(1) == {"linux-x64": "linux-x86-64", "windows-x64": "win32-x86-64", "windows-arm64": "win32-aarch64"}[system]
        return True
    with zipfile.ZipFile(p) as a, zipfile.ZipFile(os.path.join(out, f"{at:02d}-{name}"), "w", zipfile.ZIP_DEFLATED) as b:
        for i in a.infolist():
            if not i.is_dir() and keep(i.filename): b.writestr(i.filename, a.read(i.filename))
print(len(want), "icons;", sum(os.path.getsize(os.path.join(out, f)) for f in os.listdir(out)) >> 20, "MB of jars")

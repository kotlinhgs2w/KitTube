#!/usr/bin/env python3
"""Make a .kplugin from a folder with plugin.json and .java files.

    python plugins/build.py plugins/skip-intro

Needs JDK 17+ and the Android SDK (ANDROID_HOME). The result is in plugins/dist.
"""
import glob
import json
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
MOD = os.path.join(HERE, "..", "mod")
sys.path.insert(0, os.path.join(HERE, ".."))
from build import Sdk  # noqa: E402  the same SDK the mod is built with


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    folder = sys.argv[1]
    with open(os.path.join(folder, "plugin.json"), encoding="utf-8") as handle:
        manifest = json.load(handle)
    sdk = Sdk()
    out = os.path.join(HERE, "dist")
    os.makedirs(out, exist_ok=True)
    room = tempfile.mkdtemp(prefix="kplugin-")
    try:
        # the interface is compiled apart: the app already has it, so it must not go into the plugin
        api, own = os.path.join(room, "api"), os.path.join(room, "own")
        interface = [os.path.join(MOD, "cat", "kitsune", "tube", name) for name in ("Plugin.java", "Host.java")]
        javac = ["javac", "-nowarn", "-encoding", "utf-8", "--release", "11"]
        subprocess.check_call(javac + ["-cp", sdk.android_jar, "-d", api] + interface)
        sources = glob.glob(os.path.join(folder, "**", "*.java"), recursive=True)
        subprocess.check_call(javac + ["-cp", sdk.android_jar + os.pathsep + api, "-d", own] + sources)
        classes = glob.glob(os.path.join(own, "**", "*.class"), recursive=True)
        subprocess.check_call(list(sdk.d8) + ["--release", "--min-api", "26", "--lib", sdk.android_jar,
                                              "--classpath", api, "--output", room] + classes)
        result = os.path.join(out, manifest["id"] + ".kplugin")
        with zipfile.ZipFile(result, "w", zipfile.ZIP_DEFLATED) as plugin:
            plugin.write(os.path.join(folder, "plugin.json"), "plugin.json")
            plugin.write(os.path.join(room, "classes.dex"), "classes.dex")
        print("built " + result)
    finally:
        shutil.rmtree(room, ignore_errors=True)


if __name__ == "__main__":
    main()

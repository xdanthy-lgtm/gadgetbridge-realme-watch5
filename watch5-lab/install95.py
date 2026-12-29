# SPDX-License-Identifier: AGPL-3.0-or-later
"""Build with the existing local debug key. Only --install accesses the authorized Pixel."""
import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = "nodomain.freeyourgadget.gadgetbridge.watchlab"
VERSION = "2026.12.0-watch5-v9.5"
CODE = "269"


def run(*args):
    p = subprocess.run([str(a) for a in args], cwd=ROOT, stdout=subprocess.PIPE,
                       stderr=subprocess.STDOUT, encoding="utf-8", errors="replace")
    if p.returncode:
        raise RuntimeError(f"Falló {Path(args[0]).name} (salida {p.returncode})")
    return p.stdout.strip()


def sdk_tools():
    candidates = [os.getenv("ANDROID_HOME"), os.getenv("ANDROID_SDK_ROOT")]
    local = ROOT / "local.properties"
    if local.is_file():
        for line in local.read_text(encoding="utf-8").splitlines():
            if line.startswith("sdk.dir="):
                candidates.insert(0, line[8:].replace(r"\:", ":").replace("\\\\", "\\"))
    candidates += [Path.home() / "AppData/Local/Android/Sdk", Path.home() / "Android/Sdk",
                   Path.home() / "Library/Android/sdk"]
    for sdk in filter(None, candidates):
        for tools in sorted((Path(sdk) / "build-tools").glob("*"), reverse=True):
            aapt = tools / ("aapt.exe" if os.name == "nt" else "aapt")
            signer = tools / ("apksigner.bat" if os.name == "nt" else "apksigner")
            if aapt.is_file() and signer.is_file():
                return aapt, signer
    raise RuntimeError("No se encontraron aapt y apksigner en el SDK local")


def build():
    home = Path(os.getenv("ANDROID_USER_HOME") or Path.home() / ".android")
    if not (home / "debug.keystore").is_file():
        raise RuntimeError("No se encontró la clave local existente. No se creó otra")
    wrapper = ["gradlew.bat"] if os.name == "nt" else ["bash", "gradlew"]
    run(*wrapper, ":app:assembleMainlineDebug")
    output = ROOT / "app/build/outputs/apk/mainline/debug"
    apks = list(output.glob("*.apk"))
    if len(apks) != 1:
        raise RuntimeError("Se esperaba un solo APK mainlineDebug")
    return apks[0]


def signature(signer, path):
    info = run(signer, "verify", "--print-certs", path)
    # Build Tools 37 labels the signer "V2 Signer:" instead of "Signer #1".
    # Reject partial results if any signer has an unrecognized digest line.
    lines = [line for line in info.splitlines() if "certificate SHA-256 digest:" in line]
    pattern = re.compile(r"(?:Signer #\d+|V2 Signer:) certificate SHA-256 digest: ([0-9a-fA-F]{64})")
    matches = [pattern.fullmatch(line) for line in lines]
    if not matches or not all(matches):
        raise RuntimeError("Certificado no verificable")
    return {match.group(1).lower() for match in matches}


def install(apk, version=VERSION, code=CODE):
    aapt, signer = sdk_tools()
    badging = run(aapt, "dump", "badging", apk)
    expected = f"package: name='{PACKAGE}' versionCode='{code}' versionName='{version}'"
    if not badging.startswith(expected):
        raise RuntimeError("Paquete o compilación inesperados")
    signed = signature(signer, apk)
    adb = shutil.which("adb") or str(aapt.parents[2] / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb"))
    devices = [line.split() for line in run(adb, "devices").splitlines()
               if line and not line.startswith(("List of devices", "*"))]
    if len(devices) != 1 or devices[0][1:] != ["device"]:
        raise RuntimeError("Se requiere únicamente el Pixel ya autorizado")
    target = [adb, "-s", devices[0][0]]
    if run(*target, "shell", "getprop", "ro.product.model") != "Pixel 9 Pro XL":
        raise RuntimeError("Modelo diferente")
    base = run(*target, "shell", "pm", "path", PACKAGE)
    paths = [s[8:] for s in base.splitlines() if s.startswith("package:/") and s.endswith("/base.apk")]
    if len(paths) != 1:
        raise RuntimeError("No se identificó el APK instalado")
    with tempfile.TemporaryDirectory() as tmp:
        original = Path(tmp) / "base.apk"
        run(*target, "pull", paths[0], original)
        if signature(signer, original) != signed:
            raise RuntimeError("Firma diferente. Se conserva la instalación")
    # Android independently enforces package, signature and downgrade checks.
    if "Success" not in run(*target, "install", "-r", apk).splitlines():
        raise RuntimeError("Android no confirmó la actualización")
    state = run(*target, "shell", "dumpsys", "package", PACKAGE)
    if not re.search(rf"\bversionCode={re.escape(code)}\b", state) or not re.search(
            r"(?m)^\s*versionName=" + re.escape(version) + r"\s*$", state):
        raise RuntimeError("Instalación enviada. Versión pendiente de verificar")
    print(f"{code} instalada | firma coincidente")


def main(version=VERSION, code=CODE):
    parser = argparse.ArgumentParser()
    parser.add_argument("--install", action="store_true")
    args = parser.parse_args()
    try:
        artifact = build()
        if args.install:
            install(artifact, version, code)
        else:
            print(artifact)
    except (OSError, RuntimeError) as error:
        sys.exit(str(error))


if __name__ == "__main__":
    main()

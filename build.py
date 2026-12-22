#!/usr/bin/env python3
"""
Zero-Gradle standalone build script for HomeView.
Produces two APK variants:
  - homeview-standard.apk : Full wall-panel Launcher (CATEGORY_HOME + DreamService)
  - homeview-app.apk      : App-only variant without CATEGORY_HOME (for locked intercom firmwares)

Environment variables (optional):
  JAVA_HOME           : Path to JDK 8/11/17/21
  ANDROID_HOME        : Path to Android SDK (needs platforms/android-29 & build-tools)
  HOMEVIEW_SIGN_KEY   : Path to PEM private key (if unset, auto-generates local dev key in .signing/)
  HOMEVIEW_SIGN_CERT  : Path to DER/PEM X.509 certificate
"""
import glob
import os
import shutil
import subprocess
import sys
import zipfile

PROJ = os.path.dirname(os.path.abspath(__file__))
VERSION_CODE = "100"
VERSION_NAME = "1.0.0"

BUILD_DIR = os.path.join(PROJ, "build")
DIST_DIR = os.path.join(PROJ, "dist")
RES_DIR = os.path.join(PROJ, "app", "src", "main", "res")
ASSETS_DIR = os.path.join(PROJ, "app", "src", "main", "assets")
SRC_DIR = os.path.join(PROJ, "app", "src", "main", "java")


def find_java_home():
    candidates = [
        os.environ.get("JAVA_HOME", ""),
        os.path.join(PROJ, "toolchain", "jdk", "Contents", "Home"),
        os.path.join(PROJ, "toolchain", "jdk"),
    ]
    for c in candidates:
        if c and os.path.isfile(os.path.join(c, "bin", "javac")):
            return c
    javac = shutil.which("javac")
    if javac:
        return os.path.dirname(os.path.dirname(os.path.realpath(javac)))
    sys.exit("Error: javac not found. Set JAVA_HOME or run ./setup_toolchain.sh")


def find_android_sdk():
    candidates = [
        os.environ.get("ANDROID_HOME", ""),
        os.environ.get("ANDROID_SDK_ROOT", ""),
        os.path.join(PROJ, "toolchain", "android-sdk"),
        os.path.expanduser("~/Library/Android/sdk"),
        os.path.expanduser("~/Android/Sdk"),
    ]
    for c in candidates:
        if c and os.path.isdir(os.path.join(c, "platforms")) and os.path.isdir(os.path.join(c, "build-tools")):
            return c
    sys.exit("Error: Android SDK not found. Set ANDROID_HOME or run ./setup_toolchain.sh")


def find_platform_jar(sdk):
    preferred = os.path.join(sdk, "platforms", "android-29", "android.jar")
    if os.path.isfile(preferred):
        return preferred
    jars = sorted(glob.glob(os.path.join(sdk, "platforms", "android-*", "android.jar")))
    if jars:
        return jars[-1]
    sys.exit(f"Error: no android.jar found in {sdk}/platforms")


def find_build_tools(sdk):
    dirs = sorted(glob.glob(os.path.join(sdk, "build-tools", "*")))
    for d in reversed(dirs):
        if os.path.isfile(os.path.join(d, "aapt2")) and os.path.isfile(os.path.join(d, "d8")):
            return d
    sys.exit(f"Error: no valid build-tools found in {sdk}/build-tools")


JAVA_HOME = find_java_home()
JAVAC = os.path.join(JAVA_HOME, "bin", "javac")
SDK = find_android_sdk()
ANDROID_JAR = find_platform_jar(SDK)
BT = find_build_tools(SDK)
AAPT2 = os.path.join(BT, "aapt2")
D8 = os.path.join(BT, "d8")
ZIPALIGN = os.path.join(BT, "zipalign")
APKSIGNER = os.path.join(BT, "apksigner")

ENV = os.environ.copy()
ENV["JAVA_HOME"] = JAVA_HOME
ENV["PATH"] = os.path.join(JAVA_HOME, "bin") + os.pathsep + ENV.get("PATH", "")


def run(cmd, **kwargs):
    print("+", " ".join(cmd))
    subprocess.run(cmd, check=True, env=ENV, **kwargs)


def ensure_signing_material():
    key_in = os.environ.get("HOMEVIEW_SIGN_KEY", "")
    cert_in = os.environ.get("HOMEVIEW_SIGN_CERT", "")
    if not key_in or not cert_in:
        sign_dir = os.path.join(PROJ, ".signing")
        os.makedirs(sign_dir, exist_ok=True)
        key_in = os.path.join(sign_dir, "homeview-key.pem")
        cert_in = os.path.join(sign_dir, "homeview-cert.pem")
        if not os.path.isfile(key_in) or not os.path.isfile(cert_in):
            print("Generating local signing keypair in .signing/ (excluded from git)...")
            run([
                "openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes",
                "-keyout", key_in, "-out", cert_in, "-days", "3650",
                "-subj", "/CN=HomeView/O=HomeView Open Source",
            ])

    key_pk8 = os.path.join(BUILD_DIR, "signing_key.pk8")
    cert_pem = os.path.join(BUILD_DIR, "signing_cert.pem")
    run(["openssl", "pkcs8", "-topk8", "-inform", "PEM", "-outform", "DER", "-in", key_in, "-out", key_pk8, "-nocrypt"])
    with open(cert_in, "rb") as f:
        head = f.read(32)
    if b"BEGIN CERTIFICATE" in head:
        shutil.copyfile(cert_in, cert_pem)
    else:
        run(["openssl", "x509", "-inform", "DER", "-in", cert_in, "-out", cert_pem])
    return key_pk8, cert_pem


def compile_dex():
    classes_dir = os.path.join(BUILD_DIR, "classes")
    dex_dir = os.path.join(BUILD_DIR, "dex")
    os.makedirs(classes_dir, exist_ok=True)
    os.makedirs(dex_dir, exist_ok=True)

    java_files = []
    for root, _, files in os.walk(SRC_DIR):
        for fn in sorted(files):
            if fn.endswith(".java"):
                java_files.append(os.path.join(root, fn))

    print(f"Compiling {len(java_files)} Java source files...")
    run([
        JAVAC,
        "-source", "8",
        "-target", "8",
        "-encoding", "UTF-8",
        "-Xlint:deprecation",
        "-cp", ANDROID_JAR,
        "-d", classes_dir,
        *java_files,
    ])

    class_files = []
    for root, _, files in os.walk(classes_dir):
        for fn in sorted(files):
            if fn.endswith(".class"):
                class_files.append(os.path.join(root, fn))

    print(f"Dexing {len(class_files)} class files with d8 (min-api 26)...")
    run([
        D8,
        "--min-api", "26",
        "--release",
        "--lib", ANDROID_JAR,
        "--output", dex_dir,
        *class_files,
    ])
    return os.path.join(dex_dir, "classes.dex")


def package_variant(out_name: str, manifest_path: str, version_name: str, dex_path: str, key_pk8: str, cert_pem: str):
    vdir = os.path.join(BUILD_DIR, out_name)
    res_dir = os.path.join(vdir, "res", "drawable")
    os.makedirs(res_dir, exist_ok=True)
    shutil.copyfile(os.path.join(RES_DIR, "drawable", "ic_launcher.png"), os.path.join(res_dir, "ic_launcher.png"))

    flat_zip = os.path.join(vdir, "res.zip")
    run([AAPT2, "compile", "--dir", os.path.join(vdir, "res"), "-o", flat_zip])

    unsigned_apk = os.path.join(vdir, "unsigned.apk")
    run([
        AAPT2, "link",
        "-I", ANDROID_JAR,
        "--manifest", manifest_path,
        "-A", ASSETS_DIR,
        "--min-sdk-version", "26",
        "--target-sdk-version", "29",
        "--version-code", VERSION_CODE,
        "--version-name", version_name,
        "--replace-version",
        "-o", unsigned_apk,
        flat_zip,
    ])

    with zipfile.ZipFile(unsigned_apk, "a", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.write(dex_path, "classes.dex")

    aligned_apk = os.path.join(vdir, "aligned.apk")
    run([ZIPALIGN, "-f", "-p", "4", unsigned_apk, aligned_apk])

    os.makedirs(DIST_DIR, exist_ok=True)
    final_apk = os.path.join(DIST_DIR, f"{out_name}.apk")
    run([
        APKSIGNER, "sign",
        "--key", key_pk8,
        "--cert", cert_pem,
        "--v1-signing-enabled", "true",
        "--v2-signing-enabled", "true",
        "--out", final_apk,
        aligned_apk,
    ])
    run([APKSIGNER, "verify", "--verbose", final_apk])
    print(f"Built & verified: {final_apk} ({os.path.getsize(final_apk):,} bytes)")
    return final_apk


def main():
    if os.path.exists(BUILD_DIR):
        shutil.rmtree(BUILD_DIR)
    os.makedirs(BUILD_DIR, exist_ok=True)

    key_pk8, cert_pem = ensure_signing_material()
    dex_path = compile_dex()

    std_apk = package_variant(
        "homeview-standard",
        os.path.join(PROJ, "app", "src", "main", "AndroidManifest.xml"),
        VERSION_NAME,
        dex_path,
        key_pk8,
        cert_pem,
    )
    app_apk = package_variant(
        "homeview-app",
        os.path.join(PROJ, "app", "src", "main", "AndroidManifest-app.xml"),
        f"{VERSION_NAME}-app",
        dex_path,
        key_pk8,
        cert_pem,
    )
    print("\n=== BUILD SUCCESS ===")
    print("Standard APK:", std_apk)
    print("App-only APK:", app_apk)


if __name__ == "__main__":
    main()

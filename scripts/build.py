"""Build the standalone Android client with the JDK and Android SDK only."""
import argparse
import hashlib
import os
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
APP = Path("app/src/main")
PKG = "io.github.ive52.jingyu"
SUFFIX = ".exe" if os.name == "nt" else ""


def run(*args, **options):
    subprocess.run([str(arg) for arg in args], check=True, **options)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--release", action="store_true", help="Require an external signing key")
    release = parser.parse_args().release
    os.chdir(ROOT)
    sdk = Path(os.environ["ANDROID_HOME"])
    jar = sdk / "platforms/android-34/android.jar"
    tools = sdk / "build-tools/34.0.0"
    bin_dir = Path(os.environ["JAVA_HOME"]) / "bin"
    java, javac, keytool = [bin_dir / (name + SUFFIX) for name in ("java", "javac", "keytool")]
    aapt, align = [tools / (name + SUFFIX) for name in ("aapt2", "zipalign")]
    signer = tools / "lib/apksigner.jar"
    version = ET.parse(APP / "AndroidManifest.xml").getroot().get(
        "{http://schemas.android.com/apk/res/android}versionName")
    target = Path("dist") / ("Jingyu-Android-" + version + ("" if release else "-debug") + ".apk")
    target.parent.mkdir(exist_ok=True)
    if release:
        keystore = Path(os.environ["JINGYU_KEYSTORE"]).expanduser().resolve()
        if not keystore.is_file() or ROOT in keystore.parents or not os.environ.get("JINGYU_STORE_PASS"):
            raise SystemExit("Set an external JINGYU_KEYSTORE and JINGYU_STORE_PASS.")
    else:
        keystore = Path.home() / ".jingyu-android/debug.p12"
        keystore.parent.mkdir(parents=True, exist_ok=True)
        if not keystore.exists():
            run(keytool, "-genkeypair", "-keystore", keystore, "-storetype", "PKCS12",
                "-alias", "jingyu", "-keyalg", "RSA", "-keysize", 2048,
                "-validity", 10000, "-storepass", "android", "-dname", "CN=Local Debug")
    build = Path("build")
    build.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=build) as work:
        temp = Path(work).relative_to(ROOT) if Path(work).is_absolute() else Path(work)
        classes, generated, dex, tests = [temp / name for name in ("classes", "generated", "dex", "tests")]
        for directory in (classes, generated, dex, tests):
            directory.mkdir()
        sources = APP / "java" / PKG.replace(".", "/")
        run(javac, "--release", 8, "-encoding", "UTF-8", "-d", tests,
            sources / "ContextPolicy.java", "tests/ContextPolicyTest.java")
        run(java, "-cp", tests, PKG + ".ContextPolicyTest")
        run(aapt, "compile", "--dir", APP / "res", "-o", temp / "resources.zip")
        resources = temp / "resources.apk"
        run(aapt, "link", "-I", jar, "--manifest", APP / "AndroidManifest.xml", "--java", generated,
            "-A", APP / "assets", "-o", resources, temp / "resources.zip")
        run(javac, "--release", 8, "-encoding", "UTF-8", "-cp", jar, "-d", classes,
            *sorted(sources.glob("*.java")), *sorted(generated.rglob("*.java")))
        run(java, "-cp", tools / "lib/d8.jar", "com.android.tools.r8.D8", "--lib", jar,
            "--min-api", 26, "--output", dex, *sorted(classes.rglob("*.class")))
        # Write consistent local and central headers, preserving stored Android resources.
        unsigned = temp / "unsigned.apk"
        with zipfile.ZipFile(resources) as source, zipfile.ZipFile(unsigned, "w") as archive:
            for item in source.infolist():
                entry = zipfile.ZipInfo(item.filename)
                entry.compress_type = item.compress_type
                archive.writestr(entry, source.read(item))
            for file in sorted(dex.glob("classes*.dex")):
                archive.writestr(zipfile.ZipInfo(file.name), file.read_bytes(), zipfile.ZIP_DEFLATED)
        aligned, signed = temp / "aligned.apk", temp / "signed.apk"
        run(align, "-f", 4, unsigned, aligned)
        password = "env:JINGYU_STORE_PASS" if release else "pass:android"
        run(java, "-jar", signer, "sign", "--ks", keystore, "--ks-key-alias", "jingyu",
            "--ks-pass", password, "--out", signed, aligned)
        run(java, "-jar", signer, "verify", "--verbose", "--print-certs", signed)
        run(align, "-c", 4, signed)
        os.replace(signed, target)
        if os.environ.get("JINGYU_AUDIT_CLASSES"):
            shutil.copytree(classes, build / "classes", dirs_exist_ok=True)
    digest = hashlib.sha256(target.read_bytes()).hexdigest()
    target.with_suffix(".apk.sha256").write_text(digest + "  " + target.name + "\n", encoding="ascii")
    print(target, digest)


if __name__ == "__main__":
    main()

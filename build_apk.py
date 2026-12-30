"""Make the Android app from index.html.  Run:  python3 build_apk.py

Needs a JDK, Android build-tools and platform in TOOLS. android/signing.p12 and its password file sign the app:
keep both, because phones accept an update only if it is signed with the same key.
"""
import os
import secrets
import subprocess
import tempfile
import time
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
APP = ROOT / "android"
OUT = ROOT / "tabu.apk"
TOOLS = Path(os.environ.get("ANDROID_BUILD", Path.home() / ".local/share/android-build"))
JAVA = next(TOOLS.glob("dl/jdk/*/bin"))
SDK = TOOLS / "dl/bt/android-15"
PLATFORM = TOOLS / "dl/pf/android-35/android.jar"
KEY, PASSWORD = APP / "signing.p12", APP / "signing-password.txt"
MIN_SDK, TARGET_SDK = "27", "34"


def run(*command):
    env = {**os.environ, "JAVA_HOME": str(JAVA.parent), "PATH": f"{JAVA}:{os.environ['PATH']}"}
    subprocess.run([str(c) for c in command], check=True, env=env)


def signing_key():
    if not KEY.exists():
        PASSWORD.write_text(secrets.token_urlsafe(24))
        PASSWORD.chmod(0o600)
        run(JAVA / "keytool", "-genkeypair", "-keystore", KEY, "-storetype", "PKCS12", "-storepass:file", PASSWORD, "-alias", "app",
            "-keyalg", "RSA", "-keysize", "3072", "-validity", "18250", "-dname", "CN=Tabu")
        KEY.chmod(0o600)


def main():
    signing_key()
    version = int(time.time() // 60)  # always grows, so a newer build installs over an older one
    with tempfile.TemporaryDirectory() as folder:
        work = Path(folder)
        (work / "assets").mkdir()
        (work / "assets/index.html").write_bytes((ROOT / "index.html").read_bytes())
        run(SDK / "aapt2", "compile", "--dir", APP / "res", "-o", work / "res.zip")
        run(SDK / "aapt2", "link", "-I", PLATFORM, "--manifest", APP / "AndroidManifest.xml", "-A", work / "assets", "--java", work / "gen",
            "--min-sdk-version", MIN_SDK, "--target-sdk-version", TARGET_SDK, "--version-code", version,
            "--version-name", time.strftime("%Y.%m.%d"), "-o", work / "app.apk", work / "res.zip")
        run(JAVA / "javac", "--release", "11", "-cp", PLATFORM, "-d", work / "classes", *(APP / "src").glob("*.java"), *(work / "gen").rglob("*.java"))
        run(SDK / "d8", "--release", "--lib", PLATFORM, "--min-api", MIN_SDK, "--output", work, *(work / "classes").rglob("*.class"))
        with zipfile.ZipFile(work / "app.apk", "a", zipfile.ZIP_DEFLATED) as apk:
            apk.write(work / "classes.dex", "classes.dex")
        run(SDK / "zipalign", "-f", "4", work / "app.apk", work / "aligned.apk")
        run(SDK / "apksigner", "sign", "--ks", KEY, "--ks-pass", f"file:{PASSWORD}", "--v4-signing-enabled", "false",
            "--out", OUT, work / "aligned.apk")
    print(f"{OUT.name}: {OUT.stat().st_size / 1e6:.1f} MB, version {version}")


if __name__ == "__main__":
    main()

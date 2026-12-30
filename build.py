"""Build a local Android APK. No Gradle, no signing keys bundled."""
import hashlib
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import sys
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parent
os.chdir(ROOT)
SDK = Path(os.environ.get("SUITING_SDK", ROOT.parent / "tmp/yue-sdk"))
TOOLS = Path(os.environ.get("SUITING_TOOLS", SDK / "build/android-15"))
ANDROID = Path(os.environ.get("ANDROID_JAR", SDK / "platform/android-35/android.jar"))
BIN = Path(os.environ.get("JAVA_HOME", r"C:\Program Files\JetBrains\PyCharm Community Edition 2025.1.3.1\jbr")) / "bin"
LIBS = {
    "com/squareup/okhttp3/okhttp/4.12.0/okhttp-4.12.0.jar": "b1050081b14bb7a3a7e55a4d3ef01b5dcfabc453b4573a4fc019767191d5f4e0",
    "com/squareup/okio/okio-jvm/3.6.0/okio-jvm-3.6.0.jar": "67543f0736fc422ae927ed0e504b98bc5e269fda0d3500579337cb713da28412",
    "org/jetbrains/kotlin/kotlin-stdlib/1.9.10/kotlin-stdlib-1.9.10.jar": "55e989c512b80907799f854309f3bc7782c5b3d13932442d0379d5c472711504",
    "org/jetbrains/annotations/13.0/annotations-13.0.jar": "ace2a10dc8e2d5fd34925ecac03e4988b2c0f851650c94b8cef49ba1bd111478",
    "org/json/json/20250517/json-20250517.jar": "3ea61b2a06e31edf1c91134fe9106b0ebb16628be169f3db75bc7a2b06b45796",
}
def run(*args):
    subprocess.run(list(map(str, args)), check=True)

def digest(file):
    return hashlib.sha256(file.read_bytes()).hexdigest()

def dependencies():
    Path("deps").mkdir(exist_ok=True)
    files = []
    for path, sha in LIBS.items():
        file = Path("deps") / Path(path).name
        if not file.exists():
            urllib.request.urlretrieve("https://repo.maven.apache.org/maven2/" + path, file)
        if digest(file) != sha:
            raise ValueError("Unexpected digest: " + str(file))
        files.append(file)
    return files

def build():
    *libs, json_test = dependencies()
    for name in ["build", "dist", ".signing"]:
        Path(name).mkdir(exist_ok=True)
    work = Path("build")
    cls = work / "classes"
    cls.mkdir(exist_ok=True)
    for old in cls.rglob("*.class"):
        old.unlink()
    java, javac = BIN/"java.exe", BIN/"javac.exe"
    aapt = TOOLS/"aapt2.exe"
    def compile_files(output, cp, *files):
        run(javac, "-encoding", "UTF-8", "--release", "8", "-Xlint:-options", "-cp", os.pathsep.join(map(str, cp)), "-d", output, *files)
    if "test" in sys.argv:
        tests = work/"jvm"
        tests.mkdir(exist_ok=True)
        compile_files(tests, [*libs,json_test], "android/Stream.java", "android/Cloud.java", "android/Listening.java", "tests/StreamTest.java", "tests/ListeningTest.java")
        run(java, "-ea", "-Dfile.encoding=UTF-8", "-cp", os.pathsep.join(map(str, [tests,*libs,json_test])), "cn.bailong.suiting.StreamTest")
        return
    run(aapt, "compile", "--dir", "android/res", "-o", work/"res.zip")
    run(aapt, "link", "-o", work/"base.apk", "--manifest", "android/AndroidManifest.xml", "--min-sdk-version", "29",
        "--target-sdk-version", "34", "-I", ANDROID, "--java", work, "-A", "web", work/"res.zip")
    compile_files(cls, [ANDROID,*libs], *Path("android").glob("*.java"), work/"cn/bailong/suiting/R.java")
    run(java, "-cp", TOOLS/"lib/d8.jar", "com.android.tools.r8.D8", "--release", "--min-api", "29",
        "--lib", ANDROID, "--output", work/"code.zip", *sorted(cls.rglob("*.class")), *libs)
    with zipfile.ZipFile(work/"base.apk", "a") as apk, zipfile.ZipFile(work/"code.zip") as dex:
        for name in dex.namelist():
            if name.endswith(".dex"):
                apk.writestr(name, dex.read(name), zipfile.ZIP_DEFLATED)
        with zipfile.ZipFile(libs[0]) as http:
            for name in http.namelist():
                if name.endswith(".gz"):
                    apk.writestr(name,http.read(name))
    run(TOOLS/"zipalign.exe", "-f", "4", work/"base.apk", work/"aligned.apk")
    pw, ks = Path(".signing/password.txt"), Path(".signing/release.p12")
    if not ks.exists():
        if not pw.exists():
            pw.write_text(secrets.token_hex(32), encoding="ascii")
        run(BIN/"keytool.exe", "-genkeypair", "-keystore", ks, "-storetype", "PKCS12", "-storepass:file", pw, "-alias", "suiting",
            "-keyalg", "RSA", "-keysize", "3072", "-validity", "10000", "-dname", "CN=SuiTing personal edition")
    out = Path("dist/SuiTing-1.3.1.apk")
    signer = [java, "-jar", TOOLS/"lib/apksigner.jar"]
    run(*signer, "sign", "--ks", ks, "--ks-pass", "file:"+str(pw), "--v4-signing-enabled", "false", "--out", out, work/"aligned.apk")
    run(*signer, "verify", "--verbose", "--print-certs", out)
    run(TOOLS/"zipalign.exe", "-c", "4", out)
    with zipfile.ZipFile(out) as apk:
        assert apk.testzip() is None and "classes.dex" in apk.namelist()
        assert not any(n.endswith((".p12", ".txt", ".jar")) for n in apk.namelist())
        for f in Path("web").iterdir():
            assert apk.read("assets/"+f.name) == f.read_bytes()
    out.with_suffix(".sha256").write_text(digest(out)+"  "+out.name+"\n",encoding="ascii")
    print(out, out.stat().st_size, digest(out))
if __name__ == "__main__":
    build()

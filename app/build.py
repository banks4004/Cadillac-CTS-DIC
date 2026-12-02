# Builds ctsdic.apk straight from the Android SDK build-tools: no Gradle, no downloads.
#   python app/build.py                 the 3D car: "Cadillac CTS (2003)" by 3DDomino (cars/cts2003, CC BY 4.0)
#   python app/build.py --car <name>    another car from cars/ (any folder with a car.bin and a CREDITS.txt)
#   python app/build.py --release       signed with your own release key instead of the debug key
# Steps: aapt2 link (manifest only, the UI is built in code) -> javac -> d8 -> insert classes.dex
# -> zipalign -> apksigner. The result is sideloaded onto the head unit; see README.md.
#
# A release build is signed with the keystore in CTSDIC_KEYSTORE (default ~/.android/ctsdic-release.jks,
# key alias "ctsdic"), its password read from the file beside it with ".pass" added, or from the
# CTSDIC_KEY_PASS environment variable. Keep both out of the repo, and back them up: an update must be
# signed with the same key, or Android refuses to install it over the old one.
import os
import glob
import time
import shutil
import subprocess
import sys
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "build")
SDK = os.path.join(os.path.expanduser("~"), "AppData", "Local", "Android", "Sdk")
BUILD_TOOLS = os.path.join(SDK, "build-tools", "31.0.0")
ANDROID_JAR = os.path.join(SDK, "platforms", "android-31", "android.jar")
RELEASE = "--release" in sys.argv
if RELEASE:
    KEYSTORE = os.environ.get("CTSDIC_KEYSTORE") or os.path.join(
        os.path.expanduser("~"), ".android", "ctsdic-release.jks")
    KEY_ALIAS = "ctsdic"
    # apksigner reads the password itself, so it never appears on a command line.
    if os.path.isfile(KEYSTORE + ".pass"):
        KEY_PASS = "file:" + KEYSTORE + ".pass"
    elif os.environ.get("CTSDIC_KEY_PASS"):
        KEY_PASS = "env:CTSDIC_KEY_PASS"
    else:
        sys.exit("--release: no password for " + KEYSTORE + " (a .pass file beside it, or CTSDIC_KEY_PASS)")
else:
    # The SDK's debug key, whose password is always "android".
    KEYSTORE = os.path.join(os.path.expanduser("~"), ".android", "debug.keystore")
    KEY_ALIAS = "androiddebugkey"
    KEY_PASS = "pass:android"
MIN_SDK, TARGET_SDK = "26", "29"
APK = os.path.join(OUT, "ctsdic.apk")
# The 3D car: one folder of cars/ (car.bin, its textures and CREDITS.txt, which Settings, About shows). Every
# car is the same format, so any of them drops in.
CAR = sys.argv[sys.argv.index("--car") + 1] if "--car" in sys.argv else "cts2003"
CAR_DIR = os.path.join(HERE, "..", "cars", CAR)
if not os.path.isfile(os.path.join(CAR_DIR, "car.bin")):
    sys.exit("no car " + CAR + ": " + os.path.normpath(CAR_DIR) + " has no car.bin")


def tool(name):
    for ext in (".exe", ".bat", ""):
        path = os.path.join(BUILD_TOOLS, name + ext)
        if os.path.exists(path):
            return path
    sys.exit("missing build tool: " + name)


def java_tool(jar, main_class):
    """d8 and apksigner ship .bat wrappers that pass -Djava.ext.dirs, which JDK 9+ refuses.
    Running the jar directly sidesteps that and works on any JDK."""
    path = os.path.join(BUILD_TOOLS, "lib", jar)
    if not os.path.exists(path):
        sys.exit("missing jar: " + path)
    return ["java", "-cp", path, main_class]


def run(args, what):
    print("  " + what)
    done = subprocess.run(args, capture_output=True, text=True)
    if done.returncode != 0:
        print(done.stdout)
        print(done.stderr)
        sys.exit(what + " failed")
    return done


for path in (BUILD_TOOLS, ANDROID_JAR, KEYSTORE):
    if not os.path.exists(path):
        sys.exit("not found: " + path)

shutil.rmtree(OUT, ignore_errors=True)
os.makedirs(os.path.join(OUT, "classes"))
os.makedirs(os.path.join(OUT, "dex"))

print("building ctsdic.apk" + (" (release)" if RELEASE else ""))

# 1. Resources. Views are all built in code, so res/ holds only what the manifest must reference
# (the launcher icon, colors and the USB device filter). aapt2 compiles it, then link generates R.java for the ids.
unsigned = os.path.join(OUT, "unsigned.apk")
res_dir = os.path.join(HERE, "res")
link = [tool("aapt2"), "link",
        "--manifest", os.path.join(HERE, "AndroidManifest.xml"),
        "-I", ANDROID_JAR,
        "--min-sdk-version", MIN_SDK,
        "--target-sdk-version", TARGET_SDK,
        "--java", os.path.join(OUT, "gen"),
        "-o", unsigned]
# assets: the 3D car (its folder of ../cars) and the app's own (assets/, if any), both packed at the APK's
# assets/ root
for assets_dir in (CAR_DIR, os.path.join(HERE, "assets")):
    if os.path.isdir(assets_dir):
        link += ["-A", assets_dir]
if os.path.isdir(res_dir):
    compiled = os.path.join(OUT, "res.zip")
    run([tool("aapt2"), "compile", "--dir", res_dir, "-o", compiled], "aapt2 compile")
    link.append(compiled)
os.makedirs(os.path.join(OUT, "gen"), exist_ok=True)
run(link, "aapt2 link")

# 1b. A build stamp, so the app can say which build it is rather than leaving us guessing. Generated beside
# R.java, so building leaves the sources untouched.
stamp = time.strftime("%Y-%m-%d %H:%M")
lines = [
    "package io.github.banks4004.ctsdic;",
    "",
    "/** Written by build.py on every build; never edit by hand. */",
    "public final class BuildInfo {",
    '    public static final String STAMP = "%s";' % stamp,
    "",
    "    private BuildInfo() {",
    "    }",
    "}",
]
eol = chr(10)
stamp_dir = os.path.join(OUT, "gen", "io", "github", "banks4004", "ctsdic")
os.makedirs(stamp_dir, exist_ok=True)
with open(os.path.join(stamp_dir, "BuildInfo.java"), "w", encoding="utf-8") as f:
    f.write(eol.join(lines) + eol)
print("  stamp " + stamp)

# 1c. Class 2: app/class2.json (the one source of truth for what the bus's bytes mean) becomes
# Class2Table.java beside R.java, after checking the table and every name the code looks up in it.
sys.path.insert(0, HERE)
import class2_tables  # noqa: E402

print("  class2.json")
try:
    class2_tables.build(os.path.join(OUT, "gen"), os.path.join(HERE, "src"))
except class2_tables.TableError as e:
    sys.exit("class2.json: " + str(e))

# 2. Java -> class files. --release 8 keeps d8 happy whatever JDK is installed.
sources = (glob.glob(os.path.join(HERE, "src", "**", "*.java"), recursive=True)
           + glob.glob(os.path.join(OUT, "gen", "**", "*.java"), recursive=True))
run(["javac", "--release", "8", "-nowarn",
     "-classpath", ANDROID_JAR,
     "-d", os.path.join(OUT, "classes")] + sources, "javac (%d files)" % len(sources))

# 3. class files -> classes.dex. They go to d8 as one jar: listed one by one they outgrow Windows'
# command-line limit.
classes_jar = os.path.join(OUT, "classes.jar")
classes_dir = os.path.join(OUT, "classes")
with zipfile.ZipFile(classes_jar, "w") as jar:
    for path in glob.glob(os.path.join(classes_dir, "**", "*.class"), recursive=True):
        jar.write(path, os.path.relpath(path, classes_dir).replace(os.sep, "/"))
run(java_tool("d8.jar", "com.android.tools.r8.D8") + ["--release", "--lib", ANDROID_JAR, "--min-api", MIN_SDK,
     "--output", os.path.join(OUT, "dex"), classes_jar], "d8")

# 4. Put the dex inside the APK. aapt2 has no option for this, so write it in directly.
print("  add classes.dex")
with zipfile.ZipFile(unsigned, "a", zipfile.ZIP_DEFLATED) as apk:
    apk.write(os.path.join(OUT, "dex", "classes.dex"), "classes.dex")

# 5. Align, then sign: the debug key, or with --release your own.
aligned = os.path.join(OUT, "aligned.apk")
run([tool("zipalign"), "-f", "-p", "4", unsigned, aligned], "zipalign")
run(java_tool("apksigner.jar", "com.android.apksigner.ApkSignerTool") + ["sign",
     "--ks", KEYSTORE, "--ks-pass", KEY_PASS, "--ks-key-alias", KEY_ALIAS,   # the key's password is the same
     "--out", APK, aligned], "apksigner" + (" (release key)" if RELEASE else ""))

print("\nwrote %s (%.0f kB)" % (APK, os.path.getsize(APK) / 1024))

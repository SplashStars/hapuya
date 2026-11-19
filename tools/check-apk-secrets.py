"""Gate 2: no provider keys or credentials inside the APK.

Opens the APK (a zip), reads every file in it (code, resources, assets, native
libraries) and looks for text shaped like an API key, token or private key.
Usage: python tools/check-apk-secrets.py app/build/outputs/apk/dev/debug/app-dev-debug.apk
Exits 1 and lists the findings if anything matches.
"""
import re
import sys
import zipfile

PATTERNS = {
    "Anthropic key": rb"sk-ant-[A-Za-z0-9_\-]{20,}",
    "OpenAI key": rb"sk-(?:proj-)?[A-Za-z0-9]{32,}",
    "Google API key": rb"AIza[0-9A-Za-z_\-]{35}",
    "Hugging Face token": rb"hf_[A-Za-z0-9]{30,}",
    "GitHub token": rb"gh[pousr]_[A-Za-z0-9]{36,}",
    "AWS access key": rb"AKIA[0-9A-Z]{16}",
    "Slack token": rb"xox[baprs]-[A-Za-z0-9\-]{10,}",
    "Private key": rb"-----BEGIN (?:RSA |EC |OPENSSH |)PRIVATE KEY-----",
    "Bearer token": rb"Bearer [A-Za-z0-9_\-\.]{30,}",
}
# Places the Android SDK and libraries ship public, non-secret identifiers.
IGNORE_FILES = ("META-INF/",)


def scan(path):
    findings = []
    with zipfile.ZipFile(path) as apk:
        names = apk.namelist()
        for name in names:
            if name.startswith(IGNORE_FILES):
                continue
            data = apk.read(name)
            for label, pattern in PATTERNS.items():
                for m in re.finditer(pattern, data):
                    shown = m.group(0)[:12].decode("latin-1") + "…"
                    findings.append(f"{label} in {name}: {shown}")
    return len(names), findings


if __name__ == "__main__":
    total, found = scan(sys.argv[1])
    if found:
        print(f"FAIL: {len(found)} possible secret(s) in {total} files:")
        for f in found:
            print("  " + f)
        sys.exit(1)
    print(f"OK: no keys or credentials found in {total} files of {sys.argv[1]}")

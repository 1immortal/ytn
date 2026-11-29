#!/usr/bin/env bash
# Checks an F-Droid flavor APK: no Play services classes, no REQUEST_INSTALL_PACKAGES,
# and (when the APK is signed) no Google dependency-metadata signing block (0x504B4453).
set -euo pipefail

if [[ $# -lt 1 ]]; then
  echo "usage: $0 <fdroid.apk>" >&2
  exit 2
fi
APK=$(readlink -f "$1")
if [[ ! -f $APK ]]; then
  echo "missing APK: $APK" >&2
  exit 2
fi

SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/workspace/android-sdk}}
AAPT2=${AAPT2:-}
if [[ -z $AAPT2 ]]; then
  for c in "$SDK"/build-tools/*/aapt2; do
    [[ -x $c ]] && AAPT2=$c
  done
fi
if [[ -z ${AAPT2:-} || ! -x $AAPT2 ]]; then
  echo "aapt2 not found (set ANDROID_HOME or AAPT2)" >&2
  exit 2
fi

fail=0

manifest=$("$AAPT2" dump xmltree --file AndroidManifest.xml "$APK" 2>/dev/null || true)
if [[ -z $manifest ]]; then
  manifest=$("$AAPT2" dump xmltree "$APK" AndroidManifest.xml 2>/dev/null || true)
fi
if [[ -z $manifest ]]; then
  manifest=$("$AAPT2" dump permissions "$APK" 2>/dev/null || true)
fi
if echo "$manifest" | grep -q REQUEST_INSTALL_PACKAGES; then
  echo "FAIL: REQUEST_INSTALL_PACKAGES is in the manifest" >&2
  fail=1
else
  echo "OK: no REQUEST_INSTALL_PACKAGES"
fi

gms=$(unzip -l "$APK" | awk '/com\/google\/android\/gms\/|play-services-wearable|play-services-base|play-services-basement|play-services-tasks/{print}' || true)
if [[ -n $gms ]]; then
  echo "FAIL: Play services artifacts in the APK:" >&2
  echo "$gms" >&2
  fail=1
else
  echo "OK: no Play services classes or properties"
fi

python3 - "$APK" <<'PY'
import struct, sys
from pathlib import Path
apk = Path(sys.argv[1]).read_bytes()
PKDS = 0x504B4453
idx = apk.rfind(b"APK Sig Block 42")
if idx == -1:
    print("OK: no APK signing block (unsigned APK); dependency-metadata check skipped")
    sys.exit(0)
total_size = struct.unpack_from("<Q", apk, idx - 8)[0]
start = (idx + 16) - total_size - 8
pos = start + 8
end = idx - 8
ids = []
while pos + 12 <= end:
    pair_size = struct.unpack_from("<Q", apk, pos)[0]
    bid = struct.unpack_from("<I", apk, pos + 8)[0]
    ids.append(bid)
    pos += 8 + pair_size
    if pair_size == 0:
        break
if PKDS in ids:
    print("FAIL: signing block contains dependency metadata (0x504B4453)", file=sys.stderr)
    print("  block ids: " + ", ".join(f"0x{i:08X}" for i in ids), file=sys.stderr)
    sys.exit(1)
print("OK: no dependency-metadata signing block (0x504B4453)")
print("  block ids: " + ", ".join(f"0x{i:08X}" for i in ids))
sys.exit(0)
PY
if [[ $? -ne 0 ]]; then
  fail=1
fi

if [[ $fail -ne 0 ]]; then
  exit 1
fi
echo "All F-Droid APK checks passed: $APK"

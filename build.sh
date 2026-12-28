#!/usr/bin/env bash
set -euo pipefail

DIR="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
BT="$SDK/build-tools/35.0.0"
PLATFORM="$SDK/platforms/android-35/android.jar"
OUT="$DIR/build"

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

# 1. Compile resources & generate R.java
"$BT/aapt2" compile --dir "$DIR/res" -o "$OUT/res.zip"
"$BT/aapt2" link \
    -o "$OUT/unsigned.apk" \
    -I "$PLATFORM" \
    --manifest "$DIR/AndroidManifest.xml" \
    --java "$OUT/gen" \
    "$OUT/res.zip"

# 2. Compile Java sources
javac --release 17 \
    -cp "$PLATFORM" \
    -d "$OUT/classes" \
    "$OUT/gen/com/local/bttouchpad/R.java" \
    "$DIR/src/com/local/bttouchpad/"*.java

# 3. Convert bytecode to DEX
"$BT/d8" \
    --lib "$PLATFORM" \
    --output "$OUT/dex" \
    $(find "$OUT/classes" -name '*.class')

# 4. Package classes.dex into APK
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)

# 5. Zipalign
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

# 6. Generate debug keystore if needed & sign
KEYSTORE="$DIR/debug.keystore"
if [ ! -f "$KEYSTORE" ]; then
    keytool -genkeypair -v \
        -keystore "$KEYSTORE" \
        -storepass android \
        -keypass android \
        -alias androiddebugkey \
        -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=BT Touchpad,O=Local,C=TH" >/dev/null 2>&1
fi

"$BT/apksigner" sign \
    --ks "$KEYSTORE" \
    --ks-pass pass:android \
    --key-pass pass:android \
    --out "$DIR/bt-touchpad.apk" \
    "$OUT/aligned.apk"

echo "Built: $DIR/bt-touchpad.apk"

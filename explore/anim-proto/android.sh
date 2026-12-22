#!/bin/bash
# Build the demo for Android (arm64): build/sdr-dancers.apk.  On Linux:
#   GODOT=/path/to/godot ./android.sh
# Needs:
#  - Godot 4.6.1 and its export templates, from
#    https://github.com/godotengine/godot/releases/tag/4.6.1-stable
#    (Godot_v4.6.1-stable_export_templates.tpz is a zip of 1.2 GB; only
#    version.txt and android_release.apk are used here.  Put them in
#    ~/.local/share/godot/export_templates/4.6.1.stable/)
#  - Java 17 or later
#  - apksigner: from an Android SDK, if ANDROID_HOME is set, or else on the PATH
#    (apt install apksigner).  Nothing else of the SDK is needed.
# It is signed with KEYSTORE, made on first use.  Keep that: a phone takes an
# update only if it is signed with the same key.  VERSION=2 ./android.sh numbers it.
set -e
cd "$(dirname "$0")"
godot=${GODOT:-godot}
keystore=$(realpath -m "${KEYSTORE:-$HOME/.android/sdr-dancers.keystore}")
java_home=$(dirname "$(dirname "$(readlink -f "$(command -v java)")")")
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT

if [ ! -e "$keystore" ]; then
    mkdir -p "$(dirname "$keystore")"
    keytool -genkeypair -keystore "$keystore" -alias sdr -storepass sdrdancers \
        -keypass sdrdancers -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=SDR Dancers demo"
fi
export GODOT_ANDROID_KEYSTORE_RELEASE_PATH=$keystore
export GODOT_ANDROID_KEYSTORE_RELEASE_USER=sdr
export GODOT_ANDROID_KEYSTORE_RELEASE_PASSWORD=sdrdancers

# Godot wants the shape of an SDK, but runs only apksigner from it.
sdk=${ANDROID_HOME:-}
if [ -z "$sdk" ]; then
    sdk=$tmp/sdk
    mkdir -p "$sdk/build-tools/35.0.0" "$sdk/platform-tools"
    ln -s "$(command -v apksigner)" "$sdk/build-tools/35.0.0/apksigner"
    printf '#!/bin/sh\n' > "$sdk/platform-tools/adb"
    chmod +x "$sdk/platform-tools/adb"
fi
# Editor settings of its own, so as not to touch yours.
mkdir -p "$tmp/config/godot" build
cat > "$tmp/config/godot/editor_settings-4.6.tres" <<END
[gd_resource type="EditorSettings" format=3]

[resource]
export/android/java_sdk_path = "$java_home"
export/android/android_sdk_path = "$sdk"
END
export XDG_CONFIG_HOME=$tmp/config

cp project/export_presets.cfg "$tmp/presets"
trap 'cp "$tmp/presets" project/export_presets.cfg; rm -rf "$tmp"' EXIT
[ -z "$VERSION" ] || sed -i "s/^version\/code=.*/version\/code=$VERSION/; s/^version\/name=.*/version\/name=\"0.$VERSION\"/" project/export_presets.cfg
"$godot" --headless --path project --import
rm -f build/sdr-dancers.apk
"$godot" --headless --path project --export-release Android ../build/sdr-dancers.apk
apksigner=$(ls "$sdk"/build-tools/*/apksigner | tail -1)
"$apksigner" verify --print-certs build/sdr-dancers.apk | head -2
ls -l build/sdr-dancers.apk

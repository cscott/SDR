#!/bin/sh
# Builds the GDExtension and puts it in ../project/bin/ for Godot.
#
#   ./build.sh [linux|android|web] [debug|release]
#
# android needs ANDROID_NDK_HOME; web needs emsdk 4.0.11 (the version
# Godot 4.7's web templates are built with) activated, and a nightly
# toolchain with rust-src.  RUSTUP_TOOLCHAIN picks it [nightly].
set -eu
cd "$(dirname "$0")"
platform=${1:-linux}
profile=${2:-debug}
flag=; [ "$profile" = release ] && flag=--release
bin=../project/bin
mkdir -p "$bin"
unset CARGO_TARGET_DIR
case $platform in
linux)
    cargo build -p sdr-godot $flag
    cp "target/$profile/libsdr_godot.so" "$bin/libsdr_godot.linux.$profile.x86_64.so"
    ;;
android)
    : "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME}"
    tc=$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin
    # AAudio with input presets needs Android 9.
    api=28
    export CC_aarch64_linux_android="$tc/aarch64-linux-android$api-clang"
    export AR_aarch64_linux_android="$tc/llvm-ar"
    export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$CC_aarch64_linux_android"
    cargo build -p sdr-godot $flag --target aarch64-linux-android
    # Without its debug info (most of a debug build's 250 MB), which goes
    # into the APK whole; the symbols stay, for backtraces.
    "$tc/llvm-strip" --strip-debug -o "$bin/libsdr_godot.android.$profile.arm64.so" \
        "target/aarch64-linux-android/$profile/libsdr_godot.so"
    ;;
web)
    export RUSTUP_TOOLCHAIN=${RUSTUP_TOOLCHAIN:-nightly}
    export CFLAGS_wasm32_unknown_emscripten=-fPIC
    export RUSTFLAGS="-C link-args=-sSIDE_MODULE=2 -C relocation-model=pic -Zlink-native-libraries=no -Cllvm-args=-enable-emscripten-cxx-exceptions=0"
    # Godot's web templates are built without exceptions, so there is no
    # __cpp_exception tag for Rust's unwinding (WebAssembly exceptions) to
    # import: panics abort.
    export CARGO_PROFILE_DEV_PANIC=abort CARGO_PROFILE_RELEASE_PANIC=abort
    cargo build -p sdr-godot $flag -Zbuild-std=std,panic_abort --target wasm32-unknown-emscripten
    cp "target/wasm32-unknown-emscripten/$profile/sdr_godot.wasm" "$bin/libsdr_godot.web.$profile.wasm32.wasm"
    ;;
*)
    echo "usage: $0 [linux|android|web] [debug|release]" >&2
    exit 2
    ;;
esac

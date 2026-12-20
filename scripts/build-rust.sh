#!/usr/bin/env bash
# 编译 Rust 桥接层为 Android 动态库，并放进 app/src/main/jniLibs/<abi>/。
# 用法：scripts/build-rust.sh [arm64-v8a|x86_64 ...]（缺省两个 ABI 都编）
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
NDK="${ANDROID_NDK_HOME:-$(ls -d "$ANDROID_HOME"/ndk/* 2>/dev/null | sort -V | tail -1)}"
API=26
HOST_TAG="linux-x86_64"
BIN="$NDK/toolchains/llvm/prebuilt/$HOST_TAG/bin"

if [[ ! -d "$BIN" ]]; then
  echo "找不到 NDK 工具链：$BIN（请设置 ANDROID_NDK_HOME 或先安装 NDK）" >&2
  exit 1
fi

ABIS=("$@")
if [[ ${#ABIS[@]} -eq 0 ]]; then
  ABIS=(arm64-v8a x86_64)
fi

cd "$ROOT/rust"

for abi in "${ABIS[@]}"; do
  case "$abi" in
    arm64-v8a)
      target="aarch64-linux-android"
      cc="aarch64-linux-android${API}-clang"
      upper="AARCH64"
      ;;
    x86_64)
      target="x86_64-linux-android"
      cc="x86_64-linux-android${API}-clang"
      upper="X86_64"
      ;;
    *)
      echo "不支持的 ABI：$abi" >&2
      exit 1
      ;;
  esac

  echo "==> 编译 $abi ($target)"
  export "CARGO_TARGET_${upper}_LINUX_ANDROID_LINKER=$BIN/$cc"
  export "CC_${target//-/_}=$BIN/$cc"
  export "AR_${target//-/_}=$BIN/llvm-ar"

  cargo build --release --target "$target"

  out_dir="$ROOT/app/src/main/jniLibs/$abi"
  mkdir -p "$out_dir"
  cp "target/$target/release/libarke_android.so" "$out_dir/"
  echo "    已输出 $out_dir/libarke_android.so"
done

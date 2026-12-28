#!/usr/bin/env bash
# Compila el decodificador de las miniaturas (FFmpeg + dav1d, solo lo que hace falta) y deja
#   core/media/src/main/jniLibs/{arm64-v8a,armeabi-v7a}/libbambithumbs.so
#
# Uso (Linux o WSL):  ANDROID_NDK=/ruta/al/ndk tools/thumbs/build.sh [carpeta de trabajo]
# Hace falta: git, python3, ninja y make. FFmpeg va con licencia LGPL 2.1+ (sin --enable-gpl).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
WORK="${1:-$HOME/bambi-thumbs}"
: "${ANDROID_NDK:?Falta ANDROID_NDK}"
TC="$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
FFMPEG_TAG=n7.1.1
DAV1D_TAG=1.5.1
MESON_TAG=1.6.1
API=21
CPP="$ROOT/core/media/src/main/cpp"
JOBS=$(nproc)

mkdir -p "$WORK" && cd "$WORK"
[ -d ffmpeg-$FFMPEG_TAG ] || git clone -q --depth 1 --branch $FFMPEG_TAG https://github.com/FFmpeg/FFmpeg.git ffmpeg-$FFMPEG_TAG
[ -d dav1d-$DAV1D_TAG ] || git clone -q --depth 1 --branch $DAV1D_TAG https://github.com/videolan/dav1d.git dav1d-$DAV1D_TAG
[ -d meson ] || git clone -q --depth 1 --branch $MESON_TAG https://github.com/mesonbuild/meson.git meson

# --host-cc: configure pide un compilador del propio PC, pero no llega a usarlo.
for ABI in arm64-v8a armeabi-v7a; do
  case $ABI in
    arm64-v8a)   TRIPLE=aarch64-linux-android;    ARCH=aarch64; CPU=armv8-a; FAM=aarch64; CFLAGS="" ;;
    armeabi-v7a) TRIPLE=armv7a-linux-androideabi; ARCH=arm;     CPU=armv7-a; FAM=arm;     CFLAGS="-mfpu=neon -mfloat-abi=softfp" ;;
  esac
  CC="$TC/${TRIPLE}${API}-clang"

  echo "==> FFmpeg $FFMPEG_TAG ($ABI)"
  F="$WORK/ffmpeg-$ABI"
  if [ ! -f "$F/libavcodec/libavcodec.a" ]; then
    mkdir -p "$F" && cd "$F"
    "$WORK/ffmpeg-$FFMPEG_TAG/configure" --target-os=android --enable-cross-compile --arch=$ARCH --cpu=$CPU \
      --cc="$CC" --host-cc="$CC" --cxx="$CC++" --ar="$TC/llvm-ar" --nm="$TC/llvm-nm" --ranlib="$TC/llvm-ranlib" --strip="$TC/llvm-strip" \
      --extra-cflags="-O3 $CFLAGS" --enable-neon --enable-pthreads --enable-pic --enable-static --disable-shared \
      --disable-everything --disable-autodetect --disable-programs --disable-doc --disable-debug --disable-network \
      --disable-avdevice --disable-avformat --disable-avfilter --disable-swscale --disable-swresample --disable-postproc \
      --enable-decoder=hevc,h264,vp9,vp8,mpeg4,mpeg2video > "$WORK/ffmpeg-$ABI.log" 2>&1 \
      || { tail -20 "$WORK/ffmpeg-$ABI.log"; tail -20 ffbuild/config.log; exit 1; }
    make -j"$JOBS" libavcodec/libavcodec.a libavutil/libavutil.a >> "$WORK/ffmpeg-$ABI.log" 2>&1 || { tail -30 "$WORK/ffmpeg-$ABI.log"; exit 1; }
    cd "$WORK"
  fi

  echo "==> dav1d $DAV1D_TAG ($ABI)"
  D="$WORK/dav1d-$ABI"
  if [ ! -f "$D/src/libdav1d.a" ]; then
    CARGS="'-fPIC'"; for f in $CFLAGS; do CARGS="$CARGS, '$f'"; done
    cat > "$WORK/cross-$ABI.txt" <<EOF
[binaries]
c = '$CC'
ar = '$TC/llvm-ar'
strip = '$TC/llvm-strip'
[built-in options]
c_args = [$CARGS]
[host_machine]
system = 'android'
cpu_family = '$FAM'
cpu = '$FAM'
endian = 'little'
EOF
    python3 meson/meson.py setup "$D" dav1d-$DAV1D_TAG --cross-file "$WORK/cross-$ABI.txt" --buildtype release \
      -Ddefault_library=static -Db_staticpic=true -Denable_tools=false -Denable_tests=false > "$WORK/dav1d-$ABI.log" 2>&1 \
      || { tail -30 "$WORK/dav1d-$ABI.log"; exit 1; }
    ninja -C "$D" >> "$WORK/dav1d-$ABI.log" 2>&1 || { tail -30 "$WORK/dav1d-$ABI.log"; exit 1; }
  fi

  echo "==> libbambithumbs.so ($ABI)"
  OUT="$ROOT/core/media/src/main/jniLibs/$ABI"
  mkdir -p "$OUT"
  "$CC" -shared -fPIC -O3 -ffast-math $CFLAGS -fvisibility=hidden -Wall \
    -I "$WORK/ffmpeg-$FFMPEG_TAG" -I "$F" -I "$WORK/dav1d-$DAV1D_TAG/include" -I "$D/include" \
    "$CPP/thumb_decoder.c" "$CPP/thumb_jni.c" \
    "$F/libavcodec/libavcodec.a" "$F/libavutil/libavutil.a" "$D/src/libdav1d.a" -lm -ldl \
    -Wl,-Bsymbolic -Wl,-z,max-page-size=16384 -Wl,--gc-sections -Wl,--exclude-libs,ALL -s \
    -o "$OUT/libbambithumbs.so"
  ls -la "$OUT/libbambithumbs.so"
done
echo "MINIATURAS COMPILADAS"

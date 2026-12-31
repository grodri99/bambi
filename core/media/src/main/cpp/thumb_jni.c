// Puente JNI de ThumbnailDecoder.kt con thumb_decoder.c.
#include <jni.h>
#include <stdlib.h>

#include "thumb_decoder.h"

#define FUNC(RT, NAME, ...) JNIEXPORT RT JNICALL Java_com_shieldstream_tv_media_thumbs_ThumbnailDecoder_##NAME(JNIEnv* env, jclass clazz, ##__VA_ARGS__)

FUNC(jlong, nativeOpen, jint codec, jbyteArray extra, jint threads) {
  jbyte* bytes = extra ? (*env)->GetByteArrayElements(env, extra, NULL) : NULL;
  const jsize size = bytes ? (*env)->GetArrayLength(env, extra) : 0;
  ThumbDecoder* d = thumb_open(codec, (const uint8_t*)bytes, size, threads);
  if (bytes) (*env)->ReleaseByteArrayElements(env, extra, bytes, JNI_ABORT);
  return (jlong)(intptr_t)d;
}

// 'dims' vuelve con el ancho y el alto de la miniatura.
FUNC(jint, nativeDecode, jlong handle, jobject data, jint size, jint transfer, jint fullRange, jboolean doviIpt, jfloat pixelRatio,
     jint maxWidth, jint maxHeight, jobject out, jintArray dims) {
  uint8_t* in = (*env)->GetDirectBufferAddress(env, data);
  uint8_t* rgba = (*env)->GetDirectBufferAddress(env, out);
  if (!in || !rgba || (*env)->GetDirectBufferCapacity(env, data) < (jlong)size + THUMB_PADDING ||
      (*env)->GetDirectBufferCapacity(env, out) < (jlong)maxWidth * maxHeight * 4) {
    return -10;
  }
  const ThumbColor color = {transfer, fullRange, doviIpt ? 1 : 0};
  int w = 0, h = 0;
  const int result = thumb_decode((ThumbDecoder*)(intptr_t)handle, in, size, &color, maxWidth, maxHeight, pixelRatio, rgba, &w, &h);
  const jint wh[2] = {w, h};
  (*env)->SetIntArrayRegion(env, dims, 0, 2, wh);
  return result;
}

FUNC(void, nativeClose, jlong handle) { thumb_close((ThumbDecoder*)(intptr_t)handle); }

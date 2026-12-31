// Miniaturas de la barra: decodifica por CPU un solo fotograma clave y lo deja en RGBA, pequeño y en SDR.
#pragma once
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct ThumbDecoder ThumbDecoder;

enum ThumbCodec { THUMB_HEVC = 0, THUMB_H264 = 1, THUMB_AV1 = 2, THUMB_VP9 = 3, THUMB_VP8 = 4, THUMB_MPEG4 = 5, THUMB_MPEG2 = 6 };

enum ThumbTransfer { THUMB_SDR = 0, THUMB_PQ = 1, THUMB_HLG = 2 };

// Lo que dice el contenedor; -1 = no lo dice (manda el propio vídeo).
typedef struct ThumbColor {
  int transfer;    // ThumbTransfer
  int full_range;  // 0 / 1
  int dovi_ipt;    // 1 = Dolby Vision perfil 5: no lleva una imagen normal debajo, sino IPT-PQ
} ThumbColor;

ThumbDecoder* thumb_open(int codec, const uint8_t* extra, int extra_size, int threads);

// 'data' tiene que tener THUMB_PADDING bytes de sobra detrás de 'size'. 'rgba' es de max_w * max_h * 4.
// Devuelve 0, o un código negativo si no ha salido imagen.
#define THUMB_PADDING 64
int thumb_decode(ThumbDecoder* d, uint8_t* data, int size, const ThumbColor* color, int max_w, int max_h, float pixel_ratio,
                 uint8_t* rgba, int* out_w, int* out_h);

void thumb_close(ThumbDecoder* d);

#ifdef __cplusplus
}
#endif

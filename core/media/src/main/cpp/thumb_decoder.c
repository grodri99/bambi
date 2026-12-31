// Un fotograma clave se decodifica solo, sin los de alrededor: se mete, se pide que salga todo lo que haya y se vacía el
// decodificador para el siguiente. Por CPU, así que no hace falta el decodificador de vídeo del aparato, que en 4K ocupa
// unos 350 MB y lo está usando la película. HEVC, H.264, VP9… con FFmpeg; AV1 con dav1d.
//
// Se compila fuera de Gradle con tools/thumbs/build.sh → core/media/src/main/jniLibs/<abi>/libbambithumbs.so
#include "thumb_decoder.h"

#include <dav1d/dav1d.h>
#include <libavcodec/avcodec.h>
#include <libavutil/imgutils.h>
#include <libavutil/pixdesc.h>
#include <math.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>

struct ThumbDecoder {
  AVCodecContext* av;
  AVFrame* frame;
  AVPacket* packet;
  Dav1dContext* dav1d;
};

// Una imagen decodificada, venga de donde venga.
typedef struct Picture {
  const uint8_t* plane[3];
  ptrdiff_t stride[3];
  int width, height;
  int shift_x, shift_y;  // submuestreo del color
  int bits;              // 8 = un byte por muestra; más = dos
  int gray;
  int transfer;    // ThumbTransfer
  int full_range;
  double kr, kb;   // matriz YUV → RGB
  int wide_gamut;  // BT.2020
} Picture;

static float g_pq[1024];     // señal PQ → nits
static float g_hlg[1024];    // señal HLG → luz de escena (0..1)
static uint8_t g_gamma[4096];  // luz (0..1) → 8 bits, gamma 2.2
static pthread_once_t g_once = PTHREAD_ONCE_INIT;

static void init_tables(void) {
  const double m1 = 0.1593017578125, m2 = 78.84375, c1 = 0.8359375, c2 = 18.8515625, c3 = 18.6875;
  for (int i = 0; i < 1024; i++) {
    double v = i / 1023.0;
    double p = pow(v, 1.0 / m2);
    double n = p - c1;
    if (n < 0) n = 0;
    g_pq[i] = (float)(pow(n / (c2 - c3 * p), 1.0 / m1) * 10000.0);
    const double a = 0.17883277, b = 0.28466892, c = 0.55991073;
    g_hlg[i] = (float)(v <= 0.5 ? v * v / 3.0 : (exp((v - c) / a) + b) / 12.0);
  }
  for (int i = 0; i < 4096; i++) g_gamma[i] = (uint8_t)lrint(pow(i / 4095.0, 1.0 / 2.2) * 255.0);
}

static inline float clamp01(float v) { return v < 0 ? 0 : (v > 1 ? 1 : v); }
static inline float table(const float* t, float v) { return t[(int)(clamp01(v) * 1023.0f + 0.5f)]; }
static inline uint8_t gamma8(float v) { return g_gamma[(int)(clamp01(v) * 4095.0f + 0.5f)]; }

ThumbDecoder* thumb_open(int codec, const uint8_t* extra, int extra_size, int threads) {
  pthread_once(&g_once, init_tables);
  if (threads < 1) threads = 1;
  ThumbDecoder* d = calloc(1, sizeof(*d));
  if (!d) return NULL;
  if (codec == THUMB_AV1) {
    Dav1dSettings s;
    dav1d_default_settings(&s);
    s.n_threads = threads;
    s.max_frame_delay = 1;
    s.apply_grain = 0;
    s.inloop_filters = DAV1D_INLOOPFILTER_NONE;
    s.logger.callback = NULL;
    if (dav1d_open(&d->dav1d, &s) < 0) {
      free(d);
      return NULL;
    }
    return d;
  }
  static const enum AVCodecID ids[] = {AV_CODEC_ID_HEVC, AV_CODEC_ID_H264,  AV_CODEC_ID_NONE,      AV_CODEC_ID_VP9,
                                       AV_CODEC_ID_VP8,  AV_CODEC_ID_MPEG4, AV_CODEC_ID_MPEG2VIDEO};
  if (codec < 0 || codec >= (int)(sizeof(ids) / sizeof(ids[0]))) {
    free(d);
    return NULL;
  }
  av_log_set_level(AV_LOG_QUIET);
  const AVCodec* c = avcodec_find_decoder(ids[codec]);
  d->av = c ? avcodec_alloc_context3(c) : NULL;
  d->frame = av_frame_alloc();
  d->packet = av_packet_alloc();
  if (!d->av || !d->frame || !d->packet) goto fail;
  if (extra_size > 0) {
    d->av->extradata = av_mallocz(extra_size + AV_INPUT_BUFFER_PADDING_SIZE);
    if (!d->av->extradata) goto fail;
    memcpy(d->av->extradata, extra, extra_size);
    d->av->extradata_size = extra_size;
  }
  // Los hilos solo sirven para repartir un mismo fotograma: no hay más que uno.
  d->av->thread_count = threads;
  d->av->thread_type = FF_THREAD_SLICE;
  // En una imagen de este tamaño no se notan, y son una parte del trabajo.
  d->av->skip_loop_filter = AVDISCARD_ALL;
  d->av->flags |= AV_CODEC_FLAG_OUTPUT_CORRUPT;
  d->av->flags2 |= AV_CODEC_FLAG2_SHOW_ALL;
  if (avcodec_open2(d->av, c, NULL) < 0) goto fail;
  return d;
fail:
  thumb_close(d);
  return NULL;
}

void thumb_close(ThumbDecoder* d) {
  if (!d) return;
  if (d->dav1d) dav1d_close(&d->dav1d);
  av_packet_free(&d->packet);
  av_frame_free(&d->frame);
  avcodec_free_context(&d->av);
  free(d);
}

static void set_matrix(Picture* p, int matrix, int primaries) {
  // Códigos de H.273, los mismos en FFmpeg y en AV1.
  if (matrix == 9 || matrix == 10) {
    p->kr = 0.2627, p->kb = 0.0593;
  } else if (matrix == 5 || matrix == 6 || (matrix != 1 && p->height < 720)) {
    p->kr = 0.299, p->kb = 0.114;
  } else {
    p->kr = 0.2126, p->kb = 0.0722;
  }
  p->wide_gamut = primaries == 9 || (primaries == 2 && matrix == 9);
}

static int transfer_of(int trc) { return trc == 16 ? THUMB_PQ : (trc == 18 ? THUMB_HLG : -1); }

static int from_frame(const AVFrame* f, Picture* p) {
  const AVPixFmtDescriptor* desc = av_pix_fmt_desc_get(f->format);
  if (!desc || (desc->flags & (AV_PIX_FMT_FLAG_RGB | AV_PIX_FMT_FLAG_HWACCEL | AV_PIX_FMT_FLAG_PAL))) return -1;
  p->gray = desc->nb_components < 3;
  if (!p->gray && !(desc->flags & AV_PIX_FMT_FLAG_PLANAR)) return -1;
  for (int i = 0; i < (p->gray ? 1 : 3); i++) {
    p->plane[i] = f->data[i];
    p->stride[i] = f->linesize[i];
  }
  p->width = f->width;
  p->height = f->height;
  p->shift_x = desc->log2_chroma_w;
  p->shift_y = desc->log2_chroma_h;
  p->bits = desc->comp[0].depth;
  p->transfer = transfer_of(f->color_trc);
  p->full_range = f->color_range == AVCOL_RANGE_JPEG;
  set_matrix(p, f->colorspace, f->color_primaries);
  return 0;
}

static void from_dav1d(const Dav1dPicture* f, Picture* p) {
  p->gray = f->p.layout == DAV1D_PIXEL_LAYOUT_I400;
  for (int i = 0; i < 3; i++) p->plane[i] = f->data[i];
  p->stride[0] = f->stride[0];
  p->stride[1] = p->stride[2] = f->stride[1];
  p->width = f->p.w;
  p->height = f->p.h;
  p->shift_x = f->p.layout != DAV1D_PIXEL_LAYOUT_I444;
  p->shift_y = f->p.layout == DAV1D_PIXEL_LAYOUT_I420;
  p->bits = f->p.bpc;
  p->transfer = transfer_of(f->seq_hdr->trc);
  p->full_range = f->seq_hdr->color_range;
  set_matrix(p, f->seq_hdr->mtrx, f->seq_hdr->pri);
}

// Media de hasta 4x4 muestras repartidas por el recuadro [x0,x1) x [y0,y1): coger una sola haría dientes de sierra.
static inline float sample(const Picture* p, int plane, int x0, int x1, int y0, int y1) {
  const int nx = x1 - x0 < 4 ? x1 - x0 : 4, ny = y1 - y0 < 4 ? y1 - y0 : 4;
  uint32_t sum = 0;
  for (int j = 0; j < ny; j++) {
    const uint8_t* line = p->plane[plane] + (ptrdiff_t)(y0 + ((2 * j + 1) * (y1 - y0)) / (2 * ny)) * p->stride[plane];
    for (int i = 0; i < nx; i++) {
      const int x = x0 + ((2 * i + 1) * (x1 - x0)) / (2 * nx);
      sum += p->bits > 8 ? ((const uint16_t*)line)[x] : line[x];
    }
  }
  return (float)sum / (float)(nx * ny);
}

static inline int span_end(int start, int end, int limit) {
  if (end <= start) end = start + 1;
  return end > limit ? limit : end;
}

// Luz en nits (BT.2020) → 8 bits BT.709. Reinhard extendido sobre la luminancia, con el blanco de papel en 100 nits.
static inline void tone_map(float r, float g, float b, int wide_gamut, uint8_t* out) {
  const float reference = 100.0f, white = 1000.0f / 100.0f;
  const float y = 0.2627f * r + 0.6780f * g + 0.0593f * b;
  float scale = 0;
  if (y > 0) {
    const float x = y / reference;
    scale = (1.0f + x / (white * white)) / (1.0f + x) / reference;
  }
  r *= scale, g *= scale, b *= scale;
  if (wide_gamut) {
    const float r2 = 1.6605f * r - 0.5876f * g - 0.0728f * b;
    const float g2 = -0.1246f * r + 1.1329f * g - 0.0083f * b;
    const float b2 = -0.0182f * r - 0.1006f * g + 1.1187f * b;
    r = r2, g = g2, b = b2;
  }
  out[0] = gamma8(r), out[1] = gamma8(g), out[2] = gamma8(b);
}

static int convert(const Picture* p, const ThumbColor* color, int max_w, int max_h, float ratio, uint8_t* rgba, int* out_w, int* out_h) {
  if (p->width <= 0 || p->height <= 0) return -1;
  const double aspect = (double)p->width * (ratio > 0 ? ratio : 1.0) / p->height;
  int w = max_w, h = (int)lrint(max_w / aspect);
  if (h > max_h) h = max_h, w = (int)lrint(max_h * aspect);
  if (w < 1) w = 1;
  if (h < 1) h = 1;
  *out_w = w;
  *out_h = h;

  const int dovi = color->dovi_ipt == 1;
  // Lo que diga el propio vídeo; si no dice nada, el contenedor.
  const int transfer = p->transfer >= 0 ? p->transfer : (color->transfer >= 0 ? color->transfer : THUMB_SDR);
  const int full = dovi || p->full_range || color->full_range == 1;
  const float max = (float)((1 << p->bits) - 1);
  const float unit = (float)(1 << (p->bits - 8));
  const float y_off = full ? 0 : 16 * unit, y_mul = 1.0f / (full ? max : 219 * unit);
  const float c_off = 128 * unit, c_mul = 1.0f / (full ? max : 224 * unit);
  const float kr = (float)p->kr, kb = (float)p->kb, kg = 1 - kr - kb;
  const float cr_r = 2 * (1 - kr), cb_b = 2 * (1 - kb);
  const float cb_g = -cb_b * kb / kg, cr_g = -cr_r * kr / kg;
  const int cw = (p->width + (1 << p->shift_x) - 1) >> p->shift_x, ch = (p->height + (1 << p->shift_y) - 1) >> p->shift_y;
  const int wide = p->wide_gamut || transfer != THUMB_SDR;

  for (int oy = 0; oy < h; oy++) {
    const int y0 = (int)((int64_t)oy * p->height / h), y1 = span_end(y0, (int)((int64_t)(oy + 1) * p->height / h), p->height);
    const int cy0 = (int)((int64_t)oy * ch / h), cy1 = span_end(cy0, (int)((int64_t)(oy + 1) * ch / h), ch);
    uint8_t* out = rgba + (size_t)oy * w * 4;
    for (int ox = 0; ox < w; ox++, out += 4) {
      const int x0 = (int)((int64_t)ox * p->width / w), x1 = span_end(x0, (int)((int64_t)(ox + 1) * p->width / w), p->width);
      const float y = (sample(p, 0, x0, x1, y0, y1) - y_off) * y_mul;
      float cb = 0, cr = 0;
      if (!p->gray) {
        const int cx0 = (int)((int64_t)ox * cw / w), cx1 = span_end(cx0, (int)((int64_t)(ox + 1) * cw / w), cw);
        cb = (sample(p, 1, cx0, cx1, cy0, cy1) - c_off) * c_mul;
        cr = (sample(p, 2, cx0, cx1, cy0, cy1) - c_off) * c_mul;
      }
      out[3] = 255;
      if (dovi) {
        // IPT → LMS (señal PQ) → luz → RGB. Las matrices son las de los metadatos del perfil 5; sus curvas de ajuste
        // fino cambian escena a escena y aquí no se notan.
        const float l = table(g_pq, y + 0.0975f * cb + 0.2052f * cr);
        const float m = table(g_pq, y - 0.1139f * cb + 0.1332f * cr);
        const float s = table(g_pq, y + 0.0326f * cb - 0.6769f * cr);
        const float l2 = 1.0425f * l - 0.0213f * m - 0.0213f * s;
        const float m2 = -0.0213f * l + 1.0425f * m - 0.0213f * s;
        const float s2 = -0.0213f * l - 0.0213f * m + 1.0425f * s;
        tone_map(3.06441879f * l2 - 2.16597676f * m2 + 0.10155818f * s2, -0.65612108f * l2 + 1.78554118f * m2 - 0.12943749f * s2,
                 0.01736321f * l2 - 0.04725154f * m2 + 1.03004253f * s2, 1, out);
        continue;
      }
      const float r = y + cr_r * cr, g = y + cb_g * cb + cr_g * cr, b = y + cb_b * cb;
      if (transfer == THUMB_PQ) {
        tone_map(table(g_pq, r), table(g_pq, g), table(g_pq, b), wide, out);
      } else if (transfer == THUMB_HLG) {
        const float rl = table(g_hlg, r), gl = table(g_hlg, g), bl = table(g_hlg, b);
        const float luma = 0.2627f * rl + 0.6780f * gl + 0.0593f * bl;
        const float gain = 1000.0f * powf(luma > 1e-6f ? luma : 1e-6f, 0.2f);
        tone_map(rl * gain, gl * gain, bl * gain, wide, out);
      } else {
        out[0] = (uint8_t)(clamp01(r) * 255.0f + 0.5f);
        out[1] = (uint8_t)(clamp01(g) * 255.0f + 0.5f);
        out[2] = (uint8_t)(clamp01(b) * 255.0f + 0.5f);
      }
    }
  }
  return 0;
}

static int decode_av1(ThumbDecoder* d, const uint8_t* data, int size, const ThumbColor* color, int max_w, int max_h, float ratio,
                      uint8_t* rgba, int* out_w, int* out_h) {
  Dav1dData in = {0};
  uint8_t* copy = dav1d_data_create(&in, size);
  if (!copy) return -2;
  memcpy(copy, data, size);
  Dav1dPicture out = {0};
  int result = -3;
  for (int tries = 0; tries < 8 && result == -3; tries++) {
    if (in.sz > 0) {
      const int sent = dav1d_send_data(d->dav1d, &in);
      if (sent < 0 && sent != DAV1D_ERR(EAGAIN)) break;
    }
    const int got = dav1d_get_picture(d->dav1d, &out);
    if (got == 0) {
      Picture p = {{0}};
      from_dav1d(&out, &p);
      result = convert(&p, color, max_w, max_h, ratio, rgba, out_w, out_h);
      dav1d_picture_unref(&out);
    } else if (got != DAV1D_ERR(EAGAIN)) {
      break;
    }
  }
  if (in.sz > 0) dav1d_data_unref(&in);
  dav1d_flush(d->dav1d);
  return result;
}

int thumb_decode(ThumbDecoder* d, uint8_t* data, int size, const ThumbColor* color, int max_w, int max_h, float ratio, uint8_t* rgba,
                 int* out_w, int* out_h) {
  if (!d || size <= 0) return -1;
  if (d->dav1d) return decode_av1(d, data, size, color, max_w, max_h, ratio, rgba, out_w, out_h);

  memset(data + size, 0, THUMB_PADDING);
  d->packet->data = data;
  d->packet->size = size;
  d->packet->flags = AV_PKT_FLAG_KEY;
  int result = -3;
  if (avcodec_send_packet(d->av, d->packet) >= 0) {
    avcodec_send_packet(d->av, NULL);  // Que lo suelte ya, sin esperar a los siguientes.
    if (avcodec_receive_frame(d->av, d->frame) >= 0) {
      Picture p = {{0}};
      // A medias (se cortó la lectura) sale un trozo verde: mejor sin miniatura.
      result = d->frame->decode_error_flags ? -5 : from_frame(d->frame, &p) < 0 ? -4 : convert(&p, color, max_w, max_h, ratio, rgba, out_w, out_h);
      av_frame_unref(d->frame);
    }
  }
  d->packet->data = NULL;
  d->packet->size = 0;
  avcodec_flush_buffers(d->av);
  return result;
}

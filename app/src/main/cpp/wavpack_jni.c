#include <jni.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <wavpack.h>

#define STREAM_CHUNK (64 * 1024)
#define MAX_FRAMES 4096
#define READ_ERROR (-2)

typedef struct {
    // Callbacks run synchronously inside our JNI calls, so env is refreshed
    // at each JNI entry and is always valid when a callback fires.
    JNIEnv *env;
    jobject reader;
    jmethodID read_mid;
    jbyteArray jbuf;
    int64_t pos;
    int pushback;
    int has_pushback;
    int error;
    int eof;
    // libwavpack keeps a pointer to this struct, so it must live as long as ctx.
    WavpackStreamReader64 callbacks;
} WvStream;

typedef struct {
    WavpackContext *ctx;
    WvStream *stream;
    int sample_rate;
    int channels;
    int bytes_per_sample;
    int32_t *sample_buf;
    uint8_t *out_buf;
    int max_frames;
    int eof;
} WvDecoder;

static int32_t stream_read(void *id, void *data, int32_t bcount) {
    WvStream *s = (WvStream *) id;
    JNIEnv *env = s->env;
    uint8_t *dst = (uint8_t *) data;
    int32_t total = 0;

    if (s->has_pushback && bcount > 0) {
        dst[0] = (uint8_t) s->pushback;
        s->has_pushback = 0;
        total = 1;
    }
    while (total < bcount && !s->eof && !s->error) {
        int32_t want = bcount - total;
        if (want > STREAM_CHUNK) want = STREAM_CHUNK;
        jint n = (*env)->CallIntMethod(env, s->reader, s->read_mid, s->jbuf, want);
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionClear(env);
            s->error = 1;
            break;
        }
        if (n == READ_ERROR) {
            s->error = 1;
            break;
        }
        if (n <= 0) {
            s->eof = 1;
            break;
        }
        (*env)->GetByteArrayRegion(env, s->jbuf, 0, n, (jbyte *) (dst + total));
        total += n;
    }
    s->pos += total;
    return total;
}

static int64_t stream_pos(void *id) {
    return ((WvStream *) id)->pos;
}

static int stream_seek_abs(void *id, int64_t pos) {
    (void) id; (void) pos;
    return -1;
}

static int stream_seek_rel(void *id, int64_t delta, int mode) {
    (void) id; (void) delta; (void) mode;
    return -1;
}

static int stream_pushback(void *id, int c) {
    WvStream *s = (WvStream *) id;
    if (s->has_pushback) return EOF;
    s->pushback = c;
    s->has_pushback = 1;
    s->pos--;
    return c;
}

static int64_t stream_length(void *id) {
    (void) id;
    return 0;
}

static int stream_can_seek(void *id) {
    (void) id;
    return 0;
}

static void stream_free(JNIEnv *env, WvStream *s) {
    if (!s) return;
    if (s->reader) (*env)->DeleteGlobalRef(env, s->reader);
    if (s->jbuf) (*env)->DeleteGlobalRef(env, s->jbuf);
    free(s);
}

static void pack_samples_le(const int32_t *src, uint8_t *dst, int samples, int channels, int bps) {
    int total = samples * channels;
    if (bps == 2) {
        int16_t *out = (int16_t *) dst;
        for (int i = 0; i < total; i++) {
            int32_t v = src[i];
            if (v > 32767) v = 32767;
            if (v < -32768) v = -32768;
            out[i] = (int16_t) v;
        }
    } else if (bps == 3) {
        for (int i = 0; i < total; i++) {
            int32_t v = src[i];
            if (v > 8388607) v = 8388607;
            if (v < -8388608) v = -8388608;
            dst[i * 3 + 0] = (uint8_t) (v & 0xFF);
            dst[i * 3 + 1] = (uint8_t) ((v >> 8) & 0xFF);
            dst[i * 3 + 2] = (uint8_t) ((v >> 16) & 0xFF);
        }
    } else {
        int32_t *out = (int32_t *) dst;
        for (int i = 0; i < total; i++) {
            out[i] = src[i];
        }
    }
}

JNIEXPORT jlong JNICALL
Java_com_personal_flacdriveplayer_WavpackNative_openStream(JNIEnv *env, jobject thiz, jobject reader) {
    (void) thiz;
    WvStream *s = (WvStream *) calloc(1, sizeof(WvStream));
    if (!s) return 0;
    s->env = env;

    jclass cls = (*env)->GetObjectClass(env, reader);
    s->read_mid = (*env)->GetMethodID(env, cls, "read", "([BI)I");
    (*env)->DeleteLocalRef(env, cls);
    if (!s->read_mid) {
        free(s);
        return 0;
    }

    s->reader = (*env)->NewGlobalRef(env, reader);
    jbyteArray local_buf = (*env)->NewByteArray(env, STREAM_CHUNK);
    if (local_buf) {
        s->jbuf = (*env)->NewGlobalRef(env, local_buf);
        (*env)->DeleteLocalRef(env, local_buf);
    }
    if (!s->reader || !s->jbuf) {
        stream_free(env, s);
        return 0;
    }

    s->callbacks.read_bytes = stream_read;
    s->callbacks.get_pos = stream_pos;
    s->callbacks.set_pos_abs = stream_seek_abs;
    s->callbacks.set_pos_rel = stream_seek_rel;
    s->callbacks.push_back_byte = stream_pushback;
    s->callbacks.get_length = stream_length;
    s->callbacks.can_seek = stream_can_seek;

    char err[256] = {0};
    WavpackContext *ctx = WavpackOpenFileInputEx64(&s->callbacks, s, NULL, err, OPEN_2CH_MAX | OPEN_NORMALIZE, 0);
    if (!ctx) {
        stream_free(env, s);
        return 0;
    }

    int bps = WavpackGetBytesPerSample(ctx);
    int ch = WavpackGetNumChannels(ctx);
    int sr = WavpackGetSampleRate(ctx);
    if (bps <= 0 || ch <= 0 || sr <= 0) {
        WavpackCloseFile(ctx);
        stream_free(env, s);
        return 0;
    }

    WvDecoder *dec = (WvDecoder *) calloc(1, sizeof(WvDecoder));
    if (!dec) {
        WavpackCloseFile(ctx);
        stream_free(env, s);
        return 0;
    }
    dec->ctx = ctx;
    dec->stream = s;
    dec->sample_rate = sr;
    dec->channels = ch;
    dec->bytes_per_sample = bps;
    dec->max_frames = MAX_FRAMES;
    dec->sample_buf = (int32_t *) malloc((size_t) MAX_FRAMES * (size_t) ch * sizeof(int32_t));
    dec->out_buf = (uint8_t *) malloc((size_t) MAX_FRAMES * (size_t) ch * (size_t) bps);
    if (!dec->sample_buf || !dec->out_buf) {
        WavpackCloseFile(ctx);
        stream_free(env, s);
        free(dec->sample_buf);
        free(dec->out_buf);
        free(dec);
        return 0;
    }
    return (jlong) (intptr_t) dec;
}

JNIEXPORT jintArray JNICALL
Java_com_personal_flacdriveplayer_WavpackNative_getFormat(JNIEnv *env, jobject thiz, jlong handle_ptr) {
    (void) thiz;
    WvDecoder *dec = (WvDecoder *) (intptr_t) handle_ptr;
    if (!dec) return NULL;
    jint vals[3] = { dec->sample_rate, dec->channels, dec->bytes_per_sample };
    jintArray arr = (*env)->NewIntArray(env, 3);
    if (arr) (*env)->SetIntArrayRegion(env, arr, 0, 3, vals);
    return arr;
}

JNIEXPORT jint JNICALL
Java_com_personal_flacdriveplayer_WavpackNative_readPcm(
        JNIEnv *env, jobject thiz, jlong handle_ptr, jbyteArray out_pcm) {
    (void) thiz;
    WvDecoder *dec = (WvDecoder *) (intptr_t) handle_ptr;
    if (!dec || !dec->ctx) return -1;
    if (dec->eof) return 0;
    dec->stream->env = env;

    jsize cap = (*env)->GetArrayLength(env, out_pcm);
    int frame_bytes = dec->channels * dec->bytes_per_sample;
    if (frame_bytes <= 0 || cap < frame_bytes) return -1;

    int max_frames = cap / frame_bytes;
    if (max_frames > dec->max_frames) max_frames = dec->max_frames;

    uint32_t unpacked = WavpackUnpackSamples(dec->ctx, dec->sample_buf, (uint32_t) max_frames);
    if (dec->stream->error) return READ_ERROR;
    if (unpacked == 0) {
        dec->eof = 1;
        return 0;
    }

    int out_bytes = (int) unpacked * frame_bytes;
    pack_samples_le(dec->sample_buf, dec->out_buf, (int) unpacked, dec->channels, dec->bytes_per_sample);
    (*env)->SetByteArrayRegion(env, out_pcm, 0, out_bytes, (const jbyte *) dec->out_buf);
    return out_bytes;
}

JNIEXPORT void JNICALL
Java_com_personal_flacdriveplayer_WavpackNative_close(JNIEnv *env, jobject thiz, jlong handle_ptr) {
    (void) thiz;
    WvDecoder *dec = (WvDecoder *) (intptr_t) handle_ptr;
    if (!dec) return;
    if (dec->stream) dec->stream->env = env;
    if (dec->ctx) WavpackCloseFile(dec->ctx);
    stream_free(env, dec->stream);
    free(dec->sample_buf);
    free(dec->out_buf);
    free(dec);
}

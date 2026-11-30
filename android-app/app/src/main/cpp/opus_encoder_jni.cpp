#include <jni.h>
#include <cstdint>
#include <cstring>
#include <new>

#ifdef HAVE_LIBOPUS
#include <opus.h>
#endif

namespace {

constexpr int32_t kSampleRateHz = 16000;
constexpr int32_t kChannels = 1;
constexpr int32_t kFrameSamples = 320;      // 20 ms at 16 kHz
constexpr int32_t kTargetBitrateBps = 20000; // 20 kbps VBR
constexpr int32_t kComplexity = 5;
constexpr int32_t kMaxPacketBytes = 512;

struct NativeOpusContext {
#ifdef HAVE_LIBOPUS
    OpusEncoder* encoder = nullptr;
#else
    int32_t bitrate_bps = kTargetBitrateBps;
#endif
};

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_livetranslate_mobile_audio_NativeOpusBridge_nativeCreateEncoder(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jint sample_rate,
    jint channels,
    jint bitrate_bps
) {
    if (sample_rate != kSampleRateHz || channels != kChannels || bitrate_bps < 6000 ||
        bitrate_bps > 64000) {
        return 0L;
    }

    auto* ctx = new (std::nothrow) NativeOpusContext();
    if (ctx == nullptr) {
        return 0L;
    }

#ifdef HAVE_LIBOPUS
    int err = OPUS_OK;
    ctx->encoder = opus_encoder_create(sample_rate, channels, OPUS_APPLICATION_VOIP, &err);
    if (err != OPUS_OK || ctx->encoder == nullptr) {
        delete ctx;
        return 0L;
    }
    opus_encoder_ctl(ctx->encoder, OPUS_SET_BITRATE(bitrate_bps));
    opus_encoder_ctl(ctx->encoder, OPUS_SET_VBR(1));
    opus_encoder_ctl(ctx->encoder, OPUS_SET_COMPLEXITY(kComplexity));
    // DTX disabled because Silero VAD already gates silence on-device
    opus_encoder_ctl(ctx->encoder, OPUS_SET_DTX(0));
#else
    ctx->bitrate_bps = bitrate_bps;
#endif

    return reinterpret_cast<jlong>(ctx);
}

JNIEXPORT jint JNICALL
Java_com_livetranslate_mobile_audio_NativeOpusBridge_nativeEncodeFrame(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jshortArray pcm_input,
    jbyteArray opus_output
) {
    if (handle == 0L || pcm_input == nullptr || opus_output == nullptr) {
        return -1;
    }
    if (env->GetArrayLength(pcm_input) < kFrameSamples) {
        return -2;
    }
    const jsize out_cap = env->GetArrayLength(opus_output);
    if (out_cap < kMaxPacketBytes) {
        return -3;
    }

    auto* ctx = reinterpret_cast<NativeOpusContext*>(handle);
    jshort pcm_buf[kFrameSamples];
    env->GetShortArrayRegion(pcm_input, 0, kFrameSamples, pcm_buf);

    uint8_t out_buf[kMaxPacketBytes];
    int32_t encoded_len = 0;

#ifdef HAVE_LIBOPUS
    encoded_len = opus_encode(
        ctx->encoder,
        reinterpret_cast<const opus_int16*>(pcm_buf),
        kFrameSamples,
        out_buf,
        kMaxPacketBytes
    );
    if (encoded_len <= 0) {
        return encoded_len;
    }
#else
    // Compact 50-byte deterministic placeholder packet when third_party/opus is not vendored
    constexpr int32_t kStubPacketBytes = 50;
    out_buf[0] = 0x78;  // Opus TOC header byte (20 ms mono SILK/CELT)
    for (int32_t i = 1; i < kStubPacketBytes; ++i) {
        const int32_t sample_idx = (i * 6) % kFrameSamples;
        out_buf[i] = static_cast<uint8_t>((pcm_buf[sample_idx] >> 8) & 0xFF);
    }
    encoded_len = kStubPacketBytes;
    (void)ctx;
#endif

    env->SetByteArrayRegion(
        opus_output,
        0,
        encoded_len,
        reinterpret_cast<const jbyte*>(out_buf)
    );
    return encoded_len;
}

JNIEXPORT void JNICALL
Java_com_livetranslate_mobile_audio_NativeOpusBridge_nativeDestroyEncoder(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    if (handle == 0L) {
        return;
    }
    auto* ctx = reinterpret_cast<NativeOpusContext*>(handle);
#ifdef HAVE_LIBOPUS
    if (ctx->encoder != nullptr) {
        opus_encoder_destroy(ctx->encoder);
        ctx->encoder = nullptr;
    }
#endif
    delete ctx;
}

}  // extern "C"

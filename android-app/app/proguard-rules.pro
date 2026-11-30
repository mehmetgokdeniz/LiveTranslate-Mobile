# ==============================================================================
# LiveTranslate Mobile — Release R8 / ProGuard Hardening Rules (PROD_CONFIG PRF-02)
# ==============================================================================
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-dontnote kotlinx.serialization.AnnotationsKt

# Preserve kotlinx.serialization generated serializers & network/domain DTOs
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class * {
    public static kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.livetranslate.mobile.network.**$$serializer { *; }
-keepclassmembers class com.livetranslate.mobile.network.** {
    *** Companion;
}
-keep enum com.livetranslate.mobile.domain.model.** { *; }

# Preserve JNI libopus encoder entrypoints (OpusBridge -> liblivetranslate_opus.so)
-keep class com.livetranslate.mobile.audio.OpusBridge {
    native <methods>;
    public <methods>;
}

# Preserve ONNX Runtime Android JNI classes (Silero VAD Lite v5)
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# Preserve Google Play Billing Library v7 & Room Entities/DAOs
-keep class com.android.billingclient.api.** { *; }
-keep class com.livetranslate.mobile.data.local.** { *; }

# PROD_CONFIG SEC-02: Strip verbose/debug/info Android Log calls in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

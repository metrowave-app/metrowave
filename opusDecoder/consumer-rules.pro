# Proguard rules specific to the Opus extension.

# This prevents the names of native methods from being obfuscated.
-keep,includedescriptorclasses class androidx.media3.decoder.opus.** {
    native <methods>;
}

# DefaultRenderersFactory loads this constructor by class name.
-keep class androidx.media3.decoder.opus.LibopusAudioRenderer {
    public <init>(android.os.Handler, androidx.media3.exoplayer.audio.AudioRendererEventListener, androidx.media3.exoplayer.audio.AudioSink);
}

# JNI_OnLoad looks up this exact class name and method descriptor.
-keep class androidx.media3.decoder.SimpleDecoderOutputBuffer {
    *;
}

# GeckoView ships its own consumer rules; tor-android and WireGuard call back from native code.
-keep class org.torproject.jni.** { *; }
-keep class com.wireguard.** { *; }
-dontwarn org.torproject.**
-dontwarn com.wireguard.**

# No-op stand-in for Google's Firelog transport (src/main/java/com/google/android/datatransport),
# which ML Kit's logger calls by name at start-up. Kept whole, under its own names, so those calls
# always resolve and the APK can be checked for the stub.
-keep class com.google.android.datatransport.** { *; }
# The excluded transport-runtime used to carry com.google.auto.value:auto-value-annotations into the
# build; MediaPipe's option classes are annotated with @AutoValue. The annotation is compile-time
# only (RetentionPolicy.CLASS), nothing reads it on the phone, so R8 may ignore its absence.
-dontwarn com.google.auto.value.**

# NewPipeExtractor and Rhino (YouTube streams, download/YouTube.kt). Rhino is a desktop JavaScript
# engine: java.beans and javax.script do not exist on Android and are only reached from code paths
# the extractor never takes. Rhino and the extractor load classes by name, so they are kept whole.
-dontwarn java.beans.**
-dontwarn javax.script.**
-keep class org.mozilla.javascript.** { *; }
-dontwarn org.mozilla.javascript.**
-keep class org.schabi.newpipe.extractor.** { *; }

# ML Kit (built-in Gemini Nano via AICore) finds its parts by name at start-up: MlKitInitProvider
# reads registrar class names from the merged manifest and calls their no-argument constructors.
# R8 removed those constructors, so in release builds ML Kit failed to start and Dhaal reported
# "built-in AI not available" on phones that have it (found on a Motorola Edge 70 Pro, 0.2.1).
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
-keep class com.google.mlkit.** { *; }
-keep class com.google.firebase.components.** { *; }
-dontwarn com.google.mlkit.**
# MediaPipe's LLM engine (the downloadable model) is called back from native code by name.
-keep class com.google.mediapipe.** { *; }
-dontwarn com.google.mediapipe.**

# PdfBox-Android (PDF tools): optional pieces never used (JPEG 2000 decoder, public-key encryption);
# its security handlers and filters are looked up by reflection.
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
-dontwarn javax.xml.bind.**
-keep class com.tom_roush.pdfbox.pdmodel.encryption.** { *; }
-keep class com.tom_roush.pdfbox.filter.** { *; }

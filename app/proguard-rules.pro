# GeckoView ships its own consumer rules; tor-android and WireGuard call back from native code.
-keep class org.torproject.jni.** { *; }
-keep class com.wireguard.** { *; }
-dontwarn org.torproject.**
-dontwarn com.wireguard.**

# NewPipeExtractor and Rhino (YouTube streams, download/YouTube.kt). Rhino is a desktop JavaScript
# engine: java.beans and javax.script do not exist on Android and are only reached from code paths
# the extractor never takes. Rhino and the extractor load classes by name, so they are kept whole.
-dontwarn java.beans.**
-dontwarn javax.script.**
-keep class org.mozilla.javascript.** { *; }
-dontwarn org.mozilla.javascript.**
-keep class org.schabi.newpipe.extractor.** { *; }

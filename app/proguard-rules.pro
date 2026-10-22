# GeckoView ships its own consumer rules; tor-android and WireGuard call back from native code.
-keep class org.torproject.jni.** { *; }
-keep class com.wireguard.** { *; }
-dontwarn org.torproject.**
-dontwarn com.wireguard.**

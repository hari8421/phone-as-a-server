-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# LibVLC locates classes, fields and event factories by name through JNI.
-keep class org.videolan.libvlc.** { *; }
-keep interface org.videolan.libvlc.** { *; }

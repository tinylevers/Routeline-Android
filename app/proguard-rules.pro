# Routeline Android R8 / ProGuard Rules

# Keep Protobuf Java/Kotlin Lite generated GTFS-Realtime messages (in addition to consumer rules)
-keep class com.google.transit.realtime.** { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
    public static *** parseFrom(...);
    public static *** newBuilder(...);
    public static *** getDefaultInstance();
}

# Keep kotlinx.serialization generated serializers and @Serializable models across :core and :app
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class dev.kosuke.routeline.**$$serializer { *; }
-keepclassmembers class dev.kosuke.routeline.** {
    *** Companion;
}
-keepclasseswithmembers class dev.kosuke.routeline.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep MapLibre Native Android JNI classes and callbacks
-keep class org.maplibre.android.** { *; }
-keep class org.maplibre.geojson.** { *; }
-dontwarn org.maplibre.**

# Keep AndroidX WorkManager workers instantiated by reflection
-keep class dev.kosuke.routeline.watch.RouteWatchWorker { *; }
-keep class dev.kosuke.routeline.watch.DepartureReminderWorker { *; }

# Optional OkHttp / Kotlin platform classes not present on Android
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

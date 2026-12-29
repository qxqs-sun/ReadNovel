# Keep kotlinx.serialization generated serializers used by backup / IR JSON
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.readnovel.app.**$$serializer { *; }
-keepclassmembers class com.readnovel.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.readnovel.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room generated implementations
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-dontwarn org.jsoup.**

# Room Database
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao class * { *; }
-keep @androidx.room.Dao interface * { *; }
-dontwarn androidx.room.paging.**
-keep class androidx.room.RoomMasterTable
-keep class * implements androidx.room.RoomDatabase$Callback
-keep class * extends androidx.room.migration.Migration

# SQLCipher
-keep class net.sqlcipher.** { *; }
-keep class net.sqlcipher.database.** { *; }
-keep class net.zetetic.** { *; }
-dontwarn net.sqlcipher.**

# ONNX Runtime (Wake Word & Embedding)
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# Llamatik / Native JNI & Brain
-keep class com.llamatik.** { *; }
-keep class com.jarvis.mobile.brain.** { *; }
-keep class * { native <methods>; }

# Voice, Wake Word & Verifiers
-keep class com.jarvis.mobile.voice.** { *; }
-keep interface com.jarvis.mobile.voice.** { *; }

# Jarvis Domain Models, Entities & Backup Serializer
-keep class com.jarvis.mobile.data.local.entity.** { *; }
-keep class com.jarvis.mobile.domain.model.** { *; }
-keep class com.jarvis.mobile.data.backup.** { *; }
-keep class com.jarvis.mobile.domain.brain.** { *; }
-keep class com.jarvis.mobile.voice.model.** { *; }

# Keep Enum classes & Serializable
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep annotations and attributes
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep native methods
-keepclasseswithmembernames class * {
    native <methods>;
}

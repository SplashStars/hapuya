# App-specific R8 rules.

# On-phone AI engine (LiteRT-LM): its classes are reached from native code.
-keep class com.google.ai.edge.litertlm.** { *; }
-keepclasseswithmembernames class * { native <methods>; }

# Keep line numbers so crash reports (Play vitals, Crashes.kt) point to real lines;
# Play deobfuscates with the mapping file uploaded alongside the bundle.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# WorkManager (brought in by the Mobile Ads SDK) opens its Room database by reflection.
# Found on the S22+ (19 Nov 2026): the shrunk release build crashed at start without these.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class androidx.work.impl.** { *; }
-keep class androidx.startup.** { *; }
-keep class * implements androidx.startup.Initializer { <init>(); }

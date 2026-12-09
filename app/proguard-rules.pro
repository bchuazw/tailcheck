# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.tailcheck.data.** { *** Companion; }
-keepclasseswithmembers class com.tailcheck.data.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.tailcheck.data.**$$serializer { *; }
# Seeker Connect / MWA
-keep class com.solanamobile.** { *; }
-dontwarn com.google.errorprone.annotations.**
# WorkManager / Room: generated database classes are created reflectively
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class androidx.work.impl.WorkDatabase_Impl { *; }
# Glance widget receiver and ML Kit are referenced from the manifest / reflectively
-keep class com.tailcheck.widget.** { *; }
# ML Kit barcode scanning registers its components reflectively
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_barcode.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_common.** { *; }
-keep class com.google.firebase.components.** { *; }
-dontwarn com.google.mlkit.**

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

# Keep zero-argument constructors for Jetpack Glance ActionCallback classes
-keep class * implements androidx.glance.appwidget.action.ActionCallback {
    public <init>();
}

# Preserve Firestore data models used with toObject/toObjects reflection
-keepclassmembers class com.example.data.cloud.** {
    public *;
}

# Preserve Room database implementation and entities
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }


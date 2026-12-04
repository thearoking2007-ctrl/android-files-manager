# Proguard / R8 rules for Files App

# Media3 / ExoPlayer
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Coil Image Loader
-keep class coil.** { *; }
-dontwarn coil.**

# Data Models
-keepclassmembers class com.clean.files.data.model.** { *; }

# Keep AndroidX & Material UI components
-keep class com.google.android.material.** { *; }
-dontwarn com.google.android.material.**

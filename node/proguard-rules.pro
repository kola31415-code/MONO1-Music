# jaudiotagger discovers some format/tag handlers dynamically.
# Keep its public and internal implementation intact so MP3 tag reading,
# lyrics and artwork editing continue to work after R8 shrinking.
-keep class org.jaudiotagger.** { *; }

# jaudiotagger has optional desktop Java Sound integrations that are not
# used by the Android app. Android does not provide javax.sound.sampled.
-dontwarn javax.sound.sampled.**

# Optional desktop-only jaudiotagger code paths are not present on Android.
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.swing.**
-dontwarn sun.security.action.**

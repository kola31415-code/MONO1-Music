# Keep the MP3 reader and ID3 metadata implementation used by the editor.
# Other jaudiotagger format readers (FLAC, OGG, WAV, etc.) are not needed
# for tag editing and can be removed by R8.
-keep,allowoptimization class org.jaudiotagger.audio.AudioFileIO { *; }
-keep,allowoptimization class org.jaudiotagger.audio.mp3.** { *; }
-keep,allowoptimization class org.jaudiotagger.audio.generic.** { *; }
-keep,allowoptimization class org.jaudiotagger.audio.exceptions.** { *; }
-keep,allowoptimization class org.jaudiotagger.tag.* { *; }
-keep,allowoptimization class org.jaudiotagger.tag.id3.** { *; }
-keep,allowoptimization class org.jaudiotagger.tag.images.** { *; }

# Optional desktop-only jaudiotagger code paths are absent on Android.
-dontwarn javax.sound.sampled.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.swing.**
-dontwarn sun.security.action.**

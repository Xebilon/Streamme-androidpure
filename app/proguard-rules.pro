# The code is open, so there is nothing to hide. Some classes are still joined: mapping.txt, kept with each release's
# build, turns a problem report back into the names and lines of the code
-dontobfuscate
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# VLC and FFmpeg are called from their own (native) code
-keep class org.videolan.** { *; }
-keep class org.jellyfin.** { *; }
-keep class androidx.media3.decoder.** { *; }
-dontwarn org.videolan.**

# Google's cast library finds this one by its name in the manifest
-keep class app.streamme.player.CastOptionsProvider { *; }
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# NewPipeExtractor runs YouTube's player JavaScript through Rhino.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
-dontwarn javax.script.**
-dontwarn java.beans.**
-dontwarn org.ietf.jgss.**
-dontwarn javax.annotation.**
# Rhino's invokedynamic optimizer targets desktop Java (jdk.dynalink); on Android Rhino
# runs interpreted and never loads it.
-dontwarn jdk.dynalink.**

# Keep NewPipeExtractor, nanojson, protobuf-javalite, and InnerTube / fallback classes intact in R8.
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class com.grack.nanojson.** { *; }
-keep class com.google.protobuf.** { *; }
-keep class org.jsoup.** { *; }
-keep class com.yuno.Account** { *; }
-keep class com.yuno.InnerTube** { *; }
-keep class com.yuno.PlayerFallback** { *; }
-keep class com.yuno.AuthenticatedPlayerFallback** { *; }
-keep class org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager { *; }
-dontwarn org.schabi.newpipe.extractor.**
-dontwarn com.grack.nanojson.**
-dontwarn org.jsoup.**
-dontwarn okhttp3.**
-dontwarn okio.**

# Media3
-keep class androidx.media3.** { *; }

# Crash reports keep real class and method names and line numbers.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

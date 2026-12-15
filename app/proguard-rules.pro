# Retrofit 3 and kotlinx.serialization ship their own consumer rules; these cover what they do not.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-keep interface com.savegram.app.data.extractor.*Api { *; }

# yt-dlp wrapper: classes are read by Jackson and looked up by name.
-keep class com.yausername.** { *; }
-keep class org.apache.commons.compress.archivers.zip.** { *; }
-dontwarn java.beans.**
-dontwarn org.w3c.dom.bootstrap.**
-dontwarn org.tukaani.xz.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn org.objectweb.asm.**

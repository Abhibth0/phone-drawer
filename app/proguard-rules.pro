# Navigation routes and exported settings are (de)serialised by name.
-keepattributes *Annotation*, InnerClasses, Signature
-keepclassmembers class com.abhishek.phonedrawer.** { *** Companion; }
-keepclasseswithmembers class com.abhishek.phonedrawer.** { kotlinx.serialization.KSerializer serializer(...); }

# Archive libraries reference optional codecs that Phone Drawer does not ship.
-dontwarn org.brotli.dec.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.objectweb.asm.**
-dontwarn org.apache.commons.compress.harmony.**
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn java.nio.file.**
# zip4j looks providers up reflectively.
-keep class net.lingala.zip4j.crypto.** { *; }

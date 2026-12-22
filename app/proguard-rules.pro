# Keep the ONNX Runtime JNI bridge used by the Paradee engine
-keep class ai.onnxruntime.** { *; }

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.forge.nightforgefast.**$$serializer { *; }
-keepclassmembers class com.forge.nightforgefast.** { *** Companion; }
-keepclasseswithmembers class com.forge.nightforgefast.** { kotlinx.serialization.KSerializer serializer(...); }

# PDFBox: font/resource loading uses reflection internally
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn org.brotli.**
-dontwarn java.awt.**

# JP2/JPEG2000: optional image-only path in pdfbox; text extraction never reaches it
-dontwarn com.gemalto.jp2.**

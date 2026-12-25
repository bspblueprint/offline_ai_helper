# llama.cpp calls back into this by name
-keep class com.bspblueprint.aihelper.llm.** { *; }
-keep class * implements com.bspblueprint.aihelper.llm.Pieces { *; }
# sherpa-onnx's native code reads these classes and fields by name
-keep class com.k2fsa.sherpa.onnx.** { *; }
# PdfBox-Android loads parts of itself by name
-keep class com.tom_roush.** { *; }
-dontwarn com.gemalto.jp2.**
-dontwarn com.tom_roush.**
# optional formats of Commons Compress that the app doesn't use
-dontwarn org.apache.commons.compress.**
-dontwarn org.tukaani.xz.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn org.objectweb.asm.**
-dontwarn org.osgi.**
# Google's LiteRT-LM is called back by its native code by name
-keep class com.google.ai.edge.litertlm.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-dontwarn com.google.ai.edge.**

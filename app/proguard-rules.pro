# Keep rules for release builds.

# Native JNI callbacks and bridges for on-device AI runtimes.
-keep class com.llamatik.core.platform.** { *; }
-keep interface com.llamatik.core.platform.** { *; }

-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class com.google.ai.edge.litertlm.** { *; }
-keep class com.google.ai.edge.litert.** { *; }

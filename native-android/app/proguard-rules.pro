# R8 optimises the libraries (Compose, OkHttp, Firebase). The app's own classes stay as written:
# the offline cache stores them with Gson by field name, so renaming would make saved data unreadable.
-keep class app.bliss.mobile.** { *; }
-keep class app.bliss.** { *; }
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod
# Native-backed libraries call into Java by name.
-keep class org.webrtc.** { *; }
# WebRTC 144+ finds its JNI bootstrap (org.jni_zero.JniInit) by name when the native library loads;
# without this the first call kills the app (SIGTRAP in NativeLibrary.initialize).
-keep class org.jni_zero.** { *; }
-keep class livekit.org.webrtc.** { *; }
-keep class com.google.crypto.tink.** { *; }
-keep class com.google.gson.** { *; }
-dontwarn com.google.api.client.**
-dontwarn org.joda.time.**
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**

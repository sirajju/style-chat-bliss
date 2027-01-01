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
# The hand recogniser: its native side calls into Java by name, and its messages find their fields by name.
# Its reporting classes are left out on purpose, so they are removed from the app (see build.gradle.kts).
-keep class !com.google.mediapipe.tasks.core.logging.**,com.google.mediapipe.** { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }
-dontwarn com.google.mediapipe.proto.**
-dontwarn com.google.auto.value.**
# Its logging library finds who calls it by class name while the recogniser starts; renamed, the recogniser never starts.
-keep class com.google.common.flogger.** { *; }

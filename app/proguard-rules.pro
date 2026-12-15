# Keep Room, Jsoup, and OkHttp classes intact when minification is enabled in release builds.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class app.ranobesdl.data.db.** { *; }
-dontwarn org.jsoup.**
-dontwarn okhttp3.**
-dontwarn okio.**

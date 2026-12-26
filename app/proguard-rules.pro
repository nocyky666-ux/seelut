-keep class com.seelut.app.color.NativeColorBridge { *; }
-keep class com.seelut.app.render.** { *; }
-keep class com.seelut.app.compliance.** { *; }
-keepclasseswithmembers class * {
    native <methods>;
}

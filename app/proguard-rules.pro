-keep class com.seelut.app.color.NativeColorBridge { *; }
-keep class com.seelut.app.render.** { *; }
-keep class com.seelut.app.compliance.** { *; }
-keep class com.seelut.app.mcp.** { *; }
-keep class com.seelut.app.ai.** { *; }
-keepclasseswithmembers class * {
    native <methods>;
}

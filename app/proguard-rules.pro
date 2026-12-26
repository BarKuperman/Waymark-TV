# Waymark R8 / ProGuard rules
-keep class com.waymark.tv.data.db.** { *; }
-keep class com.waymark.tv.data.prefs.** { *; }
-keep class com.waymark.tv.dream.** { *; }
-keep class com.waymark.tv.render.WaymarkPhotoSurfaceView { *; }
-keep class com.waymark.tv.render.WaymarkGlRenderer { *; }
-dontwarn java.lang.invoke.StringConcatFactory

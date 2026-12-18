# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class com.personal.mdm.** { *** Companion; }
-keepclasseswithmembers class com.personal.mdm.** { kotlinx.serialization.KSerializer serializer(...); }
# WebView JavaScript bridge
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }

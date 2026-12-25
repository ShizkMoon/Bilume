# Project-specific R8 rules. Keep this file; release and benchmark build types enable minification.

# 极验 WebView JS bridge：@JavascriptInterface 方法由 WebView 通过反射按名称调用。
-keep class app.bilume.feature.login.GeetestJsBridge { *; }
-keepclassmembers class app.bilume.feature.login.GeetestJsBridge {
    @android.webkit.JavascriptInterface <methods>;
}

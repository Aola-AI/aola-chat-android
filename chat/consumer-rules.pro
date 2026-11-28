# The chat page calls window.AolaAndroid.postMessage by name, so that method must keep its name.
-keepclassmembers class ai.aola.chat.** {
    @android.webkit.JavascriptInterface <methods>;
}
# WebView shows the page only methods that still carry @JavascriptInterface at run time, and R8
# drops annotations unless asked to keep them. R8 full mode, AGP's default, then keeps them only on
# what a rule keeps.
-keepattributes RuntimeVisibleAnnotations

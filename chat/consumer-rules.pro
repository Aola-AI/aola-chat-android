# The chat page calls window.AolaAndroid.postMessage by name, so that method must keep its name.
-keepclassmembers class ai.aola.chat.** {
    @android.webkit.JavascriptInterface <methods>;
}

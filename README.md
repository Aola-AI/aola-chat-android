# Aola Chat for Android

Show your business's Aola chat inside your Android app, in one line of Kotlin or Java.

- Android 7.0 (API 24) or later. Java 8 bytecode; use it from Kotlin or Java.
- The library has no dependencies, adds no tracking or analytics, and makes no network requests of its own. What a visitor types in the chat goes to your business's chat, as on your website.
- Only chat pages (`https://chat.aola.ai/c/<slug>`) load inside the chat. Links open outside it: `https`, `mailto` and `tel` links in the browser, Mail or Phone. Links with any other scheme are dropped.

## Install

In your module's `build.gradle.kts`:

```kotlin
implementation("ai.aola:chat:1.0.0")
```

It comes from Maven Central, so no extra repository line is needed. `ai.aola:chat` is the only official coordinates of this library; `https://github.com/Aola-AI/aola-chat-android` is the only official source.

The library adds the `INTERNET` permission and one activity (`AolaChatActivity`, not exported) to your manifest through manifest merging.

## Requirements

- Android 7.0 or later.
- An up-to-date Android System WebView. Google Play keeps it current on most phones, and the chat page needs a modern WebView (roughly version 80 or later). On a phone with an old WebView that cannot update, the chat may stay blank.

## Before you start

You need your chat's **slug**: the last part of your chat's own page link, shown in Aola under **Web chat → Install**. For a link like `https://chat.aola.ai/c/my-shop`, the slug is `my-shop`.

Your chat's own page must be switched on in Aola. If it is off, the app shows nothing to chat with.

## Open the chat

In the examples, replace `my-shop` with your chat's slug.

Kotlin:

```kotlin
import ai.aola.chat.AolaChat

button.setOnClickListener { AolaChat.open(this, "my-shop") }
```

Java:

```java
import ai.aola.chat.AolaChat;

button.setOnClickListener(v -> AolaChat.open(this, "my-shop"));
```

This opens the chat full screen in `AolaChatActivity`. The visitor closes it with the back button. Calling it with the `Application` context also works (the chat then opens in a new task). If the screen turns or Android recreates the chat, the conversation is still there: the chat page keeps it in the WebView's storage on the device.

The library loads `https://chat.aola.ai/c/<slug>` and adds three parameters: `app=1` (tells the page it runs inside an app), `ref` (see below) and `lang` (the two-letter code of the phone's language, if it has one).

An invalid slug (lower-case letters, digits and dashes only, 3 to 40 characters, starting and ending with a letter or digit) loads nothing and shows an empty screen; it never crashes.

## Embed the chat in your own screen

`AolaChatView` is an ordinary view. In a layout:

```xml
<ai.aola.chat.AolaChatView
    android:id="@+id/chat"
    android:layout_width="match_parent"
    android:layout_height="match_parent" />
```

Kotlin:

```kotlin
class SupportActivity : AppCompatActivity() {
    private lateinit var chat: AolaChatView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_support)
        chat = findViewById(R.id.chat)
        chat.load("my-shop")
    }

    override fun onDestroy() {
        chat.destroy()
        super.onDestroy()
    }
}
```

Java:

```java
chat = findViewById(R.id.chat);
chat.load("my-shop");
// ...
@Override protected void onDestroy() {
    chat.destroy();
    super.onDestroy();
}
```

Jetpack Compose:

```kotlin
@Composable
fun SupportChat(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val chat = remember { AolaChatView(context).apply { load("my-shop") } }
    DisposableEffect(chat) { onDispose { chat.destroy() } }
    AndroidView(factory = { chat }, modifier = modifier)
}
```

Call `destroy()` when you embed the view yourself: from your screen's `onDestroy` (or from `onDestroyView` in a fragment, or `DisposableEffect` in Compose). It releases the WebView, is safe to call twice, and after it the view shows nothing and never calls your card listener. `AolaChatActivity` does this for you.

Call the view's methods from the main thread. If you call `load` again with another slug, the chat reloads for it.

## Card taps

When a visitor taps an event or product card, the library tells your app. Open your own screen for it and return `true`. Return `false` (or set no listener) and the card's link opens in the browser. A listener that throws is treated like `false`, and the chat stays open.

Set the listener once, for example in `Application.onCreate`:

```kotlin
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        AolaChat.setOnCardTapListener { context, card ->
            // card.url: the item's page on your website; card.kind: "event" or "product"
            if (card.url.host != "www.my-shop.example") return@setOnCardTapListener false
            context.startActivity(ItemActivity.intent(context, card.url.path, card.kind))
            true
        }
    }
}
```

Java:

```java
AolaChat.setOnCardTapListener((context, card) -> {
    if (!"www.my-shop.example".equals(card.getUrl().getHost())) {
        return false;
    }
    context.startActivity(ItemActivity.intent(context, card.getUrl().getPath(), card.getKind()));
    return true;
});
```

Route by `card.getUrl()`, the item's page on your website: map it to your own screen the way your app already handles links to your website. It may carry extra query parameters (tracking ones, for example). Treat it as untrusted and check its host before you open one of your own screens with it. `card.getItemId()` is Aola's short id for the item, useful in your logs; it is not your catalog's id.

The listener is static: the library keeps it until you replace it, so do not capture an `Activity` in it. Use the `context` it is given (the context of the chat screen). It runs on the main thread, only while the chat is on screen and in front, and at most once a second: the page can send card messages without a tap, so extra ones are dropped. The same limit applies to links that open outside the chat.

### The card message

The chat page, opened with `app=1`, tells the library about a tap with a message of exactly four keys:

- `type`: `"aola:open"`;
- `url`: an absolute `https` address with a host;
- `item_id`: 1 to 64 characters from `a-z`, `0-9`, `_` and `-`;
- `kind`: `"event"` or `"product"`.

The whole message is at most 4 KB as JSON. The library ignores any other message: a missing or extra key, another kind, a value of the wrong type. This contract is fixed for `app=1`.

## Options

`ref` is a short label saying where in your app the chat was opened. It defaults to `android`. Use 1 to 40 characters from `a-z`, `0-9`, `_` and `-`; anything else is replaced by the default. It is sent in the page address and kept with the conversation, so never put personal data in it: no user ids, names, email addresses or phone numbers.

```kotlin
AolaChat.open(this, "my-shop", "order-help")
// or: chat.load("my-shop", "order-help")
```

## What the library does and does not do

- It shows one chat page in a WebView and passes card taps to your app.
- Only chat pages (`https://chat.aola.ai/c/<slug>`) load in the WebView, in any frame, and never in a new window or pop-up.
- Other links open outside the chat, and only `https`, `mailto` and `tel` are allowed; everything else is dropped. A link opens only after recent user activation (Android's gesture flag), at most once a second, and only while the chat is in front and visible. A link to another business's chat page opens in the browser.
- The page cannot use the camera, the microphone or the location, and cannot open a file picker: the library turns those requests down.
- If the chat page's renderer crashes, the chat view shows a retry button instead of taking your app down.
- It adds no tracking or analytics, and the library itself makes no network requests; the WebView only loads chat pages on `https://chat.aola.ai` and what they need.
- It never turns WebView debugging on. WebView debugging is a setting for your whole app (`WebView.setWebContentsDebuggingEnabled`): if you turn it on, the chat can be inspected too, so do that in debug builds only.

## Google Play Data safety

The library adds no tracking or analytics. The chat may ask the visitor for a name, an email address or a phone number, and sends what they type (including their messages) to your business's chat, as on your website. In your app's Data safety form, declare these as collected, shared with your business's Aola chat, for app functionality and not for tracking:

- Name
- Email address
- Phone number
- Messages (other in-app messages)

You make the declaration for your app; check it against what your chat actually asks for.

## Security

- Only chat pages load in the WebView, in any frame. Other links open outside (https, mailto and tel only).
- Card links are untrusted: check `card.getUrl().getHost()` before you open your own screen.
- Camera, microphone, location and file pickers are denied; pop-ups are refused.
- A crash of the chat page's renderer never kills your app.
- Report vulnerabilities privately, see [SECURITY.md](SECURITY.md).
- `https://github.com/Aola-AI/aola-chat-android` is the only official source, and `ai.aola:chat` the only official coordinates.

## Test on a real phone

WebViews behave differently on emulators and real phones, especially with links that try to open a new window. Before you ship, on a real Android phone:

- [ ] Open the chat in your app and ask the bot for an event or a product.
- [ ] Tap a card. Your own screen opens, or the browser opens if the link is not one of yours.
- [ ] Tap a link in a bot reply, and "Powered by Aola". Each opens outside the chat, and the chat stays where it was.
- [ ] Tap a `mailto:` or `tel:` link, if the bot shows one. Mail or Phone opens.
- [ ] Turn the phone sideways and back: the conversation is still there.
- [ ] Press back: the chat closes. Open it again: the conversation is still there.
- [ ] Open the keyboard on a small phone: the message box stays visible above it.
- [ ] On a phone with no mail app, tap a `mailto:` link. The app does not crash.
- [ ] Turn the network off, open the chat: a retry button shows. Turn it on and tap retry: the chat appears.

## Live test (for contributors)

The unit tests run offline. One extra instrumented test talks to a real chat page and is skipped unless you give it a slug. It only reads the page and never sends a message; do not change it to send one in a real chat.

```sh
./gradlew :chat:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.aolaTestSlug=<slug>
```

The checks CI runs:

```sh
./gradlew :chat:check assembleRelease :sample:assembleDebug
```

A runnable sample is in [`sample/`](sample).

## License

MIT, see [LICENSE](LICENSE).

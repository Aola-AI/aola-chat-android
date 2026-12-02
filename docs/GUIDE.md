# Aola Chat guide

The details behind the [README](../README.md): everything about showing the chat, card taps, signed-in customers, options, privacy and testing.

## Requirements

- Android 7.0 (API 24) or later. Java 8 bytecode; use it from Kotlin or Java.
- Your app must compile with `compileSdk` 35 or later (Google Play already requires apps to target 35 or later). With an older `compileSdk`, the build stops at `checkReleaseAarMetadata`.
- An up-to-date Android System WebView. Google Play keeps it current on most phones, and the chat page needs a modern WebView (roughly version 80 or later). On a phone with an old WebView that cannot update, the chat may stay blank.
- The library has no dependencies, adds no tracking or analytics, and makes no network requests of its own. What a visitor types in the chat goes to your business's chat, as on your website.
- Only chat pages (`https://chat.aola.ai/c/<slug>`) load inside the chat. Links open outside it: `https`, `mailto` and `tel` links in the browser, Mail or Phone. Links with any other scheme are dropped.

## Install

In your module's `build.gradle.kts`:

```kotlin
implementation("ai.aola:chat:1.1.0")
```

It comes from Maven Central, so no extra repository line is needed. `ai.aola:chat` is the only official coordinates of this library; `https://github.com/Aola-AI/aola-chat-android` is the only official source.

The library adds the `INTERNET` permission and one activity (`AolaChatActivity`, not exported) to your manifest through manifest merging.

It also brings its own R8 (ProGuard) rules: if your app shrinks its release build, it needs no rule of its own for the chat.

## Before you start

You need your chat's **slug**: the last part of your chat's own page link, shown in Aola under **Web chat → Install**. For a link like `https://chat.aola.ai/c/my-shop`, the slug is `my-shop`.

Your chat's own page must be switched on in Aola. If it is off, the app shows nothing to chat with.

Hard-code your slug in your app. Never take it from a deep link, a push message or an intent extra: anyone could then open another business's chat inside your app.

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

The library loads `https://chat.aola.ai/c/<slug>` and adds three parameters: `app=1` (tells the page it runs inside an app), `ref` (see [Options](#options)) and `lang` (the two-letter code of the phone's language, if it has one).

A slug is 3 to 40 characters: lower-case letters, digits and dashes, starting and ending with a letter or digit. An invalid slug loads nothing and shows an empty screen; it never crashes.

A runnable sample is in [`sample/`](../sample).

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
public class SupportActivity extends AppCompatActivity {
    private AolaChatView chat;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_support);
        chat = findViewById(R.id.chat);
        chat.load("my-shop");
    }

    @Override
    protected void onDestroy() {
        chat.destroy();
        super.onDestroy();
    }
}
```

Jetpack Compose:

```kotlin
@Composable
fun SupportChat(modifier: Modifier = Modifier) {
    AndroidView(
        factory = { AolaChatView(it).apply { load("my-shop") } },
        modifier = modifier,
        onRelease = { it.destroy() },
    )
}
```

`update` runs again on every recomposition. Calling `load` again with the same slug and options changes nothing, so `load()` may go in `factory` or in `update`; put it in `update` when its arguments can change, such as a signed-in customer's token (see [Signed-in customers](#signed-in-customers)).

Call `destroy()` when you embed the view yourself: from your screen's `onDestroy` (or from `onDestroyView` in a fragment, or `onRelease` in Compose). It releases the WebView, is safe to call twice, and after it the view shows nothing and never calls your card listener. `AolaChatActivity` does this for you.

Call the view's methods from the main thread. If you call `load` again with another slug, or other options (another `ref` or token), the chat reloads for it: the previous chat's page is closed first, nothing shows or acts until the new chat's own page has drawn, and there is no going back to the previous one. Calling it again with the same slug and options changes nothing: the conversation stays as it is, and a chat still loading keeps loading. Only after a failed load, or once the chat has been loading for 10 seconds, does a repeat call start it again. A chat that has not shown after 10 seconds also gets a retry button, while it goes on loading.

## Card taps

When a visitor taps an event or product card, the library tells your app. Open your own screen for it and return `true`. Return `false` (or set no listener) and the card's link opens in the browser (or nowhere, if it is a link your own app would open). A listener that throws is treated like `false`, and the chat stays open.

Set the listener once, in `Application.onCreate`:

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

The listener is static: the library keeps it until you replace it, so do not capture an `Activity` in it. Use the `context` it is given (the context of the chat screen). It runs on the main thread, only while the visitor can see the chat, and at most once a second: the page can send card messages without a tap, so extra ones are dropped. The same limits apply to links that open outside the chat.

The chat counts as seen while its window is in front (no dialog, other screen or app over it), the screen is on, the chat is at least 100 dp wide and 48 dp high, at least half of it is on screen (not scrolled away or moved off the side) and not under an opaque view, and it is not faded out (the alpha of the view and its parents together is at least 0.5). The library notices your own views with an opaque background drawn over the chat, but not every cover: not a rounded or see-through sheet or drawer, for example, nor Compose content drawn over it, nor (before Android 10) a view that a layout with its own drawing order draws over it. While a screen of your own covers the chat, make the chat view `INVISIBLE` or `GONE`, or destroy it.

### The card message

The chat page, opened with `app=1`, tells the library about a tap with a message of exactly four keys:

- `type`: `"aola:open"`;
- `url`: an absolute `https` address with a host, RFC 3986 characters only (anything else percent-encoded);
- `item_id`: 1 to 64 characters from `a-z`, `0-9`, `_` and `-`;
- `kind`: `"event"` or `"product"`.

The whole message is at most 4096 characters of JSON. The library ignores any other message: a missing or extra key, another kind, a value of the wrong type. This contract is fixed for `app=1`.

## Signed-in customers

If your app has customer accounts, the chat can know who the customer is, so the bot never asks for their name, phone or email. Your server vouches for the customer with a short-lived signed token, and the app passes it to the chat.

1. In Aola: **Web chat → Install → Signed-in customers → Create secret** (org owners and admins). The secret stays on your server, never in the app.
2. Your server signs a token. Node sample:

   ```js
   const token = jwt.sign({ sub, name, email, phone }, process.env.AOLA_SECRET, { algorithm: 'HS256', expiresIn: '1h' })
   ```

   The rules:
   - `sub` is required, 1 to 128 characters;
   - `exp` is required and at most 24 hours ahead (use 1 hour);
   - `name` at most 100 characters, `email` at most 254, `phone` at most 32; a claim that breaks its cap is dropped;
   - the whole token is at most 4096 bytes;
   - HS256 only;
   - the key is the whole secret string, as UTF-8 bytes.
3. The app fetches a **fresh token every time it opens the chat**, because tokens are short-lived.

   Kotlin:

   ```kotlin
   lifecycleScope.launch {
       val token = api.chatToken()
       AolaChat.open(this@MainActivity, "my-shop", AolaChat.Options().userToken(token))
   }
   ```

   Embedded in your own screen:

   ```kotlin
   chat.load("my-shop", AolaChat.Options().userToken(token))
   ```

   Java:

   ```java
   api.chatToken(token ->
           AolaChat.open(this, "my-shop", new AolaChat.Options().userToken(token)));
   ```

   ```java
   chat.load("my-shop", new AolaChat.Options().userToken(token));
   ```

   Jetpack Compose, with the token in `update` so that a token fetched later reaches the chat:

   ```kotlin
   AndroidView(
       factory = { AolaChatView(it) },
       update = { it.load("my-shop", AolaChat.Options().userToken(token)) },
       onRelease = { it.destroy() },
   )
   ```

   (`api.chatToken` stands for your own call to your server.)
4. When the customer signs out, stop passing their token, then call `AolaChat.signOut(context)`:

   ```kotlin
   AolaChat.signOut(context)
   ```

   ```java
   AolaChat.signOut(context);
   ```

   Call it from any thread; it returns at once. It drops the pages of open chats, waits up to 2 seconds for them to be gone, then clears what chat.aola.ai stored in the app's WebView. Open chats reload as guests, and chats opened meanwhile wait until the clear is done. Call it in the app process that shows the chat.

The details:

- The token travels after `#` (`#id=<token>`), so it is not part of the page request and never appears in web server or proxy logs. The chat page sends it to Aola only to sign the customer in. The library never logs it and never puts it in the Intent's address.
- A new token reloads the chat; the same slug and token again change nothing, so `load` is safe to call from Compose `update`.
- The full-screen chat uses the token only when it opens. After a rotation, after Android recreates it, or when it is brought back from Recents, it shows the chat stored on the device and the token is not sent again.
- No token (null), or one that is not JWT-shaped (three base64url parts) or is over 4096 characters, signs no one in: the chat stored on the device shows (a guest chat if none is stored). To sign a customer out, call `signOut`.
- A token Aola refuses leaves the chat as it was.
- A session lasts 24 hours on Aola's side and renews with each fresh token.
- Never put the token or user data in `ref`.

## Options

`ref` is a short label saying where in your app the chat was opened. It defaults to `android`. Use 1 to 40 characters from `a-z`, `0-9`, `_` and `-`; anything else is replaced by the default. It is sent in the page address and kept with the conversation, so never put personal data in it: no user ids, names, email addresses or phone numbers.

```kotlin
AolaChat.open(this, "my-shop", AolaChat.Options().ref("order-help"))
// or: chat.load("my-shop", AolaChat.Options().ref("order-help"))
```

`open(context, slug, "order-help")` and `load(slug, "order-help")`, with the label as a string, still work. Because two methods now take a third argument, `open(context, slug, null)` and `load(slug, null)` no longer compile: write `open(context, slug)` or `load(slug)`.

## What the library does and does not do

- It shows one chat page in a WebView and passes card taps to your app.
- Only chat pages (`https://chat.aola.ai/c/<slug>`) load in the WebView, only in its main frame, and never in a new window or pop-up. The chat page uses no frames, so no frame loads a page from the network.
- Other links open outside the chat, and only `https`, `mailto` and `tel` are allowed; everything else is dropped. A link opens only after recent user activation (Android's gesture flag), at most once a second, and only while the visitor can see the chat. A link the visitor taps to another business's chat page opens in the browser; a redirect or a script navigation to one without a recent user action stays in the chat.
- A link, or a card your listener leaves to the browser, is dropped when your own app would open it (one of your App Links, for example): the page never starts your app's own screens. Card taps reach your listener first, and that is where your app opens its own screens.
- The page cannot use the camera, the microphone or the location, and cannot open a file picker: the library turns those requests down.
- It checks and bounds everything it receives from the page. From Android 8 on, it survives a crash of the chat page's renderer: the chat shows a retry button. On Android 7 the renderer runs inside your app's process, so a renderer crash ends the app.
- It can't keep a misbehaving page from exhausting your app's memory, because an in-process WebView copies what the page sends into your app. Android also shares one WebView renderer among all of your app's WebViews: give your other WebViews an `onRenderProcessGone` handler too, or a renderer crash ends your app.
- It adds no tracking or analytics, and the library itself makes no network requests; the WebView only loads chat pages on `https://chat.aola.ai` and what they need.
- It never turns WebView debugging on. WebView debugging is a setting for your whole app (`WebView.setWebContentsDebuggingEnabled`): if you turn it on, the chat can be inspected too, so do that in debug builds only.
- It does not hide the chat from screenshots or from the Recents thumbnails. If your app hides its own screens with `FLAG_SECURE`, hide the chat too: from an `ActivityLifecycleCallbacks` registered in your `Application`, add `WindowManager.LayoutParams.FLAG_SECURE` to the window of each `AolaChatActivity` in `onActivityCreated`.

## Google Play Data safety

The library adds no tracking or analytics. The chat may ask the visitor for a name, an email address or a phone number, and sends what they type (including their messages) to your business's chat, as on your website. When your app passes a `userToken`, the name, email address, phone number and user id (`sub`) in it are sent to your business's chat too. In your app's Data safety form, declare these as collected, for app functionality, encrypted in transit, and not used for advertising or analytics:

- Name (Personal info)
- Email address (Personal info)
- Phone number (Personal info)
- User IDs (Personal info)
- Messages (other in-app messages)

You fill in the form for your app; check it against what your chat actually asks for.

## Security

- Only chat pages load in the WebView, and only in its main frame. Other links open outside (https, mailto and tel only), never in your own app, and only while the chat can be seen.
- Card links are untrusted: check `card.getUrl().getHost()` before you open your own screen.
- Camera, microphone, location and file pickers are denied; pop-ups are refused.
- From Android 8 on, the chat survives a crash of its page's renderer. A misbehaving page can still exhaust your app's memory, and the renderer is shared with your app's other WebViews (see above).
- Report vulnerabilities privately, see [SECURITY.md](../SECURITY.md).
- `https://github.com/Aola-AI/aola-chat-android` is the only official source, and `ai.aola:chat` the only official coordinates.

## Test on a real phone

WebViews behave differently on emulators and real phones, especially with links that try to open a new window. Before you ship, on a real Android phone:

- [ ] Open the chat in your app and ask the bot for an event or a product.
- [ ] Tap a card. Your own screen opens, or the browser opens if the link is not one of yours.
- [ ] Tap a link in a bot reply, and "Powered by Aola". Each opens outside the chat, and the chat stays where it was.
- [ ] Tap a `mailto:` or `tel:` link, if the bot shows one. Mail or Phone opens.
- [ ] Turn the phone sideways and back: the conversation is still there.
- [ ] Open the chat signed in: the bot never asks for your name, phone or email.
- [ ] Turn the phone: still the signed-in chat.
- [ ] Sign out, then open the chat: it is empty.
- [ ] Press back: the chat closes. Open it again: the conversation is still there.
- [ ] Open the keyboard on a small phone: the message box stays visible above it.
- [ ] On a phone with no mail app, tap a `mailto:` link. The app does not crash.
- [ ] Turn the network off, open the chat: a retry button shows. Turn it on and tap retry: the chat appears.

## For contributors

The unit tests run offline. One extra instrumented test talks to a real chat page and is skipped unless you give it a slug. It only reads the page and never sends a message; do not change it to send one in a real chat.

```sh
./gradlew :chat:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.aolaTestSlug=<slug>
```

The checks CI runs (it also runs the instrumented tests on an emulator):

```sh
./gradlew :chat:check assembleRelease :chat:javaDocReleaseJar :chat:sourceReleaseJar \
  :sample:assembleDebug :sample:lint :sample:verifyMinifiedBridge
```

`verifyMinifiedBridge` builds the sample shrunk by R8 with only the library's own rules, and fails unless the card bridge kept its `@JavascriptInterface` annotation.

Every dependency is checked against `gradle/verification-metadata.xml`. After a dependency or plugin bump, regenerate it with an emulator running, and review the diff:

```sh
./gradlew --write-verification-metadata sha256 help :chat:check assembleRelease :chat:javaDocReleaseJar \
  :chat:sourceReleaseJar :sample:assembleDebug :sample:lint :sample:verifyMinifiedBridge \
  :chat:generateMetadataFileForMavenPublication :chat:connectedDebugAndroidTest
```

AGP's `aapt2` is a different file on Linux, macOS and Windows, and Gradle records only the one for the system it runs on: after an AGP bump, regenerate on Linux too (CI runs on Linux).

## License

MIT, see [LICENSE](../LICENSE).

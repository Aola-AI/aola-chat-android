# Aola Chat for Android

Show your business's Aola chat inside your Android app, in one line of Kotlin or Java.

## Requirements

Android 7.0 (API 24) or later, with an up-to-date Android System WebView. Your app must compile with `compileSdk` 35 or later.

## Install

```kotlin
implementation("ai.aola:chat:1.1.0")
```

It comes from Maven Central. `ai.aola:chat` is the only official coordinates of this library.

## Open the chat

Replace `my-shop` with your chat's slug (the last part of your chat page link, like `https://chat.aola.ai/c/my-shop`).

```kotlin
AolaChat.open(this, "my-shop")
```

```java
AolaChat.open(this, "my-shop");
```

## Signed-in customers

If your app has customer accounts, pass your server's token for the signed-in customer and the bot already knows who they are. Call `signOut` when they sign out.

```kotlin
AolaChat.open(this, "my-shop", AolaChat.Options().userToken(token))

AolaChat.signOut(context)
```

Setup, the token and the sign-out details are in the [guide](docs/GUIDE.md#signed-in-customers).

## Card taps

When a visitor taps an event or product card, you can open your own screen. Return `true` if you did; return `false` and the link opens in the browser. Set the listener once, in `Application.onCreate`:

```kotlin
AolaChat.setOnCardTapListener { context, card ->
    if (card.url.host != "www.my-shop.example") return@setOnCardTapListener false
    context.startActivity(ItemActivity.intent(context, card.url.path, card.kind))
    true
}
```

Route by `card.url` after checking its host. `card.itemId` is Aola's id for the item, handy in your logs.

## Privacy

The library adds no tracking or analytics. What the visitor types goes to your business's chat, as on your website. If you pass a signed-in customer's token, their name, email address, phone number and user ID go there too. See the guide for Google Play Data safety.

## Security

- Only chat pages load inside the chat.
- Links to the outside open in the browser, Mail or Phone: only https, mailto and tel, only while the chat can be seen, at most once a second.
- Camera, microphone, location and file pickers are denied.

Report vulnerabilities privately, see [SECURITY.md](SECURITY.md).

## More

[docs/GUIDE.md](docs/GUIDE.md): embedding the chat in your own screen (XML, Compose), signed-in customers, options, the card message, Data safety, what the library can't guard against, a real-phone checklist.

## License

MIT, see [LICENSE](LICENSE).

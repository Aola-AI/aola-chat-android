package ai.aola.chat;

import static ai.aola.chat.TestSupport.CHAT;
import static ai.aola.chat.TestSupport.VALID_CARD;
import static ai.aola.chat.TestSupport.VALID_CARD_JS;
import static ai.aola.chat.TestSupport.onMain;
import static ai.aola.chat.TestSupport.showAsChatPageAndWait;
import static ai.aola.chat.TestSupport.sleep;
import static ai.aola.chat.TestSupport.sleepPastThrottle;
import static ai.aola.chat.TestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.net.Uri;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** A page that tries everything it can against the app. None of it may get through. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class HostilePageTest {
    private ActivityScenario<TestHostActivity> scenario;
    private TestHostActivity activity;
    private AolaChatView view;
    private StartedIntents started;
    private RecordingListener listener;

    @Before
    public void setUp() {
        scenario = ActivityScenario.launch(TestHostActivity.class);
        final AtomicReference<AolaChatView> ref = new AtomicReference<>();
        final AtomicReference<TestHostActivity> act = new AtomicReference<>();
        scenario.onActivity(a -> {
            AolaChatView v = new AolaChatView(a);
            a.root.addView(v, matchParent());
            ref.set(v);
            act.set(a);
        });
        view = ref.get();
        TestSupport.lastView = view;
        activity = act.get();
        waitUntil("window focus", 10_000, () -> view.hasWindowFocus());
        started = new StartedIntents();
        listener = new RecordingListener();
        AolaChat.setOnCardTapListener(listener);
    }

    @After
    public void tearDown() {
        AolaChat.setOnCardTapListener(null);
        TestSupport.destroy(view); // so no later sign-out reaches it
        if (started != null) {
            started.close();
        }
        scenario.close();
    }

    private static ViewGroup.LayoutParams matchParent() {
        return new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private static void assertAtMostOnePerSecond(List<Long> times) {
        for (int i = 1; i < times.size(); i++) {
            long gap = times.get(i) - times.get(i - 1);
            assertTrue("two actions " + gap + " ms apart: " + times, gap >= ActionGate.MIN_INTERVAL_MS - 5);
        }
    }

    /** Waits 2.5 s and checks that no card reached the app meanwhile. */
    private void assertNoActionFor2500ms(String state) {
        int before = listener.count();
        sleep(2_500);
        assertEquals("action while " + state, before, listener.count());
    }

    private void assertActionsResume(String state) {
        final int before = listener.count();
        waitUntil("actions resume after " + state, 5_000, () -> listener.count() > before);
    }

    @Test
    public void scriptFiringEvery100msGetsAtMostOnePerSecondAndNoneWhileHiddenOrCovered() {
        listener.answer = RecordingListener.Answer.HANDLED;
        showAsChatPageAndWait(view, "<a id='l' href='https://example.com/x'>x</a><script>"
                + "setInterval(function(){document.getElementById('l').click();"
                + "AolaAndroid.postMessage(" + VALID_CARD_JS + ");},100);</script>");

        sleep(3_500);
        int first = listener.count();
        assertTrue("got " + first, first >= 2 && first <= 5);
        assertAtMostOnePerSecond(listener.times());

        // A dialog covers the chat: the window loses focus.
        final AtomicReference<Dialog> dialog = new AtomicReference<>();
        onMain(() -> {
            Dialog d = new Dialog(activity);
            TextView t = new TextView(activity);
            t.setText("covering dialog");
            d.setContentView(t);
            d.show();
            dialog.set(d);
        });
        waitUntil("focus lost", 5_000, () -> !view.hasWindowFocus());
        assertNoActionFor2500ms("covered by a dialog");
        onMain(() -> dialog.get().dismiss());
        waitUntil("focus back", 5_000, () -> view.hasWindowFocus());
        assertActionsResume("dialog");

        // The view is hidden.
        onMain(() -> view.setVisibility(View.GONE));
        assertNoActionFor2500ms("hidden");
        onMain(() -> view.setVisibility(View.VISIBLE));
        assertActionsResume("hidden");

        // The WebView itself is hidden.
        onMain(() -> view.webView().setVisibility(View.INVISIBLE));
        assertNoActionFor2500ms("WebView invisible");
        onMain(() -> view.webView().setVisibility(View.VISIBLE));
        assertActionsResume("WebView invisible");

        // The view is detached from the window.
        onMain(() -> activity.root.removeView(view));
        assertNoActionFor2500ms("detached");
        onMain(() -> activity.root.addView(view, matchParent()));
        assertActionsResume("detached");

        assertAtMostOnePerSecond(listener.times());
        // Scripted link clicks have no user gesture, so they never open anything.
        assertTrue(started.all().toString(), started.all().isEmpty());
        assertTrue(onMain(() -> CHAT.equals(view.webView().getUrl())));
    }

    private void tapCenterOfWebView() {
        final int[] xy = onMain(() -> {
            int[] loc = new int[2];
            WebView w = view.webView();
            w.getLocationOnScreen(loc);
            return new int[] {loc[0] + w.getWidth() / 2, loc[1] + w.getHeight() / 2};
        });
        long down = SystemClock.uptimeMillis();
        MotionEvent d = MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, xy[0], xy[1], 0);
        d.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        TestSupport.instrumentation().sendPointerSync(d);
        MotionEvent u = MotionEvent.obtain(down, down + 50, MotionEvent.ACTION_UP, xy[0], xy[1], 0);
        u.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        TestSupport.instrumentation().sendPointerSync(u);
        d.recycle();
        u.recycle();
    }

    @Test
    public void userTapOnOutsideLinkOpensItAtMostOncePerSecond() {
        showAsChatPageAndWait(view, "<a href='https://example.com/out' style='position:fixed;"
                + "left:0;top:0;right:0;bottom:0;display:block;font-size:48px'>tap me</a>");
        sleep(300);
        tapCenterOfWebView();
        waitUntil("link opened", 5_000, () -> started.views().size() == 1);
        assertEquals("https://example.com/out", started.views().get(0));

        tapCenterOfWebView(); // within the same second
        sleep(400);
        assertEquals(1, started.views().size());

        sleepPastThrottle();
        tapCenterOfWebView();
        waitUntil("second open", 5_000, () -> started.views().size() == 2);
        assertTrue(onMain(() -> CHAT.equals(view.webView().getUrl())));
    }

    @Test
    public void nothingOpensWhileCovered() {
        showAsChatPageAndWait(view, "<p>chat</p>");
        final WebViewClient c = onMain(() -> view.webView().getWebViewClient());
        final AtomicReference<Dialog> dialog = new AtomicReference<>();
        onMain(() -> {
            Dialog d = new Dialog(activity);
            d.setContentView(new TextView(activity));
            d.show();
            dialog.set(d);
        });
        waitUntil("focus lost", 5_000, () -> !view.hasWindowFocus());
        onMain(() -> {
            assertTrue(c.shouldOverrideUrlLoading(view.webView(), Fakes.request("https://example.com/a", true, true)));
            view.deliver(VALID_CARD);
        });
        assertTrue(started.all().isEmpty());
        assertEquals(0, listener.count());

        onMain(() -> dialog.get().dismiss());
        waitUntil("focus back", 5_000, () -> view.hasWindowFocus());
        onMain(() -> c.shouldOverrideUrlLoading(view.webView(), Fakes.request("https://example.com/a", true, true)));
        assertEquals(1, started.views().size());
    }

    @Test
    public void framesAndFormPostsStayOnTheChatPage() {
        final Sandbox sandbox = onMain(() -> Sandbox.install(view));
        sandbox.serve("https://evil.example/frame",
                "<script>AolaAndroid.postMessage(" + VALID_CARD_JS + ");</script>");
        // Chat pages, this business's or another's, are refused in frames too: their script would
        // reach the bridge while the main frame is the chat page.
        sandbox.serve("https://chat.aola.ai/c/frame-ok", "<script>parent.document.title='chat-frame-ran';</script>");
        sandbox.serve("https://chat.aola.ai/c/test-shop", "<script>AolaAndroid.postMessage(" + VALID_CARD_JS + ");</script>");
        sandbox.serve("https://chat.aola.ai/c/frame-card", "<script>AolaAndroid.postMessage(" + VALID_CARD_JS + ");</script>");
        sandbox.serve("https://chat.aola.ai/c/frame-nav",
                "<script>setTimeout(function(){location.href='https://evil.example/frame2';},100);</script>");
        sandbox.serve("https://evil.example/frame2",
                "<script>AolaAndroid.postMessage(" + VALID_CARD_JS + ");</script>");
        sandbox.serve("https://evil.example/post", "<script>AolaAndroid.postMessage(" + VALID_CARD_JS + ");</script>");
        sandbox.serve("https://evil.example/object", "<script>AolaAndroid.postMessage(" + VALID_CARD_JS + ");</script>");
        sandbox.serve("https://evil.example/embed", "<script>AolaAndroid.postMessage(" + VALID_CARD_JS + ");</script>");

        showAsChatPageAndWait(view, "<iframe src='https://evil.example/frame'></iframe>"
                + "<iframe src='http://evil.example/frame'></iframe>"
                + "<iframe src='https://chat.aola.ai/c/frame-ok'></iframe>"
                + "<iframe src='https://chat.aola.ai/c/frame-nav'></iframe>"
                + "<iframe src='https://chat.aola.ai/c/frame-card?app=1'></iframe>"
                + "<iframe src='https://chat.aola.ai/c/test-shop?app=1'></iframe>"
                + "<iframe src='data:text/html;base64," + android.util.Base64.encodeToString(
                        ("<script>AolaAndroid.postMessage(" + VALID_CARD_JS + ");</script>").getBytes(
                                java.nio.charset.Charset.forName("UTF-8")), android.util.Base64.NO_WRAP) + "'></iframe>"
                + "<object data='https://evil.example/object' type='text/html'></object>"
                + "<embed src='https://evil.example/embed' type='text/html'>"
                + "<form id='f' method='post' action='https://evil.example/post'><input name='a' value='b'></form>"
                + "<script>setTimeout(function(){document.getElementById('f').submit();},300);"
                + "setTimeout(function(){document.title='page-ran';},1500);</script>");
        waitUntil("page ran", 5_000, () -> "page-ran".equals(view.webView().getTitle()));
        sleep(1_000);

        assertEquals(0, sandbox.served("https://evil.example/frame"));
        assertEquals(0, sandbox.served("http://evil.example/frame"));
        assertEquals(0, sandbox.served("https://evil.example/frame2"));
        assertEquals(0, sandbox.served("https://evil.example/post"));
        assertEquals(0, sandbox.served("https://evil.example/object"));
        assertEquals(0, sandbox.served("https://evil.example/embed"));
        assertEquals(0, sandbox.served("https://chat.aola.ai/c/frame-ok"));
        assertEquals(0, sandbox.served("https://chat.aola.ai/c/frame-nav"));
        assertEquals(0, sandbox.served("https://chat.aola.ai/c/frame-card"));
        assertEquals(0, sandbox.served("https://chat.aola.ai/c/test-shop"));
        assertEquals(0, listener.count());
        assertTrue(started.all().isEmpty());
        onMain(() -> {
            assertEquals(CHAT, view.webView().getUrl());
            assertFalse(view.isShowingRetry());
        });
    }

    @Test
    public void pageCannotNavigateAwayOrLaunchApps() {
        final Sandbox sandbox = onMain(() -> Sandbox.install(view));
        final WebView original = onMain(() -> view.webView());
        String[] targets = {
            "https://evil.example/a",
            "http://evil.example/b",
            "intent://scan/#Intent;scheme=zxing;end",
            "intent:#Intent;action=android.settings.SETTINGS;end",
            "file:///sdcard/Download/x.html",
            "content://com.example.provider/x",
            "chrome://crash",
            "market://details?id=com.example",
            "myapp://pay",
            "https://chat.aola.ai.evil.example/c/test-shop",
            "https://chat.aola.ai/admin"
        };
        StringBuilder js = new StringBuilder("var t=[");
        for (String t : targets) {
            js.append('\'').append(t).append("',");
        }
        js.append("];var i=0;var timer=setInterval(function(){if(i<t.length){"
                + "try{if(i%2){location.replace(t[i]);}else{location.href=t[i];}}catch(e){}i++;}"
                + "else{clearInterval(timer);document.title='survived';}},150);");
        showAsChatPageAndWait(view, "<script>" + js + "</script>");
        waitUntil("page survived", 10_000, () -> "survived".equals(view.webView().getTitle()));
        sleep(500);

        assertTrue(started.all().toString(), started.all().isEmpty());
        for (String t : targets) {
            assertEquals(t, 0, sandbox.served(t));
        }
        onMain(() -> {
            assertSame(original, view.webView());
            assertEquals(CHAT, view.webView().getUrl());
            assertFalse(view.isShowingRetry());
        });
    }

    @Test
    public void hostileMessagesAreIgnoredAndTheValidOneStillWorks() {
        String js = "var big=new Array(1024*1024+2).join('a');"
                + "var deep=new Array(100001).join('[');"
                + "var deepObj=new Array(5001).join('{\"a\":');"
                + "function card(u,id,k){return JSON.stringify({type:'aola:open',url:u,item_id:id,kind:k});}"
                + "var bad=[big,deep,deepObj,'{\"type\":\"aola:open\"',"
                + "'{\"type\":\"aola:open\",\"url\":\"https://example.com/e/1\",\"item_id\":\"a1b2c3d4\",\"kind\":\"event\",\"x\":1}',"
                + "card('javascript:alert(1)','a1','event'),card('http://example.com/','a1','event'),"
                + "card('intent://x#Intent;end','a1','event'),card('https://example.com/','A1!','event'),"
                + "card('https://example.com/','a1','shoe'),card('https://u:p@example.com/','a1','event'),"
                + "card('file:///sdcard/x','a1','event'),'[]','null','\"str\"',"
                + "JSON.stringify({type:'aola:open',url:'https://example.com/',item_id:1,kind:'event'})];"
                + "bad.forEach(function(m){AolaAndroid.postMessage(m);});"
                + "[123,null,undefined,{},[1,2],true].forEach(function(m){try{AolaAndroid.postMessage(m);}catch(e){}});"
                + "try{AolaAndroid.postMessage();}catch(e){}try{AolaAndroid.postMessage('a','b');}catch(e){}"
                + "setTimeout(function(){AolaAndroid.postMessage(" + VALID_CARD_JS + ");"
                + "document.title='sent';},300);";
        showAsChatPageAndWait(view, "<script>" + js + "</script>");
        waitUntil("valid card", 10_000, () -> listener.count() >= 1);
        sleep(500);
        assertEquals(1, listener.count());
        assertEquals("a1b2c3d4", listener.cards().get(0).getItemId());
        assertTrue(started.all().isEmpty());
    }

    @Test
    public void floodOfMessagesKeepsTheAppResponsive() {
        // Nearly 4 KB each, so every one must be parsed in full before it is refused (bad kind).
        showAsChatPageAndWait(view, "<script>var heavy=JSON.stringify({type:'aola:open',"
                + "url:'https://example.com/'+new Array(3950).join('a'),item_id:'a1',kind:'evnt'});"
                + "setTimeout(function(){var s=Date.now();"
                + "while(Date.now()-s<4000){for(var i=0;i<500;i++){AolaAndroid.postMessage(heavy);}"
                + "AolaAndroid.postMessage(" + VALID_CARD_JS + ");}document.title='flood-done';},200);</script>");
        sleep(400);
        // The app's own main thread is busy for a moment while the page keeps flooding: what
        // piled up meanwhile must not keep the app frozen afterwards.
        onMain(() -> SystemClock.sleep(3_000));
        long worst = 0;
        for (int i = 0; i < 12; i++) {
            long t0 = SystemClock.elapsedRealtime();
            onMain(() -> { });
            worst = Math.max(worst, SystemClock.elapsedRealtime() - t0);
            sleep(150);
        }
        waitUntil("flood done", 20_000, () -> "flood-done".equals(view.webView().getTitle()));
        assertTrue("main thread blocked for " + worst + " ms", worst < 500);
        // Five seconds of flooding still gives at most one card per second.
        assertTrue("cards: " + listener.count(), listener.count() <= 6);
        assertAtMostOnePerSecond(listener.times());
    }

    @Test
    public void permissionsAndWindowsDenied() {
        final WebChromeClient cc = onMain(() -> view.webView().getWebChromeClient());
        final WebView w = onMain(() -> view.webView());
        final Fakes.Permission permission = new Fakes.Permission();
        final AtomicReference<Object[]> geo = new AtomicReference<>();
        final AtomicBoolean fileCallbackUsed = new AtomicBoolean();
        onMain(() -> {
            cc.onPermissionRequest(permission);
            cc.onGeolocationPermissionsShowPrompt("https://chat.aola.ai/",
                    (origin, allow, retain) -> geo.set(new Object[] {origin, allow, retain}));
            assertFalse(cc.onCreateWindow(w, false, true, null));
            assertFalse(cc.onCreateWindow(w, true, false, null));
            ValueCallback<Uri[]> files = value -> fileCallbackUsed.set(true);
            assertFalse(cc.onShowFileChooser(w, files, null));
        });
        assertTrue(permission.denied);
        assertFalse(permission.granted);
        assertEquals("https://chat.aola.ai/", geo.get()[0]);
        assertEquals(Boolean.FALSE, geo.get()[1]);
        assertEquals(Boolean.FALSE, geo.get()[2]);
        assertFalse(fileCallbackUsed.get());

        // The same from a real page: camera, location and pop-ups all refused.
        showAsChatPageAndWait(view, "<script>var r=[];function done(x){r.push(x);"
                + "if(r.length==3){r.sort();document.title=r.join('|');}}"
                + "navigator.mediaDevices.getUserMedia({video:true,audio:true}).then("
                + "function(){done('cam:granted');},function(e){done('cam:refused');});"
                + "navigator.geolocation.getCurrentPosition(function(){done('geo:granted');},"
                + "function(e){done('geo:refused');});"
                + "var p=window.open('https://example.com/popup');done('open:'+(p?'window':'none'));</script>");
        waitUntil("page results", 10_000, () -> view.webView().getTitle() != null
                && view.webView().getTitle().startsWith("cam:"));
        assertEquals("cam:refused|geo:refused|open:none", onMain(() -> view.webView().getTitle()));
        assertTrue(started.all().isEmpty());
        assertTrue(onMain(() -> CHAT.equals(view.webView().getUrl())));
    }

    @Test
    public void javaScriptDialogsNeverCoverTheApp() {
        showAsChatPageAndWait(view, "<script>setTimeout(function(){var a=alert('Your session expired');"
                + "var c=confirm('Allow?');var p=prompt('Password?','');"
                + "document.title='a:'+a+'|c:'+c+'|p:'+p;},100);</script>");
        waitUntil("dialogs returned", 5_000, () -> view.webView().getTitle() != null
                && view.webView().getTitle().startsWith("a:"));
        assertEquals("a:undefined|c:false|p:null", onMain(() -> view.webView().getTitle()));
        assertTrue("no dialog took the focus", onMain(() -> view.hasWindowFocus()));
    }
}

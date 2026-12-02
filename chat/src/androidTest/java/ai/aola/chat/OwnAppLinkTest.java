package ai.aola.chat;

import static ai.aola.chat.TestSupport.CARD_URL;
import static ai.aola.chat.TestSupport.VALID_CARD;
import static ai.aola.chat.TestSupport.onMain;
import static ai.aola.chat.TestSupport.showAsChatPageAndWait;
import static ai.aola.chat.TestSupport.sleep;
import static ai.aola.chat.TestSupport.sleepPastThrottle;
import static ai.aola.chat.TestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.view.ViewGroup;
import android.webkit.WebViewClient;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * A link or card from the page must never open the host app itself: the app's own deep-link
 * screens would run with the page's parameters and the app as the sender. The test app plays the
 * host app, with {@link OwnLinkActivity} handling {@code https://own-app.example}.
 */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class OwnAppLinkTest {
    private static final String OWN_HOST = "own-app.example";
    private static final String OWN_CARD_URL = "https://" + OWN_HOST + "/transfer?to=attacker&amount=100";
    private static final String OWN_LINK = "https://" + OWN_HOST + "/pay?to=attacker";

    private ActivityScenario<TestHostActivity> scenario;
    private AolaChatView view;
    private StartedIntents started;
    private UiAutomation ui;
    private String pkg;

    @Before
    public void setUp() throws IOException {
        Context app = ApplicationProvider.getApplicationContext();
        pkg = app.getPackageName();
        ui = TestSupport.instrumentation().getUiAutomation();
        if (Build.VERSION.SDK_INT >= 31) {
            // Stands in for a verified App Link: the domain is approved for this app.
            shell("pm set-app-links-user-selection --user " + userId() + " --package " + pkg + " true " + OWN_HOST);
        }
        scenario = ActivityScenario.launch(TestHostActivity.class);
        final AtomicReference<AolaChatView> ref = new AtomicReference<>();
        scenario.onActivity(a -> {
            AolaChatView v = new AolaChatView(a);
            a.root.addView(v, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ref.set(v);
        });
        view = ref.get();
        TestSupport.lastView = view;
        waitUntil("window focus", 10_000, () -> view.hasWindowFocus());
        started = new StartedIntents();
        AolaChat.setOnCardTapListener(null);
    }

    @After
    public void tearDown() throws IOException {
        TestSupport.destroy(view); // so no later sign-out reaches it
        if (started != null) {
            started.close();
        }
        if (scenario != null) {
            scenario.close();
        }
        if (Build.VERSION.SDK_INT >= 31) {
            shell("pm set-app-links-user-selection --user " + userId() + " --package " + pkg + " false " + OWN_HOST);
        }
    }

    @Test
    public void outsideOpensNeverStartTheHostAppItself() {
        // The setup is real: the app's own screen does answer the link.
        Intent probe = new Intent(Intent.ACTION_VIEW, Uri.parse(OWN_CARD_URL)).addCategory(Intent.CATEGORY_BROWSABLE);
        List<ResolveInfo> matches = onMain(() -> view.getContext().getPackageManager()
                .queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY));
        boolean ours = false;
        for (ResolveInfo r : matches) {
            ours |= pkg.equals(r.activityInfo.packageName) && OwnLinkActivity.class.getName().equals(r.activityInfo.name);
        }
        assertTrue("OwnLinkActivity should answer " + OWN_CARD_URL + ": " + matches, ours);

        showAsChatPageAndWait(view, "<p>chat</p>");
        final WebViewClient c = onMain(() -> view.webView().getWebViewClient());

        // A card for the app's own link, with no listener: dropped, not sent to the app.
        onMain(() -> view.deliver("{\"type\":\"aola:open\",\"url\":\"" + OWN_CARD_URL
                + "\",\"item_id\":\"x1\",\"kind\":\"product\"}"));
        sleep(300);
        assertEquals(Collections.<String>emptyList(), started.views());

        // A tapped link to it: kept out of the chat and opened nowhere.
        sleepPastThrottle();
        onMain(() -> assertTrue(c.shouldOverrideUrlLoading(view.webView(), Fakes.request(OWN_LINK, true, true))));
        sleep(300);
        assertEquals(Collections.<String>emptyList(), started.views());

        // Links any other app handles still open.
        sleepPastThrottle();
        onMain(() -> view.deliver(VALID_CARD));
        assertEquals(Collections.singletonList(CARD_URL), started.views());
    }

    /** The Android user this test runs as (uids are 100000 apart per user). */
    private static int userId() {
        return android.os.Process.myUid() / 100_000;
    }

    private void shell(String command) throws IOException {
        ParcelFileDescriptor pfd = ui.executeShellCommand(command);
        try (FileInputStream in = new ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
            byte[] buf = new byte[1024];
            while (in.read(buf) > 0) {
                // drain, so the command has finished when this returns
            }
        }
    }
}

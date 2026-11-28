package ai.aola.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import android.app.Activity;
import android.util.Log;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * The JVM tests parse cards with the reference org.json; on a phone the card parser runs on
 * Android's own copy, which reads more than strict JSON: it keeps the last of two equal keys, skips
 * comments, and takes single quotes and unquoted keys. Each such message must be refused, or give
 * exactly the card its strict form gives: nothing the leniency lets in may get past the card rules.
 */
@RunWith(AndroidJUnit4.class)
public class AndroidJsonCardTest {
    private static final String TAG = "AndroidJsonCardTest";
    private static final String URL = "https://example.com/e/1";

    private static String strict(String url) {
        return "{\"type\":\"aola:open\",\"url\":\"" + url + "\",\"item_id\":\"a1b2c3d4\",\"kind\":\"event\"}";
    }

    /** Refused, or the same card as the strict message. */
    private static void assertRefusedOrSameCard(String json) {
        CardMessage m = CardMessage.parse(json);
        Log.i(TAG, (m == null ? "refused: " : "accepted: ") + json);
        if (m != null) {
            assertEquals(json, URL, m.url);
            assertEquals(json, "a1b2c3d4", m.itemId);
            assertEquals(json, "event", m.kind);
        }
    }

    private static void assertRefused(String json) {
        CardMessage m = CardMessage.parse(json);
        Log.i(TAG, (m == null ? "refused: " : "accepted: ") + json);
        assertNull(json, m);
    }

    @Test
    public void runsOnAndroidsOwnParser() {
        // The test APK bundles no org.json: the parser is the system's.
        assertSame(Activity.class.getClassLoader(), JSONObject.class.getClassLoader());
    }

    @Test
    public void validCardIsAccepted() {
        CardMessage m = CardMessage.parse(strict(URL));
        assertNotNull(m);
        assertEquals(URL, m.url);
        assertEquals("a1b2c3d4", m.itemId);
        assertEquals("event", m.kind);
        assertNotNull(CardMessage.parse(strict("https:\\/\\/example.com\\/e\\/1")));
    }

    @Test
    public void duplicateKeysNeverLetABadValueThrough() {
        String tail = ",\"item_id\":\"a1b2c3d4\",\"kind\":\"event\"}";
        // A bad value given last, after a good one.
        assertRefused("{\"type\":\"aola:open\",\"url\":\"" + URL + "\",\"url\":\"javascript:alert(1)\"" + tail);
        assertRefused("{\"type\":\"aola:open\",\"url\":\"" + URL + "\",\"url\":\"intent://x#Intent;end\"" + tail);
        assertRefused("{\"type\":\"aola:open\",\"type\":\"other\",\"url\":\"" + URL + "\"" + tail);
        assertRefused("{\"type\":\"aola:open\",\"url\":\"" + URL + "\",\"item_id\":\"a1b2c3d4\",\"item_id\":\"A B\","
                + "\"kind\":\"event\"}");
        assertRefused("{\"type\":\"aola:open\",\"url\":\"" + URL + "\",\"item_id\":\"a1b2c3d4\",\"kind\":\"event\","
                + "\"kind\":\"listing\"}");
        assertRefused("{\"type\":\"aola:open\",\"url\":\"" + URL + "\",\"url\":5" + tail);
        // A bad value given first, before a good one: refused, or the good card.
        assertRefusedOrSameCard("{\"type\":\"aola:open\",\"url\":\"javascript:alert(1)\",\"url\":\"" + URL + "\"" + tail);
        assertRefusedOrSameCard("{\"type\":\"other\",\"type\":\"aola:open\",\"url\":\"" + URL + "\"" + tail);
        // A duplicate can't stand in for a missing key or hide an extra one.
        assertRefused("{\"type\":\"aola:open\",\"url\":\"" + URL + "\",\"url\":\"" + URL + "\",\"kind\":\"event\"}");
        assertRefused("{\"type\":\"aola:open\",\"url\":\"" + URL + "\",\"item_id\":\"a1b2c3d4\",\"kind\":\"event\","
                + "\"extra\":\"x\",\"extra\":\"y\"}");
    }

    @Test
    public void commentsAndLenientSyntaxGiveNothingNew() {
        String q = URL;
        for (String json : new String[] {
            "{/* c */\"type\":\"aola:open\",\"url\":\"" + q + "\",\"item_id\":\"a1b2c3d4\",\"kind\":\"event\"}",
            "{\"type\":\"aola:open\", // c\n\"url\":\"" + q + "\",\"item_id\":\"a1b2c3d4\",\"kind\":\"event\"}",
            "{\"type\":\"aola:open\", # c\n\"url\":\"" + q + "\",\"item_id\":\"a1b2c3d4\",\"kind\":\"event\"}",
            "{'type':'aola:open','url':'" + q + "','item_id':'a1b2c3d4','kind':'event'}",
            "{type:\"aola:open\",url:\"" + q + "\",item_id:\"a1b2c3d4\",kind:\"event\"}",
            "{\"type\":\"aola:open\",\"url\":\"" + q + "\",\"item_id\":a1b2c3d4,\"kind\":event}",
            "{\"type\"=\"aola:open\";\"url\"=>\"" + q + "\";\"item_id\"=\"a1b2c3d4\";\"kind\"=\"event\"}",
            strict(q) + " /* after */",
        }) {
            assertRefusedOrSameCard(json);
        }
        // Comments and leniency can't sneak in what the rules refuse.
        for (String json : new String[] {
            "{\"type\":\"aola:open\",\"url\":\"" + q + "\",\"item_id\":\"a1b2c3d4\",\"kind\":\"event\"/*,\"x\":\"y\"*/,\"x\":\"y\"}",
            "{type:aola:open,url:\"" + q + "\",item_id:\"a1b2c3d4\",kind:\"event\"}",
            "{\"type\":\"aola:open\",\"url\":javascript:alert(1),\"item_id\":\"a1b2c3d4\",\"kind\":\"event\"}",
            "{'type':'aola:open','url':'https://x.ge/a\u200bb','item_id':'a1b2c3d4','kind':'event'}", // a raw zero-width space
            "{\"type\":\"aola:open\",\"url\":\"" + q + "\",\"item_id\":0x1f,\"kind\":\"event\"}",
            "{\"type\":\"aola:open\",\"url\":\"" + q + "\",\"item_id\":\"a1b2c3d4\",\"kind\":\"event\"} trailing",
            "{\"type\":\"aola:open\",\"url\":\"" + q + "\",\"item_id\":\"a1b2c3d4\",\"kind\":\"event\"}{}",
            "{\"type\":\"aola:open\",\"url\":\"" + q + "\",\"item_id\":\"a1b2c3d4\",\"kind\":\"event\",}",
            "{\"type\":\"aola:open\",\"url\":\"" + q + "\",\"item_id\":\"a1b2c3d4\",\"kind\":\"event\"",
        }) {
            assertRefused(json);
        }
    }
}

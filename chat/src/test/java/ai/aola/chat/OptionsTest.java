package ai.aola.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

public class OptionsTest {
    @Test
    public void settersChainOnOneObjectAndTheLastCallWins() {
        AolaChat.Options o = new AolaChat.Options();
        assertSame(o, o.ref("promo"));
        assertSame(o, o.userToken("aaaa.bbbb.cccc"));
        o.userToken("dddd.eeee.ffff");
        assertEquals("promo", o.ref);
        assertEquals("dddd.eeee.ffff", o.userToken);
    }

    @Test
    public void newOptionsAreEmpty() {
        assertNull(new AolaChat.Options().ref);
        assertNull(new AolaChat.Options().userToken);
    }

    @Test
    public void toStringNeverShowsTheToken() {
        assertFalse(new AolaChat.Options().userToken("aaaa.bbbb.cccc").toString().contains("aaaa"));
    }
}

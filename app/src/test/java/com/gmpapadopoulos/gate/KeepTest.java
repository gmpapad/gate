package com.gmpapadopoulos.gate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** What Gate can decide about Keep without a phone. */
public class KeepTest {

    private static Notes.Entry note(long t, int length) {
        Notes.Entry e = new Notes.Entry();
        e.t = t;
        e.source = "Capture";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) sb.append('x');
        e.text = sb.toString();
        return e;
    }

    @Test
    public void aLongBacklogGoesInSeveralNotesOldestFirst() {
        List<Notes.Entry> all = new ArrayList<>();
        all.add(note(3, 9_000));
        all.add(note(1, 9_000));
        all.add(note(2, 2_000));
        List<Notes.Entry> first = KeepLink.batch(all, 15_000);
        assertEquals(2, first.size());
        assertEquals(1, first.get(0).t);
        assertEquals(2, Notes.newest(first)); // the third stays "to send"
        assertEquals(1, KeepLink.batch(all.subList(0, 1), 100).size()); // one that is too long goes alone
        assertTrue(KeepLink.batch(new ArrayList<>(), 100).isEmpty());
    }

    @Test
    public void anUnreadChatShownAgainIsNotANewMessage() {
        assertTrue(NotifWatcher.isNewer(1_000, null));
        assertTrue(NotifWatcher.isNewer(2_000, 1_000L));
        assertFalse(NotifWatcher.isNewer(1_000, 1_000L)); // the same one again
        assertFalse(NotifWatcher.isNewer(500, 1_000L)); // the newest was deleted
    }
}

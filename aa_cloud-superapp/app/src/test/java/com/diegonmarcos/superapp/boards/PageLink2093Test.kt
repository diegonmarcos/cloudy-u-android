package com.diegonmarcos.superapp.boards

import android.app.Application
import android.content.Intent
import com.diegonmarcos.superapp.devtools.PageLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2093 The row-tap grammar every communication app reads (`shortcut_action` = `page:<kind>/<seg>/<seg>`), pure.
 *   P1 build then parse returns the same segments, also for a name with a slash, a space, a plus and an accent (planted: an encoder that leaves the slash, red)
 *   P2 anything that is not a `page:` link, or has no kind, parses to null (planted: a parser that accepts `folder/x`, red)
 *   P3 a link with no segment is the kind alone (the app's list), `seg(i)` past the end is empty, never a crash
 *   P4 consume removes the extra, so a second read finds nothing (planted: a consume that leaves it, red)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PageLink2093Test {
    @Test fun p1_roundTripKeepsHardNames() {
        val names = listOf("a/b", "Team Chat", "c++ dev", "Réunion")
        val link = PageLink.build("channel", *names.toTypedArray())
        assertTrue(link, !link.removePrefix("page:channel/").contains(" ") && link.removePrefix("page:channel/").split('/').size == names.size)
        val p = PageLink.parse(link)!!
        assertEquals("channel", p.kind)
        assertEquals(names, p.segments)
    }

    @Test fun p2_notALinkIsNull() {
        assertNull(PageLink.parse(null))
        assertNull(PageLink.parse(""))
        assertNull(PageLink.parse("folder/x/y"))
        assertNull(PageLink.parse("page:"))
        assertNull(PageLink.parse("page:/"))
    }

    @Test fun p3_kindAloneAndPastTheEnd() {
        val p = PageLink.parse("page:calls")!!
        assertEquals("calls", p.kind)
        assertTrue(p.segments.isEmpty())
        assertEquals("", p.seg(3))
        assertEquals("page:calls", PageLink.build("calls"))
        assertEquals("calls", PageLink.target("calls"))
        assertEquals("call/%2B34%20600", PageLink.target("call", "+34 600"))
    }

    @Test fun p4_consumeIsOneShot() {
        val i = Intent().putExtra(PageLink.EXTRA, PageLink.build("call", "+34 600"))
        assertEquals("+34 600", PageLink.consume(i)!!.seg(0))
        assertNull(PageLink.consume(i))
        assertNull(PageLink.consume(null))
    }
}

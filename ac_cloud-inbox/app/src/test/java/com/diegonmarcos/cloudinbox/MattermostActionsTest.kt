package com.diegonmarcos.cloudinbox

import com.diegonmarcos.fleet.platform.FixtureAppPlatform
import com.diegonmarcos.fleet.platform.FleetReply
import com.diegonmarcos.fleet.platform.PickedFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** #2498 files, reactions, edit and delete send the requests Mattermost's API v4 expects. */
class MattermostActionsTest {
    private val base = "https://m/api/v4"
    private val ok = FleetReply(200, "{}")
    private val platform = FixtureAppPlatform(
        mapOf(
            "$base/posts" to ok, "$base/reactions" to ok, "$base/users/me/posts/p1/reactions/heart" to ok,
            "$base/posts/p1/patch" to ok, "$base/posts/p1" to ok,
        ),
    )
    private val transfers = mutableListOf<Pair<String, String>>()
    private val mattermost = Mattermost(platform.http, MattermostSession("https://m", "u1", "tok")) { url, _, body, type ->
        transfers += url to type
        if (body == null) byteArrayOf(1, 2) else """{"file_infos":[{"id":"f9"}]}""".encodeToByteArray()
    }

    private fun sent() = platform.requests.map { "${it.method} ${it.url.removePrefix(base)}" }

    @Test fun `upload then post, and download`() = runBlocking {
        mattermost.sendFile("c1", PickedFile("a b.txt", "text/plain", byteArrayOf(3)), "see")
        assertEquals("$base/files?channel_id=c1&filename=a%20b.txt" to "text/plain", transfers.single())
        assertEquals(listOf("f9"), parseJson(platform.requests.single().body.orEmpty())["file_ids"].arr.map { it.str })
        assertArrayEquals(byteArrayOf(1, 2), mattermost.download(Attachment("f9", "a.txt", "text/plain")).bytes)
    }

    @Test fun `reactions, edit and delete`() = runBlocking {
        mattermost.react("p1", "heart", true)
        mattermost.react("p1", "heart", false)
        mattermost.edit("p1", "new")
        mattermost.delete("p1")
        assertEquals(
            listOf("POST /reactions", "DELETE /users/me/posts/p1/reactions/heart", "PUT /posts/p1/patch", "DELETE /posts/p1"),
            sent(),
        )
    }
}

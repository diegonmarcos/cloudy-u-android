package com.diegonmarcos.superapp.chat.e2e

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * #2103 P9 end-to-end encryption of person-to-person chats: crypto round trips, key rotation, the opt-in gate and the scope rule, files,
 * the safety number and the device-link re-share. PLANTED DEFECTS each test guards: a tampered ciphertext, nonce or wrapped key shown as
 * text; a bot chat or a C3 Bot chat encrypted; a chat encrypted without the explicit choice; a key rotation that loses the history or keeps
 * sealing to the old key; a truncated or reordered file accepted; a re-share another device can open.
 */
class E2eTest {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun hexOf(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    @Test fun x25519MatchesTheRfc7748Vectors() {
        assertEquals("c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552",
            hexOf(X25519.scalarMult(hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4"), hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c"))))
        val a = hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a"); val b = hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")
        assertEquals("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a", hexOf(X25519.publicOf(a)))
        assertEquals("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f", hexOf(X25519.publicOf(b)))
        assertEquals("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742", hexOf(X25519.agree(a, X25519.publicOf(b))))
        assertEquals(hexOf(X25519.agree(a, X25519.publicOf(b))), hexOf(X25519.agree(b, X25519.publicOf(a))))
        try { X25519.agree(a, ByteArray(32)); fail("a small-order key was accepted") } catch (e: DecryptFailure) { }
    }

    private class Dev(val user: String, val name: String = user) {
        val keys = DeviceKeys(DeviceKeyStore.Memory(), { "dev-" + user + "-" + E2eCrypto.b64url(E2eCrypto.random(6)) }, { 1_000L })
        val key get() = keys.ring().publicKey
    }

    private class Dir(var type: String = "D", var members: List<Member> = emptyList()) : E2eDirectory {
        override fun channelType(channelId: String) = type
        override fun members(channelId: String) = members
    }

    private fun members(vararg devs: Dev, bots: Set<String> = emptySet()): List<Member> =
        devs.groupBy { it.user }.map { (u, ds) -> Member(u, ds.first().name, u in bots, ds.map { it.key }) }

    private fun messenger(d: Dev, dir: Dir, on: Boolean = true, feed: Boolean = false) =
        E2eMessenger(d.keys, dir, E2eOptIn.Memory().also { if (on) it.set("ch", true) }, { feed }, { 1_000L })

    private fun roundTrip(devs: List<Dev>) {
        val dir = Dir(if (devs.map { it.user }.distinct().size > 2) "G" else "D", members(*devs.toTypedArray()))
        val sender = messenger(devs[0], dir)
        val out = sender.outgoing("ch", "hello ${devs.size}")
        assertEquals("a plain client and the server see only the placeholder", Envelope.PLACEHOLDER, out.message)
        assertFalse(out.envelope.toString().contains("hello"))
        for (d in devs) {
            val got = messenger(d, dir).incoming("ch", "p1", 5, out.message, out.envelope)
            assertEquals("device ${d.key.id}", "hello ${devs.size}", got.text); assertTrue(got.encrypted); assertFalse(got.failed)
        }
    }

    @Test fun roundTripForOneTwoAndFiveDevices() {
        roundTrip(listOf(Dev("me"), Dev("you")))   // one device each
        roundTrip(listOf(Dev("me"), Dev("me"), Dev("you")))   // my second device reads my message
        roundTrip(listOf(Dev("me"), Dev("me"), Dev("you"), Dev("you"), Dev("ann")))   // five devices, three people
    }

    @Test fun anyTamperFailsClosedAndIsNeverShownAsText() {
        val me = Dev("me"); val you = Dev("you"); val dir = Dir("D", members(me, you))
        val out = messenger(me, dir).outgoing("ch", "secret")
        val env = out.envelope!!.getJSONObject(Envelope.PROP)
        fun flip(s: String): String { val b = E2eCrypto.unb64(s); b[b.size / 2] = (b[b.size / 2].toInt() xor 1).toByte(); return E2eCrypto.b64(b) }
        val tampered = listOf(
            JSONObject(env.toString()).put("ct", flip(env.getString("ct"))),
            JSONObject(env.toString()).put("n", flip(env.getString("n"))),
            JSONObject(env.toString()).also { e -> val k = e.getJSONObject("keys"); k.put(you.key.id, flip(k.getString(you.key.id))) },
            JSONObject(env.toString()).put("alg", "none"),
        )
        for (t in tampered) {
            val got = messenger(you, dir).incoming("ch", "p1", 5, out.message, JSONObject().put(Envelope.PROP, t))
            assertTrue(got.failed); assertEquals(E2eMessenger.CANNOT, got.text)
            assertFalse(got.text.contains("secret")); assertNotEquals(Envelope.PLACEHOLDER, got.text)
        }
        // a ciphertext replayed into another chat does not open (bound to the channel)
        assertTrue(messenger(you, dir).incoming("other", "p1", 5, out.message, out.envelope).failed)
        // a device the message was not sealed to cannot read it
        assertTrue(messenger(Dev("eve"), dir).incoming("ch", "p1", 5, out.message, out.envelope).failed)
    }

    @Test fun theScopeAndTheOptInGate() {
        val me = Dev("me"); val you = Dev("you"); val bot = Dev("c3-bot")
        val dir = Dir("D", members(me, you))
        assertEquals("off by default", Envelope.PLACEHOLDER != messenger(me, dir, on = false).outgoing("ch", "x").message, true)
        assertFalse(messenger(me, dir, on = false).decision("ch").encrypted); assertTrue(messenger(me, dir, on = false).decision("ch").available)
        assertTrue(messenger(me, dir).decision("ch").encrypted)
        // a bot member keeps the chat readable (it cannot be switched on; see aChatSwitchedOnNeverDowngradesToPlainText for a bot joining later)
        val withBot = Dir("G", members(me, you, bot, bots = setOf("c3-bot")))
        assertEquals("x", messenger(me, withBot, on = false).outgoing("ch", "x").message)
        assertTrue(messenger(me, withBot).decision("ch").reason.contains("bot")); assertFalse(messenger(me, withBot).decision("ch").available)
        // a person without a device key keeps it readable
        val noKey = Dir("D", members(me) + Member("you", "you", false, emptyList()))
        assertEquals("x", messenger(me, noKey, on = false).outgoing("ch", "x").message); assertFalse(messenger(me, noKey).decision("ch").available)
        // public and private channels never; the C3 Bot feed never, even switched on, and its posts are never opened
        assertFalse(messenger(me, Dir("O", members(me, you))).decision("ch").available)
        assertFalse(messenger(me, Dir("P", members(me, you))).decision("ch").available)
        assertEquals(ChannelPolicy.FEED, messenger(me, dir, feed = true).decision("ch").reason)
        assertEquals("x", messenger(me, dir, feed = true).outgoing("ch", "x").message)
        // switching on where it is not available is refused
        val m = E2eMessenger(me.keys, withBot, E2eOptIn.Memory())
        assertFalse(m.set("ch", true).encrypted)
    }

    @Test fun aChatSwitchedOnNeverDowngradesToPlainText() {
        val me = Dev("me"); val you = Dev("you"); val bot = Dev("c3-bot")
        // a bot joined after the switch: the send is refused, never sent in plain
        val dir = Dir("G", members(me, you, bot, bots = setOf("c3-bot")))
        try { messenger(me, dir).outgoing("ch", "secret"); fail("downgraded to plain text") } catch (e: E2eMessenger.Refused) { assertTrue(e.message!!.contains("bot")) }
        // the members cannot be read: refused too
        val broken = object : E2eDirectory {
            override fun channelType(channelId: String) = "D"
            override fun members(channelId: String): List<Member> = throw java.io.IOException("offline")
        }
        try { E2eMessenger(me.keys, broken, E2eOptIn.Memory().also { it.set("ch", true) }).outgoing("ch", "secret"); fail("sent while blind") } catch (e: E2eMessenger.Refused) { }
        // switched off: the same broken directory sends plain (nothing was promised)
        assertEquals("hello", E2eMessenger(me.keys, broken, E2eOptIn.Memory()).outgoing("ch", "hello").message)
    }

    @Test fun theSafetyNumberIsStableUnderKeyOrderAndChangesWithAKey() {
        val me = Dev("me"); val me2 = Dev("me"); val you = Dev("you")
        val a = SafetyNumber.of(listOf(Member("me", "me", false, listOf(me.key, me2.key)), Member("you", "you", false, listOf(you.key))))
        val b = SafetyNumber.of(listOf(Member("you", "you", false, listOf(you.key)), Member("me", "me", false, listOf(me2.key, me.key))))
        assertEquals(a, b)
        assertTrue(Regex("^(\\d{5} ){11}\\d{5}$").matches(a))
        you.keys.rotate()
        assertNotEquals(a, SafetyNumber.of(listOf(Member("me", "me", false, listOf(me.key, me2.key)), Member("you", "you", false, listOf(you.key)))))
    }

    @Test fun keyRotationKeepsTheHistoryAndSealsNewMessagesToTheNewKeyOnly() {
        val me = Dev("me"); val you = Dev("you")
        val dir = Dir("D", members(me, you))
        val old = messenger(me, dir).outgoing("ch", "before rotation")
        val oldKey = you.key
        you.keys.rotate()
        assertNotEquals(oldKey.pub, you.key.pub)
        assertEquals("history sealed to the retired key still opens", "before rotation", messenger(you, dir).incoming("ch", "p1", 1, old.message, old.envelope).text)
        assertEquals("only the new key is published", listOf(you.key.pub), you.keys.publishable(emptyList()).map { it.pub })
        dir.members = members(me, you)
        val fresh = messenger(me, dir).outgoing("ch", "after rotation").envelope!!.getJSONObject(Envelope.PROP)
        val wrapped = E2eCrypto.unb64(fresh.getJSONObject("keys").getString(you.key.id))
        try { E2eCrypto.openSealed(you.keys.ring().retired.first(), wrapped); fail("sealed to the old key") } catch (e: DecryptFailure) { }
        assertEquals("after rotation", messenger(you, dir).incoming("ch", "p2", 2, Envelope.PLACEHOLDER, JSONObject().put(Envelope.PROP, fresh)).text)
        // the keyring survives its store: rotation and retired keys persist
        val store = DeviceKeyStore.Memory(); val k = DeviceKeys(store, { "dev-persist-01" }); k.rotate()
        assertEquals(1, Keyring.parse(store.value!!.toJson().toString())!!.retired.size)
    }

    @Test fun filesAreEncryptedInChunksAndATruncatedReorderedOrAlteredFileFailsClosed() {
        val key = FileCrypt.newKey()
        val data = ByteArray(200_000) { (it % 251).toByte() }
        val sealed = FileCrypt.encrypt(data, key, 64 * 1024)
        assertArrayEquals(data, FileCrypt.decrypt(sealed, key))
        assertArrayEquals(ByteArray(0), FileCrypt.decrypt(FileCrypt.encrypt(ByteArray(0), key), key))
        val step = 64 * 1024 + 16; val header = 17
        val truncated = sealed.copyOfRange(0, header + 3 * step)   // cut at a chunk border: chunk 2 is not marked last
        val reordered = sealed.copyOf().also { s -> val a = s.copyOfRange(header, header + step); System.arraycopy(s, header + step, s, header, step); System.arraycopy(a, 0, s, header + step, step) }
        val flipped = sealed.copyOf().also { it[header + 10] = (it[header + 10].toInt() xor 1).toByte() }
        for ((what, bad) in listOf("truncated" to truncated, "reordered" to reordered, "altered" to flipped, "appended" to sealed + ByteArray(40))) {
            try { FileCrypt.decrypt(bad, key); fail("$what file accepted") } catch (e: DecryptFailure) { }
        }
        try { FileCrypt.decrypt(sealed, FileCrypt.newKey()); fail("another key opened it") } catch (e: DecryptFailure) { }
        // through the messenger: the file key rides inside the encrypted body, never beside the upload
        val me = Dev("me"); val you = Dev("you"); val dir = Dir("D", members(me, you))
        val (ct, sf) = messenger(me, dir).sealFile("photo".toByteArray(), "p.jpg", "image/jpeg")
        val out = messenger(me, dir).outgoing("ch", "look", listOf(sf("file-1")))
        assertFalse(out.envelope.toString().contains("p.jpg"))
        val got = messenger(you, dir).incoming("ch", "p1", 5, out.message, out.envelope)
        assertEquals("p.jpg", got.files.single().name)
        assertArrayEquals("photo".toByteArray(), messenger(you, dir).openFile(ct, got.files.single()))
    }

    @Test fun aNewDeviceReadsTheHistoryOnlyAfterADeviceLinkReshare() {
        val me = Dev("me"); val you = Dev("you"); val dir = Dir("D", members(me, you))
        val out = messenger(you, dir).outgoing("ch", "old history")
        val mine = messenger(me, dir)
        assertEquals("old history", mine.incoming("ch", "p-old", 900L, out.message, out.envelope).text)   // archived on read
        val tablet = Dev("me")
        assertTrue("before the link the new device cannot read", messenger(tablet, dir).incoming("ch", "p-old", 900L, out.message, out.envelope).failed)
        val offer = messenger(tablet, dir).linkOffer()
        assertEquals(tablet.key.id, DeviceLink.parseOffer(offer)!!.id)
        assertNull("a misread code is refused", DeviceLink.parseOffer(offer.dropLast(1) + (if (offer.last() == '0') '1' else '0')))
        assertNull(DeviceLink.parseOffer("https://evil.example/x"))
        val bundle = mine.reshare(offer)!!
        assertFalse(bundle.toString().contains(E2eCrypto.b64(mine.keys.archived("p-old")!!)))
        assertEquals("another device cannot open the bundle", 0, messenger(Dev("me"), dir).acceptReshare(bundle))
        assertEquals(1, messenger(tablet, dir).acceptReshare(bundle))
        assertEquals("old history", messenger(tablet, dir).incoming("ch", "p-old", 900L, out.message, out.envelope).text)
        // the window: keys older than the re-share days stay behind
        assertEquals(0, DeviceLink.reshare(mine.keys.ring().archive, tablet.key, nowMs = 900L + 40 * 86_400_000L, days = 30).getInt("n"))
    }

    @Test fun publishedDeviceListsMergeAndAMalformedOneIsIgnored() {
        val me = Dev("me"); val other = Dev("me")
        val published = me.keys.publishable(listOf(other.key))
        assertEquals(setOf(me.key.id, other.key.id), published.map { it.id }.toSet())
        val json = DeviceKey.listJson(published)
        assertEquals(published, DeviceKey.parseList(json))
        assertTrue(DeviceKey.parseList("not json").isEmpty())
        assertTrue(DeviceKey.parseList("""[{"id":"x","pub":"AAAA"}]""").isEmpty())
        assertEquals("my own entry is replaced, not duplicated", 2, me.keys.publishable(published).size)
    }
}

package com.diegonmarcos.cloudinbox

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2498 the words this app says to the account door are the ones the door answers. */
class SignInWireTest {
    @Test fun `the wire words match the door`() {
        val door = File("../../ab_cloud-libs-shared/libs/account/src/main/java/com/diegonmarcos/superapp/profile/MatrixOAuthSessions.kt").readText()
        mapOf("GRANT" to SIGN_IN_GRANT, "METHOD_SESSION" to SIGN_IN_TAKE, "KEY_JSON" to SIGN_IN_JSON)
            .forEach { (name, value) -> assertTrue("$name differs from the door", "const val $name = \"$value\"" in door) }
    }
}

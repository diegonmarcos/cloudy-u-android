package com.diegonmarcos.cloudinbox

import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetReply
import com.diegonmarcos.fleet.platform.FleetRequest
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

private object JvmHttp : FleetHttpEngine {
    override suspend fun send(request: FleetRequest): FleetReply {
        val c = URL(request.url).openConnection() as HttpURLConnection
        c.requestMethod = request.method
        request.bearer?.let { c.setRequestProperty("Authorization", "Bearer $it") }
        request.body?.let { body ->
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.encodeToByteArray()) }
        }
        val code = c.responseCode
        val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
        return FleetReply(code, text)
    }
}

/** Log in, make a test room, send and read it back. Runs only where CI provides the account; never prints it. */
class MatrixE2eTest {
    @Test fun `a message sent to a test room comes back`() = runBlocking {
        val user = System.getenv("MATRIX_E2E_USER").orEmpty()
        val password = System.getenv("MATRIX_E2E_PASSWORD").orEmpty()
        val provided = user.isNotEmpty() && password.isNotEmpty()
        if (!provided) System.err.println("MATRIX E2E SKIPPED: MATRIX_E2E_USER / MATRIX_E2E_PASSWORD are not set. Nothing was verified.")
        assumeTrue("MATRIX E2E SKIPPED: no test account in this run", provided)
        val server = MATRIX_SERVER
        val matrix = Matrix(JvmHttp, Matrix.login(JvmHttp, server, user, password))
        val room = parseJson(
            JvmHttp.send(FleetRequest("$server/_matrix/client/v3/createRoom", "POST", matrix.session.token, body = json("name" to "Cloud Inbox e2e"))).body,
        )["room_id"].str
        val text = "e2e " + System.currentTimeMillis()
        matrix.send(room, text)
        assertTrue(matrix.history(room).any { it.text == text })
        JvmHttp.send(FleetRequest("$server/_matrix/client/v3/rooms/${encode(room)}/leave", "POST", matrix.session.token, body = "{}"))
        Unit
    }
}

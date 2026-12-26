import app.sterna.ui.search.SearchCount
import app.sterna.ui.search.searchCount
import app.sterna.util.isValidEmail
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** #2355 the shared Mail logic answers in the browser as it does in the APK. */
class MailLogicTest {
    @Test
    fun addressShape() {
        assertTrue(isValidEmail(" someone@example.org "))
        assertFalse(isValidEmail("someone@example"))
    }

    @Test
    fun aCountIsExactOnlyForAFinishedSearch() {
        assertEquals(SearchCount.EXACT, searchCount(complete = true, loading = false))
        assertEquals(SearchCount.AT_LEAST, searchCount(complete = true, loading = true))
    }
}

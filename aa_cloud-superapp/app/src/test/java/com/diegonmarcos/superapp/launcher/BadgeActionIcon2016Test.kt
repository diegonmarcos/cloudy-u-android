package com.diegonmarcos.superapp.launcher

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2016 An action with no icon (id 0) must resolve to a real fallback drawable, never reach painterResource as 0. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BadgeActionIcon2016Test {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test fun `icon 0 resolves to the fallback`() {
        assertEquals(BadgeActionIcon.FALLBACK, BadgeActionIcon.resolve(ctx, 0))
        assertNotEquals(0, BadgeActionIcon.FALLBACK)
        ctx.resources.getResourceTypeName(BadgeActionIcon.resolve(ctx, 0)) // resolvable, does not throw
    }

    @Test fun `an unknown id resolves to the fallback`() {
        assertEquals(BadgeActionIcon.FALLBACK, BadgeActionIcon.resolve(ctx, 0x7f7f7f7f))
    }

    @Test fun `a valid drawable is kept`() {
        assertEquals(R.drawable.ic_back, BadgeActionIcon.resolve(ctx, R.drawable.ic_back))
    }

    @Test fun `a non-drawable resource id falls back`() {
        assertEquals(BadgeActionIcon.FALLBACK, BadgeActionIcon.resolve(ctx, R.string.action_back))
    }
}

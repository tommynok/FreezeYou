package cf.playhi.freezeyou

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MainMultiSelectTest {

    private val notAvailable = "Not available"

    @Test
    fun `toggleSelectedPackage adds and removes packages and ignores placeholders`() {
        val selected = ArrayList<String>()

        assertTrue(Main.toggleSelectedPackage(selected, "com.example.a", notAvailable))
        assertEquals(listOf("com.example.a"), selected)

        assertFalse(Main.toggleSelectedPackage(selected, notAvailable, notAvailable))
        assertFalse(Main.toggleSelectedPackage(selected, null, notAvailable))
        assertFalse(Main.toggleSelectedPackage(selected, "  ", notAvailable))
        assertEquals(listOf("com.example.a"), selected)

        // Deselecting the last remaining item leaves the selection empty so the caller exits ActionMode.
        assertTrue(Main.toggleSelectedPackage(selected, "com.example.a", notAvailable))
        assertTrue(selected.isEmpty())
    }

    @Test
    fun `selectAllVisiblePackages adds only selectable visible rows without duplicating`() {
        val selected = ArrayList(listOf("com.example.hidden", "com.example.a"))
        val visibleRows = listOf(
            row("com.example.a"),
            row("com.example.b"),
            row(notAvailable),
            row(null)
        )

        Main.selectAllVisiblePackages(selected, visibleRows, notAvailable)

        assertEquals(
            listOf("com.example.hidden", "com.example.a", "com.example.b"),
            selected
        )
    }

    @Test
    fun `invertVisiblePackageSelection flips visible rows and drops to empty when all visible were selected`() {
        val selected = ArrayList(listOf("com.example.a", "com.example.b"))
        val visibleRows = listOf(
            row("com.example.a"),
            row("com.example.b"),
            row(notAvailable)
        )

        Main.invertVisiblePackageSelection(selected, visibleRows, notAvailable)
        assertTrue(selected.isEmpty())
    }

    @Test
    fun `invertVisiblePackageSelection preserves hidden selected packages during search`() {
        val selected = ArrayList(listOf("com.example.hidden", "com.example.a"))
        val visibleRows = listOf(
            row("com.example.a"),
            row("com.example.b")
        )

        Main.invertVisiblePackageSelection(selected, visibleRows, notAvailable)

        assertEquals(listOf("com.example.hidden", "com.example.b"), selected)
    }

    private fun row(pkgName: String?): Map<String, Any> {
        val map = HashMap<String, Any>()
        if (pkgName != null) {
            map["PackageName"] = pkgName
        }
        return map
    }
}

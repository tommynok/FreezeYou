package cf.playhi.freezeyou

import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Verifies that the system-font branch ships no bundled font files and declares no custom or
 * condensed `fontFamily` overrides on any applied theme across API levels.
 */
class ThemeTypefaceTest {

    private val appliedThemes = listOf(
        "AppTheme.Default" to "AppTheme.Default.Dialog",
        "AppTheme.Dark.Default" to "AppTheme.Dark.Dialog.Default",
        "AppTheme.Dark.Black" to "AppTheme.Dark.Dialog.Black",
    )

    private fun moduleDir(): File {
        var dir = File("").absoluteFile
        while (!File(dir, "app/src/main/res").isDirectory) {
            dir = dir.parentFile ?: error("app/src/main/res not found above ${File("").absoluteFile}")
        }
        return File(dir, "app")
    }

    private data class Declared(val parent: String?, val items: Map<String, String>)

    private fun declaredStyles(): Map<String, Map<String, Declared>> {
        val out = mutableMapOf<String, Map<String, Declared>>()
        val resDir = File(moduleDir(), "src/main/res")
        resDir.listFiles { file -> file.isDirectory && file.name.startsWith("values") }!!
            .sortedBy { it.name }
            .forEach { dir ->
                val styles = mutableMapOf<String, Declared>()
                dir.listFiles { file -> file.extension == "xml" }!!
                    .sortedBy { it.name }
                    .forEach { file ->
                        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
                        val nodes = document.getElementsByTagName("style")
                        for (i in 0 until nodes.length) {
                            val style = nodes.item(i) as Element
                            val name = style.getAttribute("name")
                            if (name.isEmpty()) continue
                            val items = mutableMapOf<String, String>()
                            val itemNodes = style.getElementsByTagName("item")
                            for (j in 0 until itemNodes.length) {
                                val item = itemNodes.item(j) as Element
                                items[item.getAttribute("name")] = item.textContent.trim()
                            }
                            val parent = style.getAttribute("parent")
                            styles[name] = Declared(if (parent.isEmpty()) null else parent, items)
                        }
                    }
                out[dir.name] = styles
            }
        return out
    }

    private fun foldersAt(
        declared: Map<String, Map<String, Declared>>,
        api: Int,
    ): List<String> {
        val versioned = Regex("values-v(\\d+)")
        return declared.keys
            .filter { folder ->
                folder == "values" ||
                    versioned.matchEntire(folder)?.groupValues?.get(1)?.toInt()?.let { it <= api } == true
            }
            .sortedBy { folder ->
                if (folder == "values") 0 else versioned.matchEntire(folder)!!.groupValues[1].toInt()
            }
    }

    private fun folderWith(
        declared: Map<String, Map<String, Declared>>,
        folders: List<String>,
        name: String?,
    ): String? {
        if (name == null) return null
        return folders.lastOrNull { declared[it]?.containsKey(name) == true }
    }

    private fun fontAt(declared: Map<String, Map<String, Declared>>, api: Int, name: String): String? {
        val folders = foldersAt(declared, api)
        var current = name
        var folder = folderWith(declared, folders, current)
        val seen = mutableSetOf<String>()
        var font: String? = null
        while (folder != null && seen.add(current)) {
            val declaredStyle = declared[folder]!![current]!!
            font = declaredStyle.items["android:fontFamily"] ?: declaredStyle.items["fontFamily"] ?: font
            current = declaredStyle.parent ?: break
            folder = folderWith(declared, folders, current)
        }
        return font
    }

    @Test
    fun everyThemeUsesDefaultSystemFontAcrossApiLevels() {
        val declared = declaredStyles()
        val problems = mutableListOf<String>()

        for ((screen, dialog) in appliedThemes) {
            for ((label, name) in listOf("screen" to screen, "dialog" to dialog)) {
                for (api in listOf(16, 26, 31)) {
                    val font = fontAt(declared, api, name)
                    if (font != null) {
                        problems += "$name ($label) at API $api overrides fontFamily with $font"
                    }
                }
            }
        }

        assertTrue(
            "System-font branch must not override fontFamily:\n- " + problems.joinToString("\n- "),
            problems.isEmpty(),
        )
    }

    @Test
    fun noBundledFontFilesAreShipped() {
        val fontDir = File(moduleDir(), "src/main/res/font")
        val fontFiles = if (fontDir.isDirectory) {
            fontDir.listFiles()?.filter { it.isFile } ?: emptyList()
        } else {
            emptyList()
        }
        assertTrue(
            "Expected no bundled font files in res/font, found: ${fontFiles.map { it.name }}",
            fontFiles.isEmpty(),
        )
    }
}

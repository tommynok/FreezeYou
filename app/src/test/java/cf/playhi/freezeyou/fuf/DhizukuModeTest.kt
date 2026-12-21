package cf.playhi.freezeyou.fuf

import cf.playhi.freezeyou.R
import cf.playhi.freezeyou.utils.DevicePolicyHiddenCalls
import cf.playhi.freezeyou.utils.DhizukuDevicePolicy
import cf.playhi.freezeyou.utils.FUFUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DhizukuModeTest {

    @Test
    @Suppress("DEPRECATION")
    fun dhizukuModeIdIs14AndFollowsPorterInEveryModeList() {
        assertEquals(14, FUFSinglePackage.API_FREEZEYOU_DHIZUKU_HIDE)
        assertEquals(0, FUFSinglePackage.API_FREEZEYOU_LEGACY_AUTO)
        assertEquals(1, FUFSinglePackage.API_FREEZEYOU_MROOT_DPM)
        assertEquals(10, FUFSinglePackage.API_FREEZEYOU_SHIZUKU_SYSTEM_APP_ENABLE_DISABLE)
        assertEquals(13, FUFSinglePackage.API_FREEZEYOU_PORTER_SYSTEM_APP_ENABLE_DISABLE)

        val res = moduleResDir()
        val values = stringArrayItems(
            File(res, "values/strings.xml").readText(),
            "selectFUFModeSelectionValues"
        )
        assertEquals(listOf("13", "12", "11", "14"), values.takeLast(4))
        assertEquals(1, values.count { it == "14" })
        assertEquals(15, values.size)

        val locales = res.listFiles { file -> file.isDirectory && file.name.startsWith("values") }
            ?: error("No values directories in $res")
        var translatedLists = 0
        for (locale in locales) {
            val strings = File(locale, "strings.xml")
            if (!strings.isFile) continue
            val labels = stringArrayItems(strings.readText(), "selectFUFModeSelection")
            if (labels.isEmpty()) continue
            translatedLists++
            assertEquals(strings.path, values.size, labels.size)
            val label = labels.last()
            when (locale.name) {
                "values-zh-rCN" -> assertEquals(strings.path, "Dhizuku（隐藏模式）", label)
                "values" -> assertEquals(strings.path, "Dhizuku (Hide Mode)", label)
                else -> assertTrue(strings.path, label.startsWith("Dhizuku"))
            }
        }
        assertEquals(4, translatedLists)
    }

    @Test
    fun dhizukuErrorsMapToTheirOwnMessagesWithoutCollidingWithStateDidNotChange() {
        assertEquals(
            R.string.stateDidNotChange,
            FUFUtils.fufResultMessageRes(FUFSinglePackage.ERROR_STATE_DID_NOT_CHANGE)
        )
        assertEquals(
            R.string.dhizukuNotInstalledOrNotActivated,
            FUFUtils.fufResultMessageRes(FUFSinglePackage.ERROR_DHIZUKU_NOT_AVAILABLE)
        )
        assertEquals(
            R.string.dhizukuPermissionNotGranted,
            FUFUtils.fufResultMessageRes(FUFSinglePackage.ERROR_DHIZUKU_PERMISSION_NOT_GRANTED)
        )
        assertEquals(
            R.string.dhizukuHideUnhideFailed,
            FUFUtils.fufResultMessageRes(FUFSinglePackage.ERROR_DHIZUKU_EXECUTE_FAILED)
        )
        assertEquals(
            R.string.isNotDevicePolicyManager,
            FUFUtils.fufResultMessageRes(FUFSinglePackage.ERROR_NOT_DEVICE_POLICY_MANAGER)
        )
        assertEquals(
            R.string.executeFailedFromSystem,
            FUFUtils.fufResultMessageRes(FUFSinglePackage.ERROR_DPM_EXECUTE_FAILED_FROM_SYSTEM)
        )
        assertEquals(-17, FUFSinglePackage.ERROR_STATE_DID_NOT_CHANGE)
        assertEquals(-18, FUFSinglePackage.ERROR_DHIZUKU_NOT_AVAILABLE)
        assertEquals(-19, FUFSinglePackage.ERROR_DHIZUKU_PERMISSION_NOT_GRANTED)
        assertEquals(-20, FUFSinglePackage.ERROR_DHIZUKU_EXECUTE_FAILED)
    }

    @Test
    fun frozenStateIgnoresDhizukuWhenItIsUnavailable() {
        assertFalse(FUFUtils.combineMRootFrozen(ownDevicePolicyHidden = false, dhizukuHidden = null))
        assertTrue(FUFUtils.combineMRootFrozen(ownDevicePolicyHidden = true, dhizukuHidden = null))
        assertFalse(FUFUtils.combineMRootFrozen(ownDevicePolicyHidden = false, dhizukuHidden = false))
        assertTrue(FUFUtils.combineMRootFrozen(ownDevicePolicyHidden = false, dhizukuHidden = true))

        var queried = false
        assertNull(
            DhizukuDevicePolicy.hiddenStateFromDhizuku(DhizukuDevicePolicy.Status.NOT_AVAILABLE) {
                queried = true
                true
            }
        )
        assertNull(
            DhizukuDevicePolicy.hiddenStateFromDhizuku(DhizukuDevicePolicy.Status.PERMISSION_REQUIRED) {
                queried = true
                true
            }
        )
        assertFalse(queried)
        assertTrue(
            DhizukuDevicePolicy.hiddenStateFromDhizuku(DhizukuDevicePolicy.Status.READY) { true } == true
        )
        assertNull(
            DhizukuDevicePolicy.hiddenStateFromDhizuku(DhizukuDevicePolicy.Status.READY) {
                throw IllegalStateException("binder dead")
            }
        )
    }

    @Test
    fun hiddenApiArgumentsFollowTheDeviceSignature() {
        val component = Class.forName("android.content.ComponentName")
        val string = String::class.java
        val booleanType = java.lang.Boolean.TYPE
        val intType = Integer.TYPE
        val admin = Any()

        assertArrayEqualsAny(
            arrayOf(admin, "com.example.app", true),
            DevicePolicyHiddenCalls.buildArguments(
                arrayOf(component, string, booleanType),
                admin,
                "com.rosan.dhizuku",
                "com.example.app",
                hidden = true,
                userId = 0,
                firstBooleanIsHidden = true
            )
        )
        assertArrayEqualsAny(
            arrayOf(admin, "com.rosan.dhizuku", "com.example.app", true),
            DevicePolicyHiddenCalls.buildArguments(
                arrayOf(component, string, string, booleanType),
                admin,
                "com.rosan.dhizuku",
                "com.example.app",
                hidden = true,
                userId = 0,
                firstBooleanIsHidden = true
            )
        )
        assertArrayEqualsAny(
            arrayOf(admin, "com.rosan.dhizuku", "com.example.app", true, false),
            DevicePolicyHiddenCalls.buildArguments(
                arrayOf(component, string, string, booleanType, booleanType),
                admin,
                "com.rosan.dhizuku",
                "com.example.app",
                hidden = true,
                userId = 10,
                firstBooleanIsHidden = true
            )
        )
        assertArrayEqualsAny(
            arrayOf(admin, "com.rosan.dhizuku", "com.example.app", false),
            DevicePolicyHiddenCalls.buildArguments(
                arrayOf(component, string, string, booleanType),
                admin,
                "com.rosan.dhizuku",
                "com.example.app",
                hidden = true,
                userId = 0,
                firstBooleanIsHidden = false
            )
        )
        assertArrayEqualsAny(
            arrayOf(admin, "com.rosan.dhizuku", "com.example.app", true, 10),
            DevicePolicyHiddenCalls.buildArguments(
                arrayOf(component, string, string, booleanType, intType),
                admin,
                "com.rosan.dhizuku",
                "com.example.app",
                hidden = true,
                userId = 10,
                firstBooleanIsHidden = true
            )
        )
    }

    private fun assertArrayEqualsAny(expected: Array<Any?>, actual: Array<Any?>) {
        assertEquals(expected.size, actual.size)
        for (index in expected.indices) {
            assertEquals(expected[index], actual[index])
        }
    }

    private fun moduleResDir(): File {
        val cwd = File(System.getProperty("user.dir") ?: error("user.dir is unset"))
        val candidates = listOf(
            File(cwd, "src/main/res"),
            File(cwd, "app/src/main/res")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Cannot find app resources from $cwd")
    }

    private fun stringArrayItems(xml: String, arrayName: String): List<String> {
        val array = Regex(
            """<string-array\s+name="$arrayName"[^>]*>(.*?)</string-array>""",
            RegexOption.DOT_MATCHES_ALL
        ).find(xml)?.groupValues?.get(1) ?: return emptyList()
        return Regex("""<item>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(array)
            .map { it.groupValues[1].trim() }
            .toList()
    }
}

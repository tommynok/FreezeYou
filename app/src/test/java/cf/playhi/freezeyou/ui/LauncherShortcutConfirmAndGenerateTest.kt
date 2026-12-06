package cf.playhi.freezeyou.ui

import android.app.Application
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.button.MaterialButton
import cf.playhi.freezeyou.Freeze
import cf.playhi.freezeyou.R
import cf.playhi.freezeyou.utils.FUFUtils
import cf.playhi.freezeyou.utils.ShadowContractMMKV
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    qualifiers = "ru-rRU",
    application = Application::class,
    shadows = [ShadowContractMMKV::class],
    instrumentedPackages = ["com.tencent.mmkv"]
)
class LauncherShortcutConfirmAndGenerateTest {

    @Before
    fun resetStorage() {
        ShadowContractMMKV.reset()
    }

    @Test
    fun `describeShortcutAction mirrors FreezeActivityViewModel behavior for every mode`() {
        // Activity shortcut mode (justLaunch)
        assertEquals(
            R.string.launch,
            LauncherShortcutConfirmAndGenerateActivity.describeShortcutAction(
                "toggle", false, true, false, false, true, null
            )
        )
        assertEquals(
            R.string.UFAndRun,
            LauncherShortcutConfirmAndGenerateActivity.describeShortcutAction(
                "dialog", true, false, false, false, true, null
            )
        )

        // Toggle (auto freeze/unfreeze)
        assertEquals(
            R.string.UFAndRun,
            LauncherShortcutConfirmAndGenerateActivity.describeShortcutAction(
                "toggle", true, true, false, false, false, null
            )
        )
        assertEquals(
            R.string.UFImmediately,
            LauncherShortcutConfirmAndGenerateActivity.describeShortcutAction(
                "toggle", true, true, false, false, false, FUFUtils.ONLY_UNFREEZE_TARGET
            )
        )
        assertEquals(
            R.string.UFImmediately,
            LauncherShortcutConfirmAndGenerateActivity.describeShortcutAction(
                "toggle", true, false, false, false, false, null
            )
        )
        assertEquals(
            R.string.freezeImmediately,
            LauncherShortcutConfirmAndGenerateActivity.describeShortcutAction(
                "toggle", false, true, false, false, false, null
            )
        )
        assertEquals(
            R.string.chooseAction,
            LauncherShortcutConfirmAndGenerateActivity.describeShortcutAction(
                "toggle", false, true, true, false, false, null
            )
        )
        assertEquals(
            R.string.chooseAction,
            LauncherShortcutConfirmAndGenerateActivity.describeShortcutAction(
                "toggle", false, true, false, true, false, null
            )
        )

        // Open and unfreeze immediately
        assertEquals(
            R.string.onlyUnfreeze,
            LauncherShortcutConfirmAndGenerateActivity.describeShortcutAction(
                "open_and_uf", true, false, false, false, false, FUFUtils.ONLY_UNFREEZE_TARGET
            )
        )
        assertEquals(
            R.string.UFAndRun,
            LauncherShortcutConfirmAndGenerateActivity.describeShortcutAction(
                "open_and_uf", true, false, false, false, false, null
            )
        )
        assertEquals(
            R.string.launch,
            LauncherShortcutConfirmAndGenerateActivity.describeShortcutAction(
                "open_and_uf", false, false, false, false, false, null
            )
        )

        // Dialog mode
        assertEquals(
            R.string.chooseAction,
            LauncherShortcutConfirmAndGenerateActivity.describeShortcutAction(
                "dialog", false, false, false, false, false, null
            )
        )
    }

    @Test
    fun `buildSimulateConfirmationMessage omits blank task line and preserves order`() {
        assertEquals(
            "Заморозка немедленно\ncom.example.app\nАктивити (экран) запуска: Запуск",
            LauncherShortcutConfirmAndGenerateActivity.buildSimulateConfirmationMessage(
                "Заморозка немедленно",
                "com.example.app",
                "Активити (экран) запуска: Запуск",
                "  "
            )
        )
        assertEquals(
            "Разморозка и запуск\ncom.example.app\nАктивити (экран) запуска: Запуск\nЗадача: ping",
            LauncherShortcutConfirmAndGenerateActivity.buildSimulateConfirmationMessage(
                "Разморозка и запуск",
                "com.example.app",
                "Активити (экран) запуска: Запуск",
                "Задача: ping"
            )
        )
    }

    @Test
    fun `activity selector stays visible while advanced options start collapsed and survive recreation`() {
        val intent = Intent(
            RuntimeEnvironment.getApplication(),
            LauncherShortcutConfirmAndGenerateActivity::class.java
        )
            .putExtra("pkgName", "com.example.app")
            .putExtra("name", "Example App")

        val controller = Robolectric.buildActivity(
            LauncherShortcutConfirmAndGenerateActivity::class.java,
            intent
        ).setup()
        var activity = controller.get()

        val toggleButton = activity.findViewById<MaterialButton>(R.id.lscaga_advanced_toggle_button)
        val advancedContainer = activity.findViewById<LinearLayout>(R.id.lscaga_advanced_container)
        val targetRow = activity.findViewById<View>(R.id.lscaga_target_linearLayout)
        val targetLabel = activity.findViewById<TextView>(R.id.lscaga_target_textView)
        val nameField = activity.findViewById<EditText>(R.id.lscaga_displayName_editText)
        val previewName = activity.findViewById<TextView>(R.id.lscaga_preview_name_textView)

        assertEquals(View.VISIBLE, targetRow.visibility)
        assertEquals("Активити (экран) запуска", targetLabel.text.toString())
        assertEquals(View.VISIBLE, toggleButton.visibility)
        assertNotNull(toggleButton.icon)
        assertEquals(View.GONE, advancedContainer.visibility)
        assertEquals("Показать дополнительные параметры", toggleButton.text.toString())
        assertEquals("Example App", previewName.text.toString())

        // Expanding advanced options and changing name + custom icon must survive rotation/recreate.
        toggleButton.performClick()
        assertEquals(View.VISIBLE, advancedContainer.visibility)
        assertEquals("Скрыть дополнительные параметры", toggleButton.text.toString())

        nameField.setText("Custom Label")
        assertEquals("Custom Label", previewName.text.toString())

        val customBitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val customDrawable = BitmapDrawable(RuntimeEnvironment.getApplication().resources, customBitmap)
        val draft = androidx.lifecycle.ViewModelProvider(activity)
            .get(LauncherShortcutConfirmAndGenerateActivity.ShortcutDraftViewModel::class.java)
        draft.finalDrawable = customDrawable

        controller.recreate()
        activity = controller.get()

        assertEquals(
            View.VISIBLE,
            activity.findViewById<LinearLayout>(R.id.lscaga_advanced_container).visibility
        )
        assertEquals(
            "Скрыть дополнительные параметры",
            activity.findViewById<Button>(R.id.lscaga_advanced_toggle_button).text.toString()
        )
        assertEquals(
            "Custom Label",
            activity.findViewById<TextView>(R.id.lscaga_preview_name_textView).text.toString()
        )
        assertSame(
            customDrawable,
            activity.findViewById<ImageButton>(R.id.lscaga_icon_imageButton).drawable
        )

        // Clicking Test must ask for confirmation first rather than launching Freeze silently.
        activity.findViewById<Button>(R.id.lscaga_simulate_button).performClick()
        assertNull(Shadows.shadowOf(activity).nextStartedActivity)
        val dialog = ShadowDialog.getLatestDialog() as? AlertDialog
        assertNotNull(dialog)
        assertTrue(dialog!!.isShowing)
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val launched = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(launched)
        assertEquals(Freeze::class.java.name, launched.component?.className)
    }

    @Test
    fun `activityShortcutMode shows target row directly and disables action buttons until target picked`() {
        val intent = Intent(
            RuntimeEnvironment.getApplication(),
            LauncherShortcutConfirmAndGenerateActivity::class.java
        )
            .putExtra("pkgName", "com.example.missing")
            .putExtra("name", "Missing App")
            .putExtra("activityShortcutMode", true)

        val controller = Robolectric.buildActivity(
            LauncherShortcutConfirmAndGenerateActivity::class.java,
            intent
        ).setup()
        val activity = controller.get()

        assertEquals(
            View.GONE,
            activity.findViewById<View>(R.id.lscaga_package_linearLayout).visibility
        )
        assertEquals(
            View.VISIBLE,
            activity.findViewById<View>(R.id.lscaga_target_linearLayout).visibility
        )
        assertEquals(
            View.VISIBLE,
            activity.findViewById<EditText>(R.id.lscaga_target_editText).visibility
        )
        assertEquals(
            View.GONE,
            activity.findViewById<Button>(R.id.lscaga_target_button).visibility
        )
        assertEquals(
            View.GONE,
            activity.findViewById<Button>(R.id.lscaga_advanced_toggle_button).visibility
        )
        assertEquals(
            View.GONE,
            activity.findViewById<LinearLayout>(R.id.lscaga_advanced_container).visibility
        )
        assertEquals(
            View.GONE,
            activity.findViewById<EditText>(R.id.lscaga_task_editText).visibility
        )
        assertEquals(
            View.GONE,
            activity.findViewById<EditText>(R.id.lscaga_id_editText).visibility
        )
        assertFalse(activity.findViewById<Button>(R.id.lscaga_generate_button).isEnabled)
        assertFalse(activity.findViewById<Button>(R.id.lscaga_simulate_button).isEnabled)
    }
}

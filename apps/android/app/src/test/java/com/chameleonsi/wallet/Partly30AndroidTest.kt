package com.chameleonsi.wallet

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Partly-30 Android residuals: W-08 (every separate window
 * filters obscured touches) and N-AK-8 (password fields carry
 * password semantics, not masking alone).
 */
class Partly30AndroidTest {

    @Test
    fun everySeparateWindowFiltersObscuredTouches() {
        val root = File("src/main/java")
        val windowSite = Regex(
            """\b(AlertDialog|ModalBottomSheet|DropdownMenu|Popup)\s*\(""",
        )
        val offenders = mutableListOf<String>()
        root.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            if (windowSite.containsMatchIn(text) &&
                !text.contains("OverlayTouchFilter()")
            ) {
                offenders += file.path
            }
        }
        assertTrue("separate windows without filter: $offenders", offenders.isEmpty())
        // The filter itself sets the platform flag.
        val sheet = File(
            "src/main/java/com/chameleonsi/wallet/ui/SheetContainer.kt",
        ).readText()
        assertTrue(sheet.contains("fun OverlayTouchFilter()"))
        assertTrue(sheet.contains("filterTouchesWhenObscured = true"))
        // The Defense sheet (no HouseSheet) is covered by name.
        val defense = File(
            "src/main/java/com/chameleonsi/wallet/ui/screens/Defense.kt",
        ).readText()
        assertTrue(defense.contains("OverlayTouchFilter()"))
    }

    @Test
    fun stepUpAndHousePasswordFieldsAreRealPasswordFields() {
        val stepUp = File(
            "src/main/java/com/chameleonsi/wallet/ui/screens/StepUpChallenge.kt",
        ).readText()
        assertTrue(stepUp.contains("KeyboardType.Password"))
        assertTrue(stepUp.contains("semantics { password() }"))
        val field = File(
            "src/main/java/com/chameleonsi/wallet/ui/FieldComposition.kt",
        ).readText()
        assertTrue(field.contains("semantics { password() }"))
    }
}

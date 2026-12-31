package com.chameleonsi.wallet.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import com.chameleonsi.wallet.ui.icons.AppIcons
import com.chameleonsi.wallet.ui.screens.HouseIconButton
import com.chameleonsi.wallet.ui.theme.ChameleonSIWalletTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * FIX1226 Batch A (a11y): Home sort/search/+ dumped an
 * unnamed clickable node — the content description sat on
 * the non-clickable glyph child. HouseIconButton now puts
 * name + Button role on the merged clickable node itself.
 */
class Fix1226HouseIconButtonA11yTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun sortSearchAddAreNamedClickableButtons() {
        rule.setContent {
            ChameleonSIWalletTheme {
                Row {
                    HouseIconButton(
                        icon = AppIcons.FilterOutline,
                        contentDescription = "Sort: Value",
                        testTag = "home-sort",
                        onClick = {},
                    )
                    HouseIconButton(
                        icon = AppIcons.SearchOutline,
                        contentDescription = "Search",
                        testTag = "global-search-entry",
                        onClick = {},
                    )
                    HouseIconButton(
                        icon = AppIcons.AddOutline,
                        contentDescription = "Add token",
                        testTag = "home-add-token",
                        onClick = {},
                    )
                }
            }
        }
        for (label in listOf("Sort: Value", "Search", "Add token")) {
            val node = rule.onNodeWithContentDescription(label)
            node.assertHasClickAction()
            assertEquals(
                Role.Button,
                node.fetchSemanticsNode().config[SemanticsProperties.Role],
            )
        }
    }
}

package com.chameleonsi.wallet.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.dropbox.dropshots.Dropshots
import com.chameleonsi.wallet.ui.screens.HouseQuickAction
import com.chameleonsi.wallet.ui.theme.ChameleonSIWalletTheme
import com.chameleonsi.wallet.ui.theme.Spacing
import org.junit.Rule
import org.junit.Test

/**
 * ADAPTIVE 25 Dec 2026: Dropshots 0.5.0 golden, pinned
 * (0.6.0 needs AGP 9; this tree is AGP 8.9.3).
 * Deterministic fixture: tight-tier Home chrome pieces
 * (compact quick actions with label inside the 48dp
 * pill, two token rows) at pinned density/font, no
 * network, no vault, no animation. Golden is
 * device-config bound: record and verify on the same
 * emulator (emulator-5556, ANGLE/SwiftShader,
 * 1080x2400@420) or re-record.
 *
 * Record: ./gradlew :app:recordDebugAndroidTestScreenshots
 *   -Pandroid.testInstrumentationRunnerArguments.class=
 *   com.chameleonsi.wallet.ui.DropshotsAdaptiveTest
 * Verify: ./gradlew :app:connectedDebugAndroidTest
 *   (same class filter, ANDROID_SERIAL=emulator-5556)
 * connectedAndroidTest uninstalls app+data afterwards:
 * never run it against a wallet that must survive.
 */
class DropshotsAdaptiveTest {

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val dropshots = Dropshots()

    @Test
    fun adaptiveHomeTightChrome() {
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2f, 1f),
                LocalAnimatorScale provides 0f,
            ) {
                ChameleonSIWalletTheme {
                    Surface(Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier.fillMaxWidth()
                                .padding(Spacing.lg),
                            verticalArrangement =
                                Arrangement.spacedBy(Spacing.sm),
                        ) {
                            Text(
                                "Adaptive",
                                style = MaterialTheme.typography
                                    .headlineMedium,
                            )
                            Row(
                                horizontalArrangement =
                                    Arrangement.spacedBy(Spacing.sm),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                HouseQuickAction(
                                    icon = com.chameleonsi.wallet.ui
                                        .icons.AppIcons.AddOutline,
                                    label = "Deposit",
                                    onClick = {},
                                    enabled = true,
                                    modifier = Modifier.weight(1f),
                                    discSize = 48.dp,
                                    style = com.chameleonsi.wallet.ui
                                        .screens.HouseQuickActionStyle(
                                            widePill = true,
                                            homePressed = true,
                                            mode = com.chameleonsi.wallet
                                                .ui.screens
                                                .QuickTileMode.TIGHT,
                                        ),
                                )
                                HouseQuickAction(
                                    icon = com.chameleonsi.wallet.ui
                                        .icons.AppIcons.SendOutline,
                                    label = "Send",
                                    onClick = {},
                                    enabled = true,
                                    modifier = Modifier.weight(1f),
                                    discSize = 48.dp,
                                    style = com.chameleonsi.wallet.ui
                                        .screens.HouseQuickActionStyle(
                                            widePill = true,
                                            homePressed = true,
                                            mode = com.chameleonsi.wallet
                                                .ui.screens
                                                .QuickTileMode.TIGHT,
                                        ),
                                )
                            }
                            repeat(2) { index ->
                                Surface(
                                    shape = MaterialTheme.shapes.large,
                                    color = MaterialTheme.colorScheme
                                        .surfaceVariant,
                                    modifier = Modifier.fillMaxWidth()
                                        .height(69.dp),
                                ) {
                                    Text(
                                        if (index == 0) "ETH" else "SOL",
                                        style = MaterialTheme.typography
                                            .titleMedium,
                                        modifier = Modifier
                                            .padding(Spacing.lg),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        dropshots.assertSnapshot(
            rule.activity.findViewById(android.R.id.content),
            "adaptive-home-tight",
        )
    }
}

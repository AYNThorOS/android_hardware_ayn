/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.thoros.center.R
import org.thoros.center.ui.Labels
import org.thoros.center.ui.components.Choice
import org.thoros.center.ui.components.FooterText
import org.thoros.center.ui.components.PaneHeader
import org.thoros.center.ui.components.SegmentedChoice
import org.thoros.center.ui.components.ThorCard
import org.thoros.center.ui.components.UnavailableCard
import org.thoros.center.vm.PerformanceViewModel

@Composable
fun PerformancePane() {
    val vm: PerformanceViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()

    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose {}
    }

    PaneScaffold {
        PaneHeader(title = stringResource(R.string.pane_performance))
        when (state.available) {
            null -> {}
            false -> UnavailableCard(stringResource(R.string.performance_unavailable))
            true -> {
                ThorCard(title = stringResource(R.string.performance_default_profile)) {
                    SegmentedChoice(
                        options =
                            Labels.PROFILES.map { Choice(it, stringResource(Labels.profile(it))) },
                        selected = state.profile,
                        onSelect = vm::setProfile,
                        fill = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    state.profile?.let { FooterText(stringResource(Labels.profileHint(it))) }
                }
                FooterText(stringResource(R.string.performance_games_hint))
            }
        }
    }
}

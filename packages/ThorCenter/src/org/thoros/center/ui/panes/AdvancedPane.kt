/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.panes

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.thoros.center.R
import org.thoros.center.ui.Labels
import org.thoros.center.ui.components.FooterText
import org.thoros.center.ui.components.PaneHeader
import org.thoros.center.ui.components.PillButton
import org.thoros.center.ui.components.RowGroup
import org.thoros.center.ui.components.SectionTitle
import org.thoros.center.ui.components.StepButton
import org.thoros.center.ui.components.ThorCard
import org.thoros.center.ui.components.ThorShapes
import org.thoros.center.ui.components.UnavailableCard
import org.thoros.center.vm.AdvancedViewModel

@Composable
fun AdvancedPane() {
    val vm: AdvancedViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val res = LocalContext.current.resources

    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose {}
    }

    PaneScaffold {
        PaneHeader(title = stringResource(R.string.pane_advanced))
        if (!state.accepted) {
            WarningGate(onAccept = vm::accept)
            return@PaneScaffold
        }
        when (state.available) {
            null -> return@PaneScaffold
            false -> {
                UnavailableCard(stringResource(R.string.advanced_unavailable))
                return@PaneScaffold
            }
            true -> {}
        }

        if (state.resetByCrashGuard) {
            ThorCard { FooterText(stringResource(R.string.advanced_reset_by_guard)) }
        }

        if (state.clusters.isNotEmpty()) {
            RowGroup {
                SectionTitle(stringResource(R.string.advanced_cpu_title))
                state.clusters.forEachIndexed { index, cluster ->
                    val title = clusterTitle(res, index, state.clusters.size)
                    StepperRow(
                        title = title,
                        summary =
                            joinSummary(
                                res,
                                listOfNotNull(
                                    cluster.cpuCount
                                        .takeIf { it > 0 }
                                        ?.let {
                                            res.getQuantityString(R.plurals.cpu_cores, it, it)
                                        },
                                    res.getString(
                                        if (cluster.isUncapped) {
                                            R.string.advanced_no_limit
                                        } else {
                                            R.string.advanced_limited
                                        }
                                    ),
                                ),
                            ),
                        value =
                            res.getString(
                                R.string.frequency_ghz,
                                Labels.decimal(
                                    cluster.frequenciesKhz[cluster.index] / 1_000_000f,
                                    2,
                                ),
                            ),
                        downLabel = res.getString(R.string.advanced_lower_limit, title),
                        upLabel = res.getString(R.string.advanced_raise_limit, title),
                        canDown = cluster.index > 0,
                        canUp = !cluster.isUncapped,
                        onStep = { vm.stepCluster(cluster.policy, it) },
                        shape = ThorShapes.vertical(index, state.clusters.size),
                    )
                }
            }
        }

        state.gpu?.let { gpu ->
            RowGroup {
                SectionTitle(stringResource(R.string.advanced_gpu_title))
                val title = res.getString(R.string.advanced_gpu)
                StepperRow(
                    title = title,
                    summary =
                        res.getString(
                            if (gpu.isUncapped) R.string.advanced_no_limit
                            else R.string.advanced_limited
                        ),
                    value = res.getString(R.string.frequency_mhz, gpu.frequenciesMhz[gpu.index]),
                    downLabel = res.getString(R.string.advanced_lower_limit, title),
                    upLabel = res.getString(R.string.advanced_raise_limit, title),
                    canDown = gpu.index > 0,
                    canUp = !gpu.isUncapped,
                    onStep = vm::stepGpu,
                    shape = ThorShapes.Card,
                )
            }
        }

        SafetyCard(onReset = vm::resetToDefaults)
    }
}

/** Names clusters by position: the usual little, big and prime layout of Snapdragon chips. */
private fun clusterTitle(res: Resources, index: Int, count: Int): String =
    when {
        count == 3 && index == 0 -> res.getString(R.string.cluster_efficiency)
        count == 3 && index == 1 -> res.getString(R.string.cluster_performance)
        count == 3 && index == 2 -> res.getString(R.string.cluster_prime)
        count == 2 && index == 0 -> res.getString(R.string.cluster_efficiency)
        count == 2 && index == 1 -> res.getString(R.string.cluster_performance)
        else -> res.getString(R.string.cluster_numbered, index + 1)
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepperRow(
    title: String,
    summary: String,
    value: String,
    downLabel: String,
    upLabel: String,
    canDown: Boolean,
    canUp: Boolean,
    onStep: (Int) -> Unit,
    shape: Shape,
) {
    FlowRow(
        modifier =
            Modifier.fillMaxWidth()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Column(
            modifier =
                Modifier.align(Alignment.CenterVertically)
                    .widthIn(min = 200.dp)
                    .weight(1f)
                    .semantics(mergeDescendants = true) {}
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier.align(Alignment.CenterVertically),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StepButton(
                text = stringResource(R.string.step_minus),
                contentDescription = downLabel,
                onClick = { onStep(-1) },
                enabled = canDown,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier =
                    Modifier.widthIn(min = 110.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
            StepButton(
                text = stringResource(R.string.step_plus),
                contentDescription = upLabel,
                onClick = { onStep(1) },
                enabled = canUp,
            )
        }
    }
}

@Composable
private fun WarningGate(onAccept: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .clip(ThorShapes.Card)
                .background(colors.errorContainer)
                .padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_warning),
            contentDescription = null,
            tint = colors.onErrorContainer,
            modifier = Modifier.size(40.dp),
        )
        Text(
            text = stringResource(R.string.advanced_warning_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.onErrorContainer,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.advanced_warning_body),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.onErrorContainer,
        )
        PillButton(
            text = stringResource(R.string.advanced_warning_accept),
            onClick = onAccept,
            container = colors.onErrorContainer,
            content = colors.errorContainer,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SafetyCard(onReset: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    FlowRow(
        modifier =
            Modifier.fillMaxWidth()
                .clip(ThorShapes.Card)
                .background(colors.surfaceContainerHighest)
                .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Column(
            modifier =
                Modifier.align(Alignment.CenterVertically)
                    .widthIn(min = 260.dp)
                    .weight(1f)
                    .semantics(mergeDescendants = true) {}
        ) {
            Text(
                text = stringResource(R.string.advanced_guard_title),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.onSurface,
            )
            Text(
                text = stringResource(R.string.advanced_guard_summary),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
        PillButton(
            text = stringResource(R.string.advanced_reset),
            onClick = onReset,
            container = colors.errorContainer,
            content = colors.onErrorContainer,
            modifier = Modifier.align(Alignment.CenterVertically),
        )
    }
}

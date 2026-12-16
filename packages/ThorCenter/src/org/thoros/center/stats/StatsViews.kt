/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.stats

import android.content.res.Resources
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import org.thoros.center.R
import org.thoros.center.ui.Labels
import org.thoros.center.ui.ThorColors
import org.thoros.center.ui.ThorType
import org.thoros.center.ui.components.ThorShapes

/** Text for stats values; null when unknown. */
internal object StatsText {
    fun percent(res: Resources, value: Int?): String? =
        value?.let { res.getString(R.string.percent, it) }

    fun temperature(res: Resources, celsius: Float?): String? =
        celsius?.let { res.getString(R.string.temperature_c, it.roundToInt()) }

    fun fps(fps: Float?): String? = fps?.roundToInt()?.toString()

    /** "+3.2 W" into the battery, "−3.2 W" out of it, "0.1 W" from the cable. */
    fun watts(res: Resources, sample: StatsSample): String? =
        sample.watts?.let {
            val w = Labels.decimal(it, 1)
            when (sample.power) {
                PowerFlow.CHARGING -> res.getString(R.string.stats_watts_in, w)
                PowerFlow.FROM_CABLE -> res.getString(R.string.watts, w)
                PowerFlow.DISCHARGING -> res.getString(R.string.stats_watts_out, w)
            }
        }

    fun powerLabel(res: Resources, power: PowerFlow?): String =
        res.getString(
            when (power) {
                PowerFlow.CHARGING -> R.string.stats_power_charging
                PowerFlow.FROM_CABLE -> R.string.stats_power_cable
                else -> R.string.stats_power_battery
            }
        )

    /** Fan speed in rpm, or its duty cycle without a tachometer. */
    fun fan(res: Resources, sample: StatsSample): String? =
        when {
            sample.fanRpm != null && sample.fanRpm > 0 ->
                res.getString(R.string.stats_rpm, sample.fanRpm)
            sample.fanDuty == 0 || sample.fanRpm == 0 -> res.getString(R.string.stats_fan_stopped)
            sample.fanDuty != null -> res.getString(R.string.percent, sample.fanDuty)
            else -> null
        }

    fun ram(res: Resources, sample: StatsSample, short: Boolean): String? {
        val used = sample.ramUsedBytes ?: return null
        val total = sample.ramTotalBytes ?: return null
        val usedGb = Labels.decimal(used / GB, 1)
        return if (short) {
            res.getString(R.string.stats_ram_short, usedGb)
        } else {
            res.getString(R.string.stats_ram_value, usedGb, Labels.decimal(total / GB, 1))
        }
    }

    private const val GB = 1024f * 1024f * 1024f
}

/** A load ring: the percentage in the middle, the label below it. */
@Composable
fun StatsRing(
    percent: Int?,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    stroke: Dp = 6.dp,
) {
    val res = LocalContext.current.resources
    val sweep by
        animateFloatAsState(
            targetValue = (percent ?: 0).coerceIn(0, 100) * 3.6f,
            label = "ring",
        )
    Box(
        modifier = modifier.size(size).semantics(mergeDescendants = true) {},
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = stroke.toPx()
            val topLeft = Offset(strokePx / 2, strokePx / 2)
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            drawArc(
                color = ThorColors.Line,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(strokePx),
            )
            if (sweep > 0f) {
                drawArc(
                    color = ThorColors.Teal,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(strokePx, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = StatsText.percent(res, percent) ?: stringResource(R.string.value_unknown),
                style = ThorType.BodyNumber,
                color = ThorColors.Ink,
                maxLines = 1,
            )
            Text(text = label, style = ThorType.Label, color = ThorColors.InkMuted, maxLines = 1)
        }
    }
}

@Composable
private fun NowItem(label: String, value: String?, modifier: Modifier = Modifier) {
    Column(modifier = modifier.semantics(mergeDescendants = true) {}) {
        Text(
            text = label,
            style = ThorType.Label,
            color = ThorColors.InkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value ?: stringResource(R.string.value_unknown),
            style = ThorType.BodyNumber,
            color = ThorColors.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The quick panel's "Now" strip: CPU and GPU load rings, then FPS of the top screen's app,
 * temperatures, power, fan and RAM.
 */
@Composable
fun NowStrip(sample: StatsSample?, modifier: Modifier = Modifier) {
    val res = LocalContext.current.resources
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(ThorShapes.Tile)
                .background(ThorColors.Surface)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StatsRing(sample?.cpuLoad, stringResource(R.string.stats_cpu))
        StatsRing(sample?.gpuLoad, stringResource(R.string.stats_gpu))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NowItem(
                    stringResource(R.string.stats_fps),
                    sample?.let { StatsText.fps(it.fps) },
                    Modifier.weight(1f),
                )
                NowItem(
                    stringResource(R.string.stats_cpu_temp),
                    sample?.let { StatsText.temperature(res, it.cpuTempC) },
                    Modifier.weight(1f),
                )
                NowItem(
                    stringResource(R.string.stats_battery_temp),
                    sample?.let { StatsText.temperature(res, it.batteryTempC) },
                    Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NowItem(
                    StatsText.powerLabel(res, sample?.power),
                    sample?.let { StatsText.watts(res, it) },
                    Modifier.weight(1f),
                )
                NowItem(
                    stringResource(R.string.stats_fan),
                    sample?.let { StatsText.fan(res, it) },
                    Modifier.weight(1f),
                )
                NowItem(
                    stringResource(R.string.stats_ram),
                    sample?.let { StatsText.ram(res, it, short = true) },
                    Modifier.weight(1f),
                )
            }
        }
    }
}

private val HudBackground = Color(0xA6000000)
private val HudShape = RoundedCornerShape(8.dp)
private val HudNumber = ThorType.BodyNumber.copy(fontSize = 18.sp, lineHeight = 20.sp)
private val HudLine = ThorType.Label.copy(fontFeatureSettings = "tnum", letterSpacing = 0.sp)

/** The Compact overlay: FPS only. */
@Composable
fun CompactHud(sample: StatsSample?) {
    val res = LocalContext.current.resources
    Row(
        modifier =
            Modifier.clip(HudShape)
                .background(HudBackground)
                .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text = sample?.let { StatsText.fps(it.fps) } ?: stringResource(R.string.value_unknown),
            style = HudNumber,
            color = ThorColors.Teal,
        )
        Text(
            text = stringResource(R.string.stats_fps),
            style = HudLine,
            color = ThorColors.InkMuted,
            modifier = Modifier.padding(start = 3.dp, bottom = 2.dp),
        )
    }
}

/** The Standard overlay: FPS, CPU and GPU load and temperature, battery and power. */
@Composable
fun StandardHud(sample: StatsSample?) {
    val res = LocalContext.current.resources
    val dash = stringResource(R.string.value_unknown)
    Column(
        modifier =
            Modifier.clip(HudShape)
                .background(HudBackground)
                .padding(horizontal = 8.dp, vertical = 5.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = sample?.let { StatsText.fps(it.fps) } ?: dash,
                style = HudNumber,
                color = ThorColors.Teal,
            )
            Text(
                text = stringResource(R.string.stats_fps),
                style = HudLine,
                color = ThorColors.InkMuted,
                modifier = Modifier.padding(start = 3.dp, bottom = 2.dp),
            )
        }
        Text(
            text = hudLoadLine(res, res.getString(R.string.stats_cpu), sample?.cpuLoad, sample?.cpuTempC) ?: dash,
            style = HudLine,
            color = ThorColors.Ink,
        )
        Text(
            text = hudLoadLine(res, res.getString(R.string.stats_gpu), sample?.gpuLoad, sample?.gpuTempC) ?: dash,
            style = HudLine,
            color = ThorColors.Ink,
        )
        val battery =
            sample?.let { s ->
                val temp = s.batteryTempC?.roundToInt()
                val watts = StatsText.watts(res, s)
                if (temp != null && watts != null) {
                    res.getString(R.string.stats_hud_battery, temp, watts)
                } else {
                    watts
                }
            }
        Text(text = battery ?: dash, style = HudLine, color = ThorColors.Ink)
    }
}

private fun hudLoadLine(res: Resources, name: String, load: Int?, temp: Float?): String? =
    when {
        load == null -> null
        temp == null -> res.getString(R.string.stats_hud_load, name, load)
        else -> res.getString(R.string.stats_hud_load_temp, name, load, temp.roundToInt())
    }

/**
 * The bottom screen dashboard: the rings and graphs of the last 60 seconds of FPS, CPU and GPU
 * load, CPU temperature and power, with the rest as numbers.
 */
@Composable
fun BottomDashboard(history: StatsHistory?) {
    val res = LocalContext.current.resources
    val samples = history?.samples.orEmpty()
    val latest = history?.latest
    Column(
        modifier = Modifier.fillMaxSize().background(ThorColors.Ground).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1.3f)) {
                Text(
                    text = stringResource(R.string.stats_dashboard_title),
                    style = ThorType.Heading,
                    color = ThorColors.Ink,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = stringResource(R.string.stats_dashboard_graphs),
                    style = ThorType.Label,
                    color = ThorColors.InkMuted,
                )
            }
            NowItem(
                stringResource(R.string.stats_battery_temp),
                latest?.let { StatsText.temperature(res, it.batteryTempC) },
                Modifier.weight(1f),
            )
            NowItem(
                stringResource(R.string.stats_fan),
                latest?.let { StatsText.fan(res, it) },
                Modifier.weight(1f),
            )
            NowItem(
                stringResource(R.string.stats_ram),
                latest?.let { StatsText.ram(res, it, short = false) },
                Modifier.weight(1.2f),
            )
            StatsRing(latest?.cpuLoad, stringResource(R.string.stats_cpu), size = 56.dp)
            StatsRing(latest?.gpuLoad, stringResource(R.string.stats_gpu), size = 56.dp)
        }
        val fps = samples.map { it.fps }
        val watts = samples.map { it.watts }
        Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GraphCard(
                label = stringResource(R.string.stats_fps),
                value = latest?.let { StatsText.fps(it.fps) },
                points = fps,
                maxY = maxOf(60f, fps.maxOfOrNull { it ?: 0f } ?: 0f),
                modifier = Modifier.weight(1f),
            )
            GraphCard(
                label = StatsText.powerLabel(res, latest?.power),
                value = latest?.let { StatsText.watts(res, it) },
                points = watts,
                maxY = maxOf(10f, watts.maxOfOrNull { it ?: 0f } ?: 0f),
                modifier = Modifier.weight(1f),
            )
        }
        Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GraphCard(
                label = stringResource(R.string.stats_cpu_load),
                value = latest?.let { StatsText.percent(res, it.cpuLoad) },
                points = samples.map { it.cpuLoad?.toFloat() },
                maxY = 100f,
                modifier = Modifier.weight(1f),
            )
            GraphCard(
                label = stringResource(R.string.stats_gpu_load),
                value = latest?.let { StatsText.percent(res, it.gpuLoad) },
                points = samples.map { it.gpuLoad?.toFloat() },
                maxY = 100f,
                modifier = Modifier.weight(1f),
            )
        }
        Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GraphCard(
                label = stringResource(R.string.stats_cpu_temp),
                value = latest?.let { StatsText.temperature(res, it.cpuTempC) },
                points = samples.map { it.cpuTempC },
                minY = 30f,
                maxY = maxOf(95f, samples.maxOfOrNull { it.cpuTempC ?: 0f } ?: 0f),
                modifier = Modifier.weight(1f),
            )
            GraphCard(
                label = stringResource(R.string.stats_gpu_temp),
                value = latest?.let { StatsText.temperature(res, it.gpuTempC) },
                points = samples.map { it.gpuTempC },
                minY = 30f,
                maxY = maxOf(95f, samples.maxOfOrNull { it.gpuTempC ?: 0f } ?: 0f),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** A value and its graph over the last [StatsSampler.HISTORY] samples, newest on the right. */
@Composable
private fun GraphCard(
    label: String,
    value: String?,
    points: List<Float?>,
    maxY: Float,
    modifier: Modifier = Modifier,
    minY: Float = 0f,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .clip(ThorShapes.Tile)
                .background(ThorColors.Surface)
                .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = label, style = ThorType.Label, color = ThorColors.InkMuted, maxLines = 1)
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = value ?: stringResource(R.string.value_unknown),
                style = ThorType.BodyNumber,
                color = ThorColors.Ink,
                maxLines = 1,
            )
        }
        Canvas(modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 6.dp)) {
            val stepX = size.width / (StatsSampler.HISTORY - 1)
            val offset = StatsSampler.HISTORY - points.size
            val range = (maxY - minY).coerceAtLeast(1f)
            drawLine(
                color = ThorColors.Line,
                start = Offset(0f, size.height),
                end = Offset(size.width, size.height),
                strokeWidth = 1.dp.toPx(),
            )
            val path = Path()
            var drawing = false
            points.forEachIndexed { i, v ->
                if (v == null) {
                    drawing = false
                    return@forEachIndexed
                }
                val x = (offset + i) * stepX
                val y = size.height * (1f - ((v - minY) / range).coerceIn(0f, 1f))
                if (drawing) path.lineTo(x, y) else path.moveTo(x, y)
                drawing = true
            }
            drawPath(
                path = path,
                color = ThorColors.Teal,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

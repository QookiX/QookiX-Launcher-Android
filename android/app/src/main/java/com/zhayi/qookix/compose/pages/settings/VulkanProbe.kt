package com.zhayi.qookix.compose.pages.settings

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhayi.qookix.R
import com.zhayi.qookix.compose.theme.QkSpacing
import com.zhayi.qookix.compose.ui.QkCard

/** 本机 Vulkan 硬件支持摘要（纯系统能力探测，不依赖额外原生库）。 */
data class VulkanInfo(
    val supported: Boolean,
    val apiVersion: String,
    val major: Int,
    val minor: Int,
    val hardwareLevel: Int,
    val hasCompute: Boolean,
    val socLabel: String,
    val summary: String,
) {
    /** Zink / Turnip 一般至少需要 Vulkan 1.1。 */
    val zinkFriendly: Boolean get() = supported && (major > 1 || (major == 1 && minor >= 1))
}

object VulkanProbe {
    fun inspect(ctx: Context): VulkanInfo {
        val pm = ctx.packageManager
        val rawVersion = featureVersion(pm, PackageManager.FEATURE_VULKAN_HARDWARE_VERSION)
        val level = featureVersion(pm, PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)
        val hasCompute = pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_COMPUTE)
        val supported = rawVersion > 0 || level >= 0

        val major = if (rawVersion > 0) rawVersion ushr 22 else 0
        val minor = if (rawVersion > 0) (rawVersion ushr 12) and 0x3FF else 0
        val patch = if (rawVersion > 0) rawVersion and 0xFFF else 0
        val apiText = when {
            rawVersion > 0 -> "$major.$minor.$patch"
            supported -> "1.0"
            else -> ctx.getString(R.string.settings_vulkan_unsupported)
        }

        val soc = buildString {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val model = Build.SOC_MODEL.takeIf { it.isNotBlank() && it != Build.UNKNOWN }
                val mfg = Build.SOC_MANUFACTURER.takeIf { it.isNotBlank() && it != Build.UNKNOWN }
                if (mfg != null) append(mfg).append(' ')
                if (model != null) append(model)
            }
            if (isEmpty()) append(Build.HARDWARE.ifBlank { Build.MODEL })
        }

        val summary = when {
            !supported -> ctx.getString(R.string.settings_vulkan_summary_unsupported)
            major > 1 || (major == 1 && minor >= 3) -> ctx.getString(R.string.settings_vulkan_summary_modern)
            major == 1 && minor >= 1 -> ctx.getString(R.string.settings_vulkan_summary_basic)
            else -> ctx.getString(R.string.settings_vulkan_summary_low, apiText)
        }

        return VulkanInfo(
            supported = supported,
            apiVersion = apiText,
            major = major,
            minor = minor,
            hardwareLevel = level.coerceAtLeast(0),
            hasCompute = hasCompute,
            socLabel = soc,
            summary = summary,
        )
    }

    private fun featureVersion(pm: PackageManager, name: String): Int {
        val info = pm.systemAvailableFeatures ?: return -1
        return info.firstOrNull { it.name == name }?.version ?: -1
    }
}

/** 在渲染器设置里展示本机 Vulkan 能力与选型建议。 */
@Composable
internal fun VulkanStatusCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val info = remember(ctx) { VulkanProbe.inspect(ctx) }
    val statusColor = when {
        info.zinkFriendly -> MaterialTheme.colorScheme.primary
        info.supported -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.error
    }

    QkCard(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(QkSpacing.xs)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.settings_vulkan_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = info.apiVersion,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                )
            }
            Text(
                text = stringResource(R.string.settings_vulkan_platform, info.socLabel, info.hardwareLevel) +
                    if (info.hasCompute) " · ${stringResource(R.string.settings_vulkan_compute)}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = info.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
            )
        }
    }
}

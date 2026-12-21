package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.ListAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.ListAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.components.AccountRiskStrip
import com.example.ui.components.AssetSemaphoreList
import com.example.ui.components.AuditConsoleSection
import com.example.ui.components.ControlsPanelSection
import com.example.ui.components.HeroBanner
import com.example.ui.components.SessionStatusSection
import com.example.ui.theme.ApexColors

private data class NavDestination(
    val tab: ConsoleTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val navDestinations = listOf(
    NavDestination(ConsoleTab.TELEMETRY, R.string.tab_telemetry, Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    NavDestination(ConsoleTab.AUDIT, R.string.tab_audit, Icons.Filled.ListAlt, Icons.Outlined.ListAlt),
    NavDestination(ConsoleTab.CONTROLS, R.string.tab_controls, Icons.Filled.Tune, Icons.Outlined.Tune),
    NavDestination(ConsoleTab.SESSION, R.string.tab_session, Icons.Filled.CloudDone, Icons.Outlined.CloudDone)
)

@Composable
fun ApexPerpsApp(viewModel: ApexPerpsViewModel) {
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()
    val soundEnabled by viewModel.soundEnabled.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

    if (activeTab != ConsoleTab.TELEMETRY) {
        BackHandler {
            viewModel.selectTab(ConsoleTab.TELEMETRY)
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ApexColors.ObsidianBg)
    ) {
        val isExpanded = maxWidth >= 700.dp

        Scaffold(
            containerColor = ApexColors.ObsidianBg,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                ApexTopBar(
                    killSwitchActive = snapshot.killSwitchActive,
                    onKillSwitch = viewModel::triggerKillSwitch,
                    onResetKillSwitch = viewModel::resetKillSwitch
                )
            },
            bottomBar = {
                if (!isExpanded) {
                    NavigationBar(
                        containerColor = ApexColors.MahoganySurface,
                        tonalElevation = 0.dp
                    ) {
                        navDestinations.forEach { dest ->
                            val selected = activeTab == dest.tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(dest.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(dest.labelRes),
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = ApexColors.GoldPrimary,
                                    selectedTextColor = ApexColors.GoldPrimary,
                                    indicatorColor = ApexColors.ElevatedSurface,
                                    unselectedIconColor = ApexColors.ZincMuted,
                                    unselectedTextColor = ApexColors.ZincMuted
                                ),
                                modifier = Modifier.testTag("nav_${dest.tab.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isExpanded) {
                    NavigationRail(
                        containerColor = ApexColors.MahoganySurface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        navDestinations.forEach { dest ->
                            val selected = activeTab == dest.tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(dest.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(dest.labelRes),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = ApexColors.GoldPrimary,
                                    selectedTextColor = ApexColors.GoldPrimary,
                                    indicatorColor = ApexColors.ElevatedSurface,
                                    unselectedIconColor = ApexColors.ZincMuted,
                                    unselectedTextColor = ApexColors.ZincMuted
                                ),
                                modifier = Modifier.testTag("nav_rail_${dest.tab.route}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 1080.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item(key = "hero") {
                            HeroBanner(
                                soundEnabled = soundEnabled,
                                onToggleSound = viewModel::toggleSound,
                                onPreviewChaching = viewModel::previewChaching,
                                onPreviewMaquinita = viewModel::previewMaquinita
                            )
                        }

                        item(key = "risk_strip") {
                            AccountRiskStrip(snapshot = snapshot)
                        }

                        item(key = "kill_banner") {
                            androidx.compose.animation.AnimatedVisibility(visible = snapshot.killSwitchActive) {
                                Surface(
                                    color = ApexColors.CrimsonContainer,
                                    border = BorderStroke(1.dp, ApexColors.CrimsonBorder),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "KILL SWITCH ACTIVO: Todas las órdenes simuladas fueron canceladas y las posiciones cerradas a mercado. Nuevas entradas bloqueadas hasta reactivación manual.",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ApexColors.CrimsonSoft,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                        }

                        when (activeTab) {
                            ConsoleTab.TELEMETRY -> {
                                item(key = "semaphores") {
                                    AssetSemaphoreList(
                                        symbols = snapshot.symbols,
                                        config = snapshot.config
                                    )
                                }
                                item(key = "audit_preview") {
                                    AuditConsoleSection(logs = snapshot.auditLog.take(40))
                                }
                            }
                            ConsoleTab.AUDIT -> {
                                item(key = "audit_full") {
                                    AuditConsoleSection(logs = snapshot.auditLog)
                                }
                            }
                            ConsoleTab.CONTROLS -> {
                                item(key = "controls") {
                                    ControlsPanelSection(
                                        config = snapshot.config,
                                        statusBanner = statusBanner,
                                        onSave = viewModel::saveParameters
                                    )
                                }
                            }
                            ConsoleTab.SESSION -> {
                                item(key = "session") {
                                    SessionStatusSection(
                                        snapshot = snapshot,
                                        statusBanner = statusBanner,
                                        onReconnect = viewModel::reconnectMarketData,
                                        onResetPaper = viewModel::resetPaperAccount
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApexTopBar(
    killSwitchActive: Boolean,
    onKillSwitch: () -> Unit,
    onResetKillSwitch: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ApexColors.ObsidianBg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 18.sp,
                        letterSpacing = 1.2.sp
                    ),
                    color = ApexColors.GoldPrimary
                )
                Text(
                    text = stringResource(R.string.watermark),
                    style = MaterialTheme.typography.labelMedium,
                    color = ApexColors.ZincDim
                )
            }

            if (killSwitchActive) {
                Button(
                    onClick = onResetKillSwitch,
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ApexColors.AmberAction,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("reactivate_engine_button")
                ) {
                    Text(
                        text = stringResource(R.string.reactivate_engine),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
                Button(
                    onClick = onKillSwitch,
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ApexColors.CrimsonAction,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("kill_switch_button")
                ) {
                    Text(
                        text = stringResource(R.string.kill_switch),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        HorizontalDivider(color = ApexColors.BorderCard)
    }
}

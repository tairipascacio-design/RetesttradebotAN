package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.EmpireSoundEngine
import com.example.engine.AuditSeverity
import com.example.engine.EngineSnapshot
import com.example.engine.TradingBotWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class ConsoleTab(val route: String) {
    TELEMETRY("telemetry"),
    AUDIT("audit"),
    CONTROLS("controls"),
    SESSION("session")
}

class ApexPerpsViewModel(application: Application) : AndroidViewModel(application) {
    private val worker = TradingBotWorker(application.applicationContext)
    private val sound = EmpireSoundEngine()

    val snapshot: StateFlow<EngineSnapshot> = worker.snapshot

    private val _activeTab = MutableStateFlow(ConsoleTab.TELEMETRY)
    val activeTab: StateFlow<ConsoleTab> = _activeTab.asStateFlow()

    private val _soundEnabled = MutableStateFlow(true)
    val soundEnabled: StateFlow<Boolean> = _soundEnabled.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private var prevPositiveCount: Int? = null
    private var prevTopLogId: String? = null

    init {
        worker.start()
        viewModelScope.launch {
            worker.snapshot.collect { snap ->
                processSnapshotAudio(snap)
            }
        }
    }

    private fun processSnapshotAudio(next: EngineSnapshot) {
        val posCount = next.account.positiveClosedTradesCount
        val prevPos = prevPositiveCount
        if (prevPos != null && posCount > prevPos) {
            sound.playCashRegisterChaching()
        }
        prevPositiveCount = posCount

        val latest = next.auditLog.firstOrNull()
        val prevLog = prevTopLogId
        if (latest != null && prevLog != null && latest.id != prevLog) {
            when {
                latest.category == "PULLBACK_ARMED" || latest.severity == AuditSeverity.SIGNAL ->
                    sound.playArcadeMaquinitaArm()
                latest.category == "KILL_SWITCH" || latest.severity == AuditSeverity.CRITICAL ->
                    sound.playImpactCue()
            }
        }
        if (latest != null) {
            prevTopLogId = latest.id
        }
    }

    fun selectTab(tab: ConsoleTab) {
        sound.playArcadeClick()
        _activeTab.value = tab
    }

    fun toggleSound() {
        val next = !_soundEnabled.value
        _soundEnabled.value = next
        sound.enabled = next
        if (next) sound.playArcadeClick()
    }

    fun previewChaching() {
        sound.playCashRegisterChaching()
    }

    fun previewMaquinita() {
        sound.playArcadeMaquinitaArm()
    }

    fun triggerKillSwitch() {
        sound.playImpactCue()
        viewModelScope.launch {
            worker.executor.executeKillSwitch()
            worker.emitSnapshot()
        }
    }

    fun resetKillSwitch() {
        sound.playArcadeMaquinitaArm()
        worker.executor.resetKillSwitch()
        worker.emitSnapshot()
    }

    fun saveParameters(
        riskPct: Double,
        maxOpenPositions: Int,
        maxTotalRiskPct: Double,
        breakoutAtrMult: Double,
        rvolMin: Double,
        deltaOiMinPct: Double,
        pullbackExpirationBars: Int,
        barrierCooldownBars: Int
    ) {
        sound.playArcadeClick()
        worker.executor.updateConfig(
            riskPct = riskPct,
            maxOpenPositions = maxOpenPositions,
            maxTotalRiskPct = maxTotalRiskPct,
            breakoutAtrMult = breakoutAtrMult,
            rvolMin = rvolMin,
            deltaOiMinPct = deltaOiMinPct,
            pullbackExpirationBars = pullbackExpirationBars,
            barrierCooldownBars = barrierCooldownBars
        )
        worker.emitSnapshot()
        _statusBanner.value = "Parámetros deterministas actualizados en el motor."
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun resetPaperAccount() {
        sound.playArcadeMaquinitaArm()
        worker.executor.resetPaperAccount()
        worker.emitSnapshot()
        _statusBanner.value = "Cuenta PAPER reiniciada."
    }

    fun reconnectMarketData() {
        sound.playArcadeClick()
        worker.refreshNow()
        _statusBanner.value = "Reconexión solicitada a Hyperliquid Mainnet."
    }

    override fun onCleared() {
        worker.stop()
        super.onCleared()
    }
}

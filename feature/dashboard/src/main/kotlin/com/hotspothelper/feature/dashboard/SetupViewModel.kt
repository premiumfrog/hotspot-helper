package com.hotspothelper.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hotspothelper.core.model.port.EnvironmentChecker
import com.hotspothelper.core.model.port.EnvironmentReport
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

// @param report EnvironmentReport? - null while the first check runs
data class SetupUiState(val checking: Boolean = true, val report: EnvironmentReport? = null)

@HiltViewModel
class SetupViewModel @Inject constructor(private val checker: EnvironmentChecker) : ViewModel() {
    private val _state = MutableStateFlow(SetupUiState())
    val state: StateFlow<SetupUiState> = _state.asStateFlow()

    init {
        recheck()
    }

    private var job: Job? = null

    fun recheck() {
        if (job?.isActive == true) return
        _state.value = _state.value.copy(checking = true)
        job = viewModelScope.launch {
            val report = checker.check()
            _state.value = SetupUiState(checking = false, report = report)
        }
    }
}

package com.hotspothelper.feature.sessions

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hotspothelper.data.export.ExportFormat
import com.hotspothelper.data.export.ExportManager
import com.hotspothelper.data.export.ExportSession
import com.hotspothelper.data.export.PreparedExport
import com.hotspothelper.data.session.SessionRepository
import com.hotspothelper.data.session.SessionSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject

data class SessionsUiState(val loading: Boolean = true, val sessions: List<SessionSummary> = emptyList())

// One-off results the screen shows as a snackbar or hands to the share sheet.
sealed interface SessionsEvent {
    data class Share(val export: PreparedExport) : SessionsEvent

    data object Exported : SessionsEvent

    data object ExportFailed : SessionsEvent

    data object DeleteRefused : SessionsEvent
}

@HiltViewModel
class SessionsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessions: SessionRepository,
    private val exports: ExportManager,
) : ViewModel() {
    val state: StateFlow<SessionsUiState> = sessions.observeAll()
        .map { SessionsUiState(loading = false, sessions = it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SessionsUiState())

    private val _events = Channel<SessionsEvent>(Channel.BUFFERED)
    val events: Flow<SessionsEvent> = _events.receiveAsFlow()

    fun rename(id: Long, name: String) {
        viewModelScope.launch { sessions.rename(id, name.ifBlank { null }) }
    }

    // The repository refuses to delete the running session; tell the user rather than fail silently.
    fun delete(id: Long) {
        viewModelScope.launch { if (!sessions.delete(id)) _events.send(SessionsEvent.DeleteRefused) }
    }

    fun suggestedName(session: SessionSummary, format: ExportFormat): String = exports.suggestedName(
        ExportSession(
            session.id,
            session.name,
            session.startedAtMillis,
            session.endedAtMillis,
            session.iface,
            session.subnet,
            session.mode.name,
        ),
        format,
    )

    // Writes the export to a location the user picked in the system file picker.
    // @param uri Uri - document URI returned by ACTION_CREATE_DOCUMENT
    fun exportTo(id: Long, uri: Uri, format: ExportFormat) {
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "w")?.use { exports.writeTo(id, it, format) }
                        ?: throw IOException("Destination could not be opened")
                }
            }
            _events.send(if (result.isSuccess) SessionsEvent.Exported else SessionsEvent.ExportFailed)
        }
    }

    fun share(id: Long) {
        viewModelScope.launch {
            val event = runCatching { exports.prepareShare(id) }
                .fold(onSuccess = { SessionsEvent.Share(it) }, onFailure = { SessionsEvent.ExportFailed })
            _events.send(event)
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

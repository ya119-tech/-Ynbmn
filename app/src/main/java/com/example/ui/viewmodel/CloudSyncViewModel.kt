package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.cloud.CloudSyncMeta
import com.example.cloud.CloudSyncRepository
import com.example.cloud.GoogleAuthHelper
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface CloudMetaUiState {
    data object Loading : CloudMetaUiState
    data class Ready(val meta: CloudSyncMeta?) : CloudMetaUiState
    data class Error(val message: String) : CloudMetaUiState
}

class CloudSyncViewModel(
    private val cloudRepository: CloudSyncRepository,
    private val currentUserId: String
) : ViewModel() {

    val syncMetaState: StateFlow<CloudMetaUiState> = cloudRepository.observeSyncMeta(currentUserId)
        .map<CloudSyncMeta?, CloudMetaUiState> { CloudMetaUiState.Ready(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w("CloudSyncVM", "Error observing cloud sync meta", rootError)
            emit(CloudMetaUiState.Error(GoogleAuthHelper.formatGoogleAuthError(rootError)))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = CloudMetaUiState.Loading
        )

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    fun backupToCloud() {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            _statusMessage.value = null
            cloudRepository.backupToCloud()
                .onSuccess { res ->
                    _statusMessage.value =
                        "پشتیبان ابری با موفقیت ذخیره شد (${res.syncedBlocks} فعالیت، ${res.syncedReviews} مرور)."
                }
                .onFailure { err ->
                    _statusMessage.value = GoogleAuthHelper.formatGoogleAuthError(err)
                }
            _isSyncing.value = false
        }
    }

    fun restoreFromCloud() {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            _statusMessage.value = null
            cloudRepository.restoreFromCloud()
                .onSuccess { res ->
                    _statusMessage.value =
                        "بازیابی از ابر انجام شد (${res.syncedBlocks} فعالیت، ${res.syncedReviews} مرور)."
                }
                .onFailure { err ->
                    _statusMessage.value = GoogleAuthHelper.formatGoogleAuthError(err)
                }
            _isSyncing.value = false
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }
}

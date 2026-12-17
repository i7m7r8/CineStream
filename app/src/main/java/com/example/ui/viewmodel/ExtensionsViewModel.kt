package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.ExtensionKind
import com.example.data.model.InstalledExtension
import com.example.data.repository.ExtensionRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExtensionsUiState(
    val selectedKind: ExtensionKind = ExtensionKind.STREMIO,
    val isInstalling: Boolean = false,
    val showInstallDialog: Boolean = false,
    val dialogError: String? = null,
    val statusMessage: String? = null,
    val isError: Boolean = false
)

class ExtensionsViewModel(
    private val extensionRepository: ExtensionRepository
) : ViewModel() {

    val extensions: StateFlow<List<InstalledExtension>> = extensionRepository.extensions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _uiState = MutableStateFlow(ExtensionsUiState())
    val uiState: StateFlow<ExtensionsUiState> = _uiState.asStateFlow()

    fun selectKind(kind: ExtensionKind) {
        _uiState.update { it.copy(selectedKind = kind) }
    }

    fun openInstallDialog() {
        _uiState.update { it.copy(showInstallDialog = true, dialogError = null) }
    }

    fun dismissInstallDialog() {
        if (_uiState.value.isInstalling) return
        _uiState.update { it.copy(showInstallDialog = false, dialogError = null) }
    }

    fun installExtension(kind: ExtensionKind, input: String) {
        if (input.isBlank()) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInstalling = true,
                    dialogError = null,
                    statusMessage = null,
                    isError = false
                )
            }
            when (kind) {
                ExtensionKind.STREMIO -> {
                    extensionRepository.installStremioAddon(input)
                        .onSuccess { ext ->
                            _uiState.update {
                                it.copy(
                                    isInstalling = false,
                                    showInstallDialog = false,
                                    dialogError = null,
                                    statusMessage = "Installed Stremio addon: ${ext.name} (v${ext.version})",
                                    isError = false
                                )
                            }
                        }
                        .onFailure { err ->
                            _uiState.update {
                                it.copy(
                                    isInstalling = false,
                                    dialogError = err.message ?: "Failed to install Stremio addon"
                                )
                            }
                        }
                }
                ExtensionKind.NUVIO -> {
                    extensionRepository.installNuvioPlugin(input)
                        .onSuccess { list ->
                            val label = if (list.size == 1) list.first().name else "${list.size} Nuvio plugins"
                            _uiState.update {
                                it.copy(
                                    isInstalling = false,
                                    showInstallDialog = false,
                                    dialogError = null,
                                    statusMessage = "Installed $label",
                                    isError = false
                                )
                            }
                        }
                        .onFailure { err ->
                            _uiState.update {
                                it.copy(
                                    isInstalling = false,
                                    dialogError = err.message ?: "Failed to install Nuvio plugin"
                                )
                            }
                        }
                }
                ExtensionKind.CLOUDSTREAM -> {
                    extensionRepository.installCloudStreamRepo(input)
                        .onSuccess { list ->
                            _uiState.update {
                                it.copy(
                                    isInstalling = false,
                                    showInstallDialog = false,
                                    dialogError = null,
                                    statusMessage = "Added ${list.size} CloudStream extension(s)",
                                    isError = false
                                )
                            }
                        }
                        .onFailure { err ->
                            _uiState.update {
                                it.copy(
                                    isInstalling = false,
                                    dialogError = err.message ?: "Failed to load CloudStream repo"
                                )
                            }
                        }
                }
            }
        }
    }

    fun toggleEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch {
            extensionRepository.setEnabled(id, enabled)
        }
    }

    fun uninstall(id: String) {
        viewModelScope.launch {
            extensionRepository.uninstall(id)
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    class Factory(
        private val extensionRepository: ExtensionRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ExtensionsViewModel(extensionRepository) as T
        }
    }
}

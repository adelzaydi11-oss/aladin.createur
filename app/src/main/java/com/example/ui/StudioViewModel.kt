package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.DeviceMediaHelper
import com.example.data.LuminaAiService
import com.example.data.LuminaRepository
import com.example.data.PhotoAspectRatio
import com.example.data.PhotoCreation
import com.example.data.PhotoStyle
import com.example.data.UiState
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

private const val TAG = "StudioViewModel"
private const val STOP_TIMEOUT_MS = 5_000L

sealed interface ImageGenUiState {
    data object Idle : ImageGenUiState
    data class Loading(val elapsedSeconds: Int) : ImageGenUiState
    data class Success(val photo: PhotoCreation) : ImageGenUiState
    data class Error(val message: String) : ImageGenUiState
}

class StudioViewModel(
    private val repository: LuminaRepository,
    private val aiService: LuminaAiService,
    private val currentUserId: String
) : ViewModel() {

    private val _prompt = MutableStateFlow("")
    val prompt: StateFlow<String> = _prompt.asStateFlow()

    private val _selectedStyle = MutableStateFlow(PhotoStyle.PHOTOREALISTIC)
    val selectedStyle: StateFlow<PhotoStyle> = _selectedStyle.asStateFlow()

    private val _selectedAspectRatio = MutableStateFlow(PhotoAspectRatio.SQUARE)
    val selectedAspectRatio: StateFlow<PhotoAspectRatio> = _selectedAspectRatio.asStateFlow()

    private val _referenceBitmap = MutableStateFlow<Bitmap?>(null)
    val referenceBitmap: StateFlow<Bitmap?> = _referenceBitmap.asStateFlow()

    private val _generationState = MutableStateFlow<ImageGenUiState>(ImageGenUiState.Idle)
    val generationState: StateFlow<ImageGenUiState> = _generationState.asStateFlow()

    private val _regeneratingPhotoId = MutableStateFlow<String?>(null)
    val regeneratingPhotoId: StateFlow<String?> = _regeneratingPhotoId.asStateFlow()

    private var timerJob: Job? = null

    val photosState: StateFlow<UiState<List<PhotoCreation>>> =
        repository.observePhotos(currentUserId)
            .map<List<PhotoCreation>, UiState<List<PhotoCreation>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing photos", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load creations"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    fun updatePrompt(value: String) {
        _prompt.value = value
    }

    fun selectStyle(style: PhotoStyle) {
        _selectedStyle.value = style
    }

    fun selectAspectRatio(ratio: PhotoAspectRatio) {
        _selectedAspectRatio.value = ratio
    }

    fun setReferenceBitmap(bitmap: Bitmap?) {
        _referenceBitmap.value = bitmap
    }

    fun dismissGenerationState() {
        if (_generationState.value !is ImageGenUiState.Loading) {
            _generationState.value = ImageGenUiState.Idle
        }
    }

    fun prepareRemix(prompt: String, styleLabel: String, ratioLabel: String, bitmap: Bitmap?) {
        _prompt.value = prompt
        _selectedStyle.value = PhotoStyle.fromLabel(styleLabel)
        _selectedAspectRatio.value = PhotoAspectRatio.fromLabel(ratioLabel)
        _referenceBitmap.value = bitmap
        _generationState.value = ImageGenUiState.Idle
    }

    fun generatePhoto(context: Context) {
        val cleanPrompt = _prompt.value.trim()
        if (cleanPrompt.isEmpty()) {
            _generationState.value = ImageGenUiState.Error("Please enter a photo description first.")
            return
        }
        if (_generationState.value is ImageGenUiState.Loading) return

        val style = _selectedStyle.value
        val ratio = _selectedAspectRatio.value
        val refBitmap = _referenceBitmap.value
        val appContext = context.applicationContext

        viewModelScope.launch {
            startElapsedTimer()
            try {
                val bitmap = aiService.generateOrEditImage(
                    prompt = cleanPrompt,
                    style = style,
                    aspectRatio = ratio,
                    referenceBitmap = refBitmap
                )
                if (bitmap == null) {
                    _generationState.value = ImageGenUiState.Error(
                        "No image was returned by the model. Try adjusting your prompt."
                    )
                    return@launch
                }

                val photoId = "photo_${UUID.randomUUID().toString().replace("-", "").take(16)}"
                val fileName = DeviceMediaHelper.saveBitmapLocally(appContext, photoId, bitmap)
                val title = cleanPrompt.replace("\n", " ").take(46)

                repository.savePhotoCreation(
                    userId = currentUserId,
                    photoId = photoId,
                    title = title,
                    prompt = cleanPrompt,
                    style = style.label,
                    aspectRatio = ratio.label,
                    fileName = fileName
                ).onFailure { err ->
                    Log.w(TAG, "Photo saved locally, metadata sync failed", err)
                }

                val created = PhotoCreation(
                    id = photoId,
                    userId = currentUserId,
                    title = title,
                    prompt = cleanPrompt,
                    style = style.label,
                    aspectRatio = ratio.label,
                    fileName = fileName
                )
                _generationState.value = ImageGenUiState.Success(created)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Image generation timed out", e)
                _generationState.value = ImageGenUiState.Error(
                    "Image creation timed out after 60 seconds. Please try again."
                )
            } catch (e: QuotaExceededException) {
                Log.e(TAG, "Image quota exceeded", e)
                _generationState.value = ImageGenUiState.Error(
                    "Image generation quota exceeded. Please try again later."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Image generation failed", e)
                _generationState.value = ImageGenUiState.Error(
                    e.localizedMessage ?: "Image creation failed."
                )
            } finally {
                stopElapsedTimer()
            }
        }
    }

    fun regenerateSyncedPhoto(context: Context, photo: PhotoCreation) {
        if (_regeneratingPhotoId.value != null || _generationState.value is ImageGenUiState.Loading) return
        val appContext = context.applicationContext

        viewModelScope.launch {
            _regeneratingPhotoId.value = photo.id
            startElapsedTimer()
            try {
                val bitmap = aiService.generateOrEditImage(
                    prompt = photo.prompt,
                    style = PhotoStyle.fromLabel(photo.style),
                    aspectRatio = PhotoAspectRatio.fromLabel(photo.aspectRatio),
                    referenceBitmap = null
                )
                if (bitmap == null) {
                    _generationState.value = ImageGenUiState.Error("No image was returned by the model.")
                    return@launch
                }
                val fileName = DeviceMediaHelper.saveBitmapLocally(appContext, photo.id, bitmap)
                repository.updatePhotoFileName(currentUserId, photo.id, fileName)
                _generationState.value = ImageGenUiState.Success(photo.copy(fileName = fileName))
            } catch (e: TimeoutCancellationException) {
                _generationState.value = ImageGenUiState.Error("Generation timed out after 60 seconds.")
            } catch (e: QuotaExceededException) {
                _generationState.value = ImageGenUiState.Error("Quota exceeded. Please try again later.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Regenerate failed", e)
                _generationState.value = ImageGenUiState.Error(e.localizedMessage ?: "Regeneration failed.")
            } finally {
                _regeneratingPhotoId.value = null
                stopElapsedTimer()
            }
        }
    }

    fun deletePhoto(context: Context, photo: PhotoCreation) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            repository.deletePhotoCreation(currentUserId, photo.id)
                .onSuccess {
                    if (photo.fileName.isNotBlank()) {
                        DeviceMediaHelper.deleteLocalPhoto(appContext, photo.fileName)
                    }
                }
                .onFailure { err ->
                    _generationState.value = ImageGenUiState.Error(
                        err.localizedMessage ?: "Could not delete creation."
                    )
                }
        }
    }

    private fun startElapsedTimer() {
        timerJob?.cancel()
        _generationState.value = ImageGenUiState.Loading(0)
        timerJob = viewModelScope.launch {
            var seconds = 0
            while (true) {
                delay(1_000L)
                seconds += 1
                if (_generationState.value is ImageGenUiState.Loading) {
                    _generationState.value = ImageGenUiState.Loading(seconds)
                } else {
                    break
                }
            }
        }
    }

    private fun stopElapsedTimer() {
        timerJob?.cancel()
        timerJob = null
    }

    companion object {
        fun provideFactory(
            repository: LuminaRepository,
            aiService: LuminaAiService,
            userId: String
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                StudioViewModel(repository, aiService, userId)
            }
        }
    }
}

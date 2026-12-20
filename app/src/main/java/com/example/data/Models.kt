package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String? = null,
    val photoUrl: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "New conversation",
    val lastMessagePreview: String = "",
    val messageCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val conversationId: String = "",
    val role: String = "user",
    val content: String = "",
    val hasImage: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PhotoCreation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val prompt: String = "",
    val style: String = "Photorealistic",
    val aspectRatio: String = "1:1",
    val fileName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

enum class PhotoStyle(val label: String, val promptModifier: String) {
    PHOTOREALISTIC(
        "Photorealistic",
        "ultra photorealistic photography, natural optical lens depth, rich dynamic range, authentic texture"
    ),
    CINEMATIC(
        "Cinematic",
        "cinematic 35mm film still, atmospheric lighting, subtle anamorphic bokeh, moody color grading"
    ),
    EDITORIAL(
        "Editorial",
        "high-fashion editorial magazine photography, crisp studio lighting, refined minimalist composition"
    ),
    MINIMAL_3D(
        "Minimal 3D",
        "refined minimalist 3D sculptural render, soft global illumination, tactile matte and glass materials"
    ),
    WATERCOLOR(
        "Watercolor",
        "delicate fine-art watercolor illustration on textured cotton paper, soft luminous washes"
    ),
    CYBERPUNK(
        "Neon Noir",
        "atmospheric neon noir aesthetic, glowing cyan and warm amber reflections, rainy twilight streets"
    );

    companion object {
        fun fromLabel(label: String): PhotoStyle =
            entries.firstOrNull { it.label.equals(label, ignoreCase = true) } ?: PHOTOREALISTIC
    }
}

enum class PhotoAspectRatio(val label: String, val widthRatio: Float, val heightRatio: Float) {
    SQUARE("1:1", 1f, 1f),
    LANDSCAPE("16:9", 16f, 9f),
    PORTRAIT("9:16", 9f, 16f),
    CLASSIC("4:3", 4f, 3f),
    TALL("3:4", 3f, 4f);

    companion object {
        fun fromLabel(label: String): PhotoAspectRatio =
            entries.firstOrNull { it.label == label } ?: SQUARE
    }
}

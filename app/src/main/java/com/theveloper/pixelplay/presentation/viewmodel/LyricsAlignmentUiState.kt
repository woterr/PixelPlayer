package com.theveloper.pixelplay.presentation.viewmodel

sealed interface LyricsAlignmentUiState {
    data object Idle : LyricsAlignmentUiState
    data object Running : LyricsAlignmentUiState
    data class Success(val wordCount: Int) : LyricsAlignmentUiState
    data class Error(val message: String) : LyricsAlignmentUiState
}

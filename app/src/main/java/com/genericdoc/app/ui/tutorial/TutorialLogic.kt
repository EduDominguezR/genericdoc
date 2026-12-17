package com.genericdoc.app.ui.tutorial

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice

data class VoiceDescriptor(
    val language: String,
    val requiresNetwork: Boolean,
    val notInstalled: Boolean = false
)

object TutorialLogic {
    fun shouldShowTutorialOnLaunch(tutorialCompleted: Boolean): Boolean = !tutorialCompleted

    fun hasOfflineVoiceDescriptor(
        voices: List<VoiceDescriptor>,
        targetLanguage: String
    ): Boolean {
        val cleanTarget = targetLanguage.trim().lowercase()
        if (cleanTarget.isEmpty()) return false
        return voices.any { v ->
            v.language.lowercase().startsWith(cleanTarget) &&
                !v.requiresNetwork &&
                !v.notInstalled
        }
    }

    fun shouldShowListenButton(
        ttsInitialized: Boolean,
        hasOfflineVoice: Boolean
    ): Boolean = ttsInitialized && hasOfflineVoice

    fun extractVoiceDescriptors(tts: TextToSpeech?): List<VoiceDescriptor> {
        if (tts == null) return emptyList()
        return runCatching {
            tts.voices.orEmpty().map { voice ->
                VoiceDescriptor(
                    language = voice.locale?.language.orEmpty(),
                    requiresNetwork = voice.isNetworkConnectionRequired,
                    notInstalled = voice.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true
                )
            }
        }.getOrDefault(emptyList())
    }
}

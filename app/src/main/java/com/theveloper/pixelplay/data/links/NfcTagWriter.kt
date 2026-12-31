package com.theveloper.pixelplay.data.links

import android.app.Activity
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import timber.log.Timber

/** Writes one link to the next NFC tag held against the phone. */
class NfcTagWriter(private val activity: Activity) {
    enum class Result { WRITTEN, TOO_SMALL, READ_ONLY, FAILED }

    private val adapter: NfcAdapter? = NfcAdapter.getDefaultAdapter(activity)

    val isSupported: Boolean get() = adapter != null
    val isOn: Boolean get() = adapter?.isEnabled == true

    /** The writing asked for last, null when stopped. */
    @Volatile
    private var current: NdefMessage? = null

    /** [onResult] comes on a background thread; writing stays on until [stop], so a miss can be retried. */
    fun start(link: String, onResult: (Result) -> Unit) {
        val message = NdefMessage(NdefRecord.createUri(link))
        current = message
        nfcCalls.execute {
            // Stopped again before its turn came.
            if (current !== message) return@execute
            try {
                adapter?.enableReaderMode(activity, { tag -> onResult(write(tag, message)) }, TAG_TYPES, null)
            } catch (e: RuntimeException) {
                Timber.w(e, "Could not start writing NFC tags")
                onResult(Result.FAILED)
            }
        }
    }

    fun stop() {
        current = null
        // Throws when the activity is already gone, which also ends reader mode.
        nfcCalls.execute { runCatching { adapter?.disableReaderMode(activity) } }
    }

    private fun write(tag: Tag, message: NdefMessage): Result = try {
        val ndef = Ndef.get(tag)
        if (ndef != null) {
            ndef.use {
                it.connect()
                when {
                    !it.isWritable -> Result.READ_ONLY
                    it.maxSize < message.byteArrayLength -> Result.TOO_SMALL
                    else -> Result.WRITTEN.also { _ -> it.writeNdefMessage(message) }
                }
            }
        } else {
            NdefFormatable.get(tag)?.use {
                it.connect()
                it.format(message)
                Result.WRITTEN
            } ?: Result.FAILED
        }
    } catch (e: Exception) {
        Timber.w(e, "Could not write the NFC tag")
        Result.FAILED
    }

    private companion object {
        const val TAG_TYPES = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V
    }
}

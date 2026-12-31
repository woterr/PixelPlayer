package com.theveloper.pixelplay.data.links

import android.app.Activity
import android.content.ComponentName
import android.content.pm.PackageManager
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.cardemulation.CardEmulation
import android.nfc.cardemulation.HostApduService
import android.os.Build
import android.os.Bundle
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Lets this phone be read like an NFC tag, so holding another phone against it opens a link there. */
class TapToShare(private val activity: Activity) {
    private val adapter: NfcAdapter? = NfcAdapter.getDefaultAdapter(activity)
        ?.takeIf { activity.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION) }
    private val service = ComponentName(activity, TapToShareService::class.java)

    val isReady: Boolean get() = adapter?.isEnabled == true

    /** The activity must be in front. */
    fun start(link: String) {
        val nfc = adapter ?: return
        val message = NdefMessage(NdefRecord.createUri(link)).toByteArray()
        offered = message
        nfcCalls.execute {
            // Stopped again before its turn came.
            if (offered !== message) return@execute
            runCatching { CardEmulation.getInstance(nfc).setPreferredService(activity, service) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                // Otherwise this phone may read the other one instead of being read.
                runCatching {
                    nfc.setDiscoveryTechnology(activity, NfcAdapter.FLAG_READER_DISABLE, NfcAdapter.FLAG_LISTEN_KEEP)
                }
            }
        }
    }

    fun stop() {
        offered = null
        val nfc = adapter ?: return
        nfcCalls.execute {
            // Shared again already, as when the link changed.
            if (offered != null) return@execute
            runCatching { CardEmulation.getInstance(nfc).unsetPreferredService(activity) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                runCatching { nfc.resetDiscoveryTechnology(activity) }
            }
        }
    }

    companion object {
        /** The NFC service can take seconds to answer. One thread, so start and stop keep their order. */
        private val nfcCalls = Executors.newSingleThreadExecutor { Thread(it, "tap-to-share").apply { isDaemon = true } }

        /** Null while nothing is shared, and other phones then find nothing here. */
        @Volatile
        internal var offered: ByteArray? = null
            private set

        private val _timesRead = MutableStateFlow(0)
        val timesRead: StateFlow<Int> = _timesRead.asStateFlow()

        internal fun wasRead() = _timesRead.update { it + 1 }
    }
}

/** Android starts this when another phone or reader asks for an NFC tag. */
class TapToShareService : HostApduService() {
    private var tag: NdefTag? = null

    override fun processCommandApdu(command: ByteArray?, extras: Bundle?): ByteArray {
        // One tag for the whole contact, so a link that changes meanwhile is not sent in halves.
        val current = tag ?: TapToShare.offered?.let { NdefTag(it, TapToShare::wasRead) }?.also { tag = it }
        return if (current == null || command == null) NOTHING_HERE else current.answer(command)
    }

    override fun onDeactivated(reason: Int) {
        tag = null
    }

    private companion object {
        val NOTHING_HERE = byteArrayOf(0x6A, 0x82.toByte())
    }
}

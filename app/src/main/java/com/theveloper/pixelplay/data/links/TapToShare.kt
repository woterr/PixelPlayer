package com.theveloper.pixelplay.data.links

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.cardemulation.CardEmulation
import android.nfc.cardemulation.HostApduService
import android.os.Build
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import timber.log.Timber

/** Lets this phone be read like an NFC tag, so holding another phone against it opens a link there. */
class TapToShare(private val activity: Activity) {
    private val adapter: NfcAdapter? = NfcAdapter.getDefaultAdapter(activity)
        ?.takeIf { activity.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION) }
    private val service = ComponentName(activity, TapToShareService::class.java)

    val isReady: Boolean get() = adapter?.isEnabled == true

    /** The activity must be in front. */
    fun start(link: String) {
        val nfc = adapter ?: return
        offered = messageFor(link)
        sharer = this
        nfcCalls.execute {
            // Stopped, or replaced by another one, before its turn came.
            if (sharer !== this) return@execute
            runCatching {
                val cards = CardEmulation.getInstance(nfc)
                // Before looking for a tag, Google's phones ask for Google's own exchange. Play
                // services would answer, take over the screen, and the link would never be read.
                // While this one is shared the question comes here, and NdefTag declines it.
                cards.registerAidsForService(service, CardEmulation.CATEGORY_OTHER, listOf(TAG_ID, GOOGLE_EXCHANGE_ID))
                cards.setPreferredService(activity, service)
            }.onFailure { Timber.w(it, "Could not offer the link to other phones") }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                // Otherwise this phone may read the other one instead of being read.
                runCatching {
                    nfc.setDiscoveryTechnology(activity, NfcAdapter.FLAG_READER_DISABLE, NfcAdapter.FLAG_LISTEN_KEEP)
                }
            }
        }
    }

    /** Shares [link] from now on, if this one is sharing. */
    fun change(link: String) {
        if (sharer === this) offered = messageFor(link)
    }

    fun stop() {
        // A share sheet opened over the player has taken over already.
        if (sharer !== this) return
        sharer = null
        offered = null
        val nfc = adapter ?: return
        nfcCalls.execute {
            runCatching { CardEmulation.getInstance(nfc).unsetPreferredService(activity) }
            giveBackExchange(nfc, service)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                runCatching { nfc.resetDiscoveryTechnology(activity) }
            }
        }
    }

    companion object {
        private const val TAG_ID = "D2760000850101"
        private const val GOOGLE_EXCHANGE_ID = "A00000047609"

        /** Android remembers the ids beyond the end of the app, so one that was killed while sharing cleans up here. */
        fun cleanUp(context: Context) {
            val app = context.applicationContext
            nfcCalls.execute {
                if (offered != null) return@execute
                if (!app.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)) return@execute
                val nfc = NfcAdapter.getDefaultAdapter(app) ?: return@execute
                giveBackExchange(nfc, ComponentName(app, TapToShareService::class.java))
            }
        }

        /** Leaves the service with only the tag id from its XML file. */
        private fun giveBackExchange(nfc: NfcAdapter, service: ComponentName) {
            runCatching { CardEmulation.getInstance(nfc).removeAidsForService(service, CardEmulation.CATEGORY_OTHER) }
        }

        private fun messageFor(link: String) = NdefMessage(NdefRecord.createUri(link)).toByteArray()

        /** The one that started last. */
        @Volatile
        private var sharer: TapToShare? = null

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

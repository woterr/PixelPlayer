package com.theveloper.pixelplay.data.links

import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Where every call to the NFC service is made. It can take seconds to answer, so not the main
 * thread; and only one, as sharing has to let go of NFC before a tag can be written, and back.
 */
internal val nfcCalls: Executor =
    Executors.newSingleThreadExecutor { Thread(it, "nfc-calls").apply { isDaemon = true } }
